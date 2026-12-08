package ru.lumine.gearhistory;

import java.util.List;
import java.util.function.Predicate;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

public final class HistoryHooks implements Opcodes {
    private static final String MC = "net/minecraft/";
    private static final String W = MC + "world/";
    private static final String ITEM = W + "item/ItemStack";
    private static final String PLAYER = W + "entity/player/Player";
    private static final String LIVING = W + "entity/LivingEntity";
    private static final String SOURCE = W + "damagesource/DamageSource";
    private static final String SERVER_LEVEL = MC + "server/level/ServerLevel";
    private static final String CAST = "ru/lumine/gearhistory/ItemHistory$Hit";
    private static final String MENU = W + "inventory/";
    private static final String VAULT = W + "level/block/entity/vault/";
    private static final String LOOT = W + "level/storage/loot/";
    private static final String INVENTORY = W + "entity/player/Inventory";
    private static final String HOOK = "ru/lumine/gearhistory/ItemHistory";

    static final List<String> TARGETS = List.of(LIVING, INVENTORY, MENU + "AbstractContainerMenu",
        MENU + "EnchantmentMenu", W + "RandomizableContainer", VAULT + "VaultBlockEntity$Server",
        W + "level/block/CrafterBlock", W + "item/ProjectileWeaponItem", W + "item/TridentItem");

    public static void apply(ClassNode target) {
        switch (target.name) {
            case LIVING -> {
                damage(target);
                ArmorMitigationHook.apply(target);
            }
            case INVENTORY -> {
                var add = method(target, "addResource", "(IL" + ITEM + ";)I");
                var grow = call(add, node -> node.owner.equals(ITEM) && node.name.equals("grow") && node.desc.equals("(I)V"));
                add.instructions.insertBefore(grow, new InsnNode(DUP2));
                add.instructions.insert(grow, list(new InsnNode(POP), load(0),
                    new FieldInsnNode(GETFIELD, INVENTORY, "player", "L" + PLAYER + ";"),
                    hook("possessed", "(L" + ITEM + ";L" + PLAYER + ";)V")));
            }
            case MENU + "AbstractContainerMenu" -> {
                String click = "L" + MENU + "ContainerInput;";
                var method = method(target, "doClick", "(II" + click + "L" + PLAYER + ";)V");
                method.instructions.insert(list(load(0), new VarInsnNode(ILOAD, 1), load(3), load(4),
                    hook("crafted", "(L" + target.name + ";I" + click + "L" + PLAYER + ";)V")));
                for (var node : method.instructions.toArray()) {
                    if (node.getOpcode() == RETURN) method.instructions.insertBefore(node, list(load(0),
                        new MethodInsnNode(INVOKEVIRTUAL, target.name, "getCarried", "()L" + ITEM + ";", false),
                        load(4), hook("possessed", "(L" + ITEM + ";L" + PLAYER + ";)V")));
                }
            }
            case MENU + "EnchantmentMenu" -> {
                var method = method(target, "lambda$clickMenuButton$0", null);
                var call = call(method, node -> node.owner.endsWith("/EnchantedItemTrigger") && node.name.equals("trigger"));
                method.instructions.insert(call, list(load(8), load(3),
                    hook("enchanted", "(L" + ITEM + ";L" + PLAYER + ";)V")));
            }
            case W + "RandomizableContainer" -> {
                var method = method(target, "unpackLootTable", "(L" + PLAYER + ";)V");
                var call = call(method, node -> (node.owner.equals(LOOT + "LootTable") && node.name.equals("fill"))
                    || (node.owner.equals("ru/lumine/copylock/CopyLocks") && node.name.equals("fillLoot")));
                method.instructions.insert(call, list(load(0), load(4), load(1), hook("loot",
                    "(L" + W + "Container;L" + MC + "resources/ResourceKey;L" + PLAYER + ";)V")));
            }
            case VAULT + "VaultBlockEntity$Server" -> {
                var method = method(target, "resolveItemsToEject", null);
                for (var node : method.instructions.toArray()) {
                    if (node.getOpcode() == ARETURN) method.instructions.insertBefore(node,
                        list(new InsnNode(DUP), load(3), load(1),
                            hook("vault", "(Ljava/util/List;L" + PLAYER + ";L" + VAULT + "VaultConfig;)V")));
                }
            }
            case W + "level/block/CrafterBlock" -> {
                var method = method(target, "dispenseItem", null);
                method.instructions.insert(list(load(4), hook("automatic", "(L" + ITEM + ";)V")));
            }
            case W + "item/ProjectileWeaponItem" -> {
                var method = method(target, "shoot", null);
                method.instructions.insert(list(load(4), load(2),
                    hook("projectileWeapon", "(L" + ITEM + ";L" + LIVING + ";)V")));
                var created = call(method, node -> node.name.equals("createProjectile"));
                method.instructions.insert(created, list(new InsnNode(DUP), load(4), load(2), hook("rememberLauncher",
                    "(L" + W + "entity/projectile/Projectile;L" + ITEM + ";L" + LIVING + ";)V")));
            }
            case W + "item/TridentItem" -> {
                var method = method(target, "releaseUsing", null);
                method.instructions.insert(list(load(1), load(3),
                    hook("projectileWeapon", "(L" + ITEM + ";L" + LIVING + ";)V")));
            }
            default -> throw new IllegalArgumentException(target.name);
        }
    }

    private static void damage(ClassNode target) {
        var method = method(target, "hurtServer", "(L" + SERVER_LEVEL + ";L" + SOURCE + ";F)Z");
        int slot = method.maxLocals++;
        method.instructions.insert(list(load(0), load(2), hook("beforeDamage",
            "(L" + LIVING + ";L" + SOURCE + ";)L" + CAST + ";"), new VarInsnNode(ASTORE, slot)));
        for (var instruction : method.instructions.toArray()) {
            if (instruction.getOpcode() == IRETURN) method.instructions.insertBefore(instruction,
                list(new InsnNode(DUP), load(slot), load(0), hook("dealt",
                    "(ZL" + CAST + ";L" + LIVING + ";)V")));
        }
    }

    private static MethodNode method(ClassNode target, String name, String descriptor) {
        var matches = target.methods.stream().filter(method -> method.name.equals(name)
                && (descriptor == null || method.desc.equals(descriptor))).toList();
        if (matches.size() != 1) throw new IllegalStateException(target.name + "." + name + " found " + matches.size());
        return matches.getFirst();
    }

    private static MethodInsnNode call(MethodNode method, Predicate<MethodInsnNode> predicate) {
        MethodInsnNode match = null;
        for (var instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode node && predicate.test(node)) {
                if (match != null) throw new IllegalStateException("Multiple calls in " + method.name);
                match = node;
            }
        }
        if (match == null) throw new IllegalStateException("Missing call in " + method.name);
        return match;
    }

    private static VarInsnNode load(int slot) {
        return new VarInsnNode(ALOAD, slot);
    }

    private static MethodInsnNode hook(String name, String descriptor) {
        return new MethodInsnNode(INVOKESTATIC, HOOK, name, descriptor, false);
    }

    private static InsnList list(AbstractInsnNode... instructions) {
        var result = new InsnList();
        for (var instruction : instructions) result.add(instruction);
        return result;
    }
}
