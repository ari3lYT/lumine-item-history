package ru.lumine.gearhistory;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

public final class ArmorMitigationHook implements Opcodes {
    private static final String LIVING = "net/minecraft/world/entity/LivingEntity";
    private static final String SOURCE = "net/minecraft/world/damagesource/DamageSource";
    private static final String STATS = "ru/lumine/gearhistory/ArmorAbsorption";
    private static final String HIT = STATS + "$Hit";

    private ArmorMitigationHook() {}

    static void apply(ClassNode target) {
        var method = target.methods.stream().filter(node -> node.name.equals("getDamageAfterArmorAbsorb")
            && node.desc.equals("(L" + SOURCE + ";F)F")).findFirst().orElseThrow();
        int slot = method.maxLocals++;
        var start = new InsnList();
        start.add(new VarInsnNode(ALOAD, 0));
        start.add(new VarInsnNode(ALOAD, 1));
        start.add(new VarInsnNode(FLOAD, 2));
        start.add(new MethodInsnNode(INVOKESTATIC, STATS, "before",
            "(L" + LIVING + ";L" + SOURCE + ";F)L" + HIT + ";", false));
        start.add(new VarInsnNode(ASTORE, slot));
        method.instructions.insert(start);
        for (var node : method.instructions.toArray()) {
            if (node.getOpcode() != FRETURN) continue;
            var end = new InsnList();
            end.add(new InsnNode(DUP));
            end.add(new VarInsnNode(ALOAD, slot));
            end.add(new MethodInsnNode(INVOKESTATIC, STATS, "after", "(FL" + HIT + ";)V", false));
            method.instructions.insertBefore(node, end);
        }
    }

    public static byte[] update(byte[] bytes) {
        var reader = new ClassReader(bytes);
        var target = new ClassNode();
        reader.accept(target, ClassReader.SKIP_FRAMES);
        apply(target);
        var writer = new ClassWriter(reader, ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS) {
            @Override
            protected ClassLoader getClassLoader() {
                return ArmorMitigationHook.class.getClassLoader();
            }
        };
        target.accept(writer);
        return writer.toByteArray();
    }
}
