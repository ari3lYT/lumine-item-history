package ru.lumine.gearhistory;

import com.mojang.brigadier.CommandDispatcher;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.WeakHashMap;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AbstractCraftingMenu;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.GrindstoneMenu;
import net.minecraft.world.inventory.SmithingMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.block.entity.vault.VaultConfig;
import net.minecraft.world.level.storage.loot.LootTable;

public final class ItemHistory implements ModInitializer {
    static final String KEY = "lumine_item_history";
    private static final String LORE_PREFIX = "lumine.item_history.";
    private static final int PAPER = 0xD6E4ED;
    private static final int HEADER = 0xD8BDFF;
    private static final int BLUE = 0x91DEEE;
    private static final int GOLD = 0xF5CE8B;
    private static final int PINK = 0xF5A7BD;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.ROOT)
        .withZone(ZoneId.of("Europe/Moscow"));
    private static final EquipmentSlot[] ARMOR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static final net.fabricmc.fabric.api.attachment.v1.AttachmentType<UUID> LAUNCHER =
        AttachmentRegistry.createPersistent(Identifier.fromNamespaceAndPath("lumine_item_history", "launcher"), net.minecraft.core.UUIDUtil.CODEC);
    private static final WeakHashMap<ItemStack, Boolean> CHECKED_RESULTS = new WeakHashMap<>();
    private static boolean initialized;
    private static boolean active;

    @Override public void onInitialize() {
        listen();
        active = true;
    }

    private static void listen() {
        if (initialized) return;
        initialized = true;
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, context) -> register(dispatcher));
        ServerTickEvents.END_SERVER_TICK.register(ItemHistory::refreshInventories);
        PlayerBlockBreakEvents.AFTER.register((world, player, pos, state, blockEntity) ->
            mined(player.getMainHandItem(), !state.isAir(), player));
    }

    public static void activate(MinecraftServer server) {
        listen();
        if (server.getCommands().getDispatcher().getRoot().getChild("itemhistory") != null)
            throw new IllegalStateException("Existing itemhistory command");
        active = true;
        register(server.getCommands().getDispatcher());
        for (var player : server.getPlayerList().getPlayers()) server.getCommands().sendCommands(player);
    }

    public static void deactivate(MinecraftServer server) {
        active = false;
        for (var player : server.getPlayerList().getPlayers()) server.getCommands().sendCommands(player);
    }

    private static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("itemhistory").requires(source -> active && source.getPlayer() != null)
            .executes(context -> show(context.getSource().getPlayerOrException())));
    }

    private static boolean tool(ItemStack item) {
        if (item.is(net.minecraft.tags.ItemTags.AXES)) return true;
        return !weapon(item) && (item.has(DataComponents.TOOL) || item.is(Items.SHEARS) || item.is(Items.BRUSH)
            || item.is(Items.FISHING_ROD) || item.is(Items.FLINT_AND_STEEL) || item.is(Items.CARROT_ON_A_STICK)
            || item.is(Items.WARPED_FUNGUS_ON_A_STICK));
    }

    private static boolean weapon(ItemStack item) {
        return item.is(net.minecraft.tags.ItemTags.AXES) || item.is(net.minecraft.tags.ItemTags.SWORDS)
            || item.is(net.minecraft.tags.ItemTags.SPEARS) || item.is(Items.BOW) || item.is(Items.CROSSBOW)
            || item.is(Items.TRIDENT) || item.is(Items.MACE) || item.has(DataComponents.PIERCING_WEAPON)
            || item.has(DataComponents.KINETIC_WEAPON) || (item.has(DataComponents.WEAPON) && !item.has(DataComponents.TOOL));
    }

    private static boolean armor(ItemStack item) {
        var wearable = item.get(DataComponents.EQUIPPABLE);
        return (wearable != null && item.has(DataComponents.MAX_DAMAGE) && wearable.slot().isArmor()) || item.is(Items.SHIELD);
    }

    private static boolean gear(ItemStack item) {
        return item != null && !item.isEmpty() && item.getMaxStackSize() == 1
            && (tool(item) || weapon(item) || armor(item));
    }

    private static CompoundTag read(ItemStack item) {
        if (!gear(item)) return null;
        var data = item.get(DataComponents.CUSTOM_DATA);
        if (data == null) return null;
        var info = data.copyTag().getCompound(KEY).orElse(null);
        return info != null && info.read("id", net.minecraft.core.UUIDUtil.CODEC).isPresent() ? info : null;
    }

    private static UUID identity(CompoundTag info) {
        return info.read("id", net.minecraft.core.UUIDUtil.CODEC).orElseThrow();
    }

    private static void store(ItemStack item, CompoundTag info) {
        CustomData.update(DataComponents.CUSTOM_DATA, item, data -> data.put(KEY, info));
    }

    private static CompoundTag start(ItemStack item, String source, String who, String place, boolean legacy) {
        var info = new CompoundTag();
        info.store("id", net.minecraft.core.UUIDUtil.CODEC, UUID.randomUUID());
        info.putString("source", source);
        if (who != null) info.putString("player", who);
        if (place != null) info.putString("place", place);
        info.putLong("time", System.currentTimeMillis());
        if (legacy) info.putBoolean("legacy", true);
        store(item, info);
        return info;
    }

    private static String name(ServerPlayer player) {
        return player.getGameProfile().name();
    }

    private static CompoundTag touch(ItemStack item, ServerPlayer player) {
        if (!active || !gear(item) || player.isSpectator()) return null;
        var info = read(item);
        if (info == null) info = start(item, "Создано", name(player), null, true);
        return info;
    }

    public static void possessed(ItemStack item, Player player) {
        if (player instanceof ServerPlayer real) touch(item, real);
    }

    public static void projectileWeapon(ItemStack item, LivingEntity owner) {
        if (owner instanceof ServerPlayer player) touch(item, player);
    }

    public static void rememberLauncher(Projectile projectile, ItemStack weapon, LivingEntity owner) {
        if (!active || !(owner instanceof ServerPlayer player) || player.isCreative()) return;
        var info = read(weapon);
        if (info != null) ((AttachmentTarget) projectile).setAttached(LAUNCHER, identity(info));
    }

    public static void mined(ItemStack item, boolean broken, Player player) {
        if (!active || !broken || !(player instanceof ServerPlayer real) || real.isCreative() || !gear(item) || !tool(item)) return;
        var info = touch(item, real);
        if (info != null) GearStats.get(real.level().getServer()).add(identity(info), 1, 0, 0);
    }

    public static void crafted(AbstractContainerMenu menu, int index, ContainerInput click, Player player) {
        if (!active || !(player instanceof ServerPlayer real) || real.isSpectator() || index < 0 || index >= menu.slots.size()
                || (click != ContainerInput.PICKUP && click != ContainerInput.QUICK_MOVE && click != ContainerInput.SWAP
                    && click != ContainerInput.THROW)) return;
        var slot = menu.getSlot(index);
        var item = slot.getItem();
        if (!gear(item)) return;
        ItemStack base = ItemStack.EMPTY;
        String action;
        if (menu instanceof AbstractCraftingMenu bench && slot == bench.getResultSlot()) {
            for (var input : bench.getInputGridSlots()) {
                var candidate = input.getItem();
                if (candidate.is(item.getItem()) && gear(candidate)) {
                    base = candidate;
                    break;
                }
            }
            action = base.isEmpty() ? "Создано" : "Починено на верстаке";
        } else if (menu instanceof SmithingMenu smithing && index == smithing.getResultSlot()) {
            base = menu.getSlot(1).getItem();
            action = base.is(item.getItem()) ? "Нанесена отделка" : "Выковано";
        } else if (menu instanceof AnvilMenu anvil && index == anvil.getResultSlot()) {
            base = menu.getSlot(0).getItem();
            action = "Обработано на наковальне";
        } else if (menu instanceof GrindstoneMenu && index == 2) {
            base = menu.getSlot(0).getItem();
            if (base.isEmpty()) base = menu.getSlot(1).getItem();
            action = "Обработано на точиле";
        } else {
            touch(item, real);
            return;
        }
        if (CHECKED_RESULTS.put(item, Boolean.TRUE) != null) return;
        if (gear(base)) {
            var origin = touch(base, real);
            if (origin != null) store(item, origin);
            treatment(item, action, real);
        } else if (read(item) == null) {
            start(item, action, name(real), null, false);
        }
        refresh(item, real.level().getServer());
    }

    private static void treatment(ItemStack item, String action, ServerPlayer player) {
        var info = touch(item, player);
        if (info == null) return;
        ListTag history = info.getListOrEmpty("events");
        while (history.size() >= 12) history.removeFirst();
        var entry = new CompoundTag();
        entry.putString("action", action);
        entry.putString("player", name(player));
        entry.putLong("time", System.currentTimeMillis());
        history.add(entry);
        info.put("events", history);
        store(item, info);
    }

    public static void enchanted(ItemStack item, Player player) {
        if (active && player instanceof ServerPlayer real) treatment(item, "Зачаровано", real);
    }

    public static void automatic(ItemStack item) {
        if (active && gear(item) && read(item) == null) start(item, "Создано автосборщиком", null, null, false);
    }

    public static void loot(Container container, ResourceKey<LootTable> table, Player player) {
        if (!active || table == null || !table.identifier().getPath().startsWith("chests/")) return;
        String origin = table.identifier().getPath().substring("chests/".length());
        String place = switch (origin) {
            case "ancient_city", "ancient_city_ice_box" -> "древний город";
            case "simple_dungeon" -> "сокровищница";
            case "desert_pyramid" -> "пустынный храм";
            case "jungle_temple" -> "храм в джунглях";
            case "end_city_treasure" -> "город Края";
            case "nether_bridge" -> "крепость Незера";
            case "abandoned_mineshaft" -> "заброшенная шахта";
            case "woodland_mansion" -> "лесной особняк";
            case "ruined_portal" -> "разрушенный портал";
            default -> {
                if (origin.startsWith("trial_chambers/")) yield "камера испытаний";
                if (origin.startsWith("bastion")) yield "бастион";
                if (origin.startsWith("stronghold")) yield "крепость";
                if (origin.startsWith("shipwreck")) yield "затонувший корабль";
                yield "сундук в сгенерированной структуре";
            }
        };
        boolean changed = false;
        for (int i = 0; i < container.getContainerSize(); i++) {
            var stack = container.getItem(i);
            if (!gear(stack) || read(stack) != null) continue;
            start(stack, "Найдено", player instanceof ServerPlayer real ? name(real) : null, place, false);
            changed = true;
        }
        if (changed) container.setChanged();
    }

    public static void vault(List<ItemStack> rewards, Player player, VaultConfig config) {
        if (!active) return;
        String place = config.lootTable().identifier().getPath().contains("ominous")
            ? "зловещее хранилище" : "хранилище испытаний";
        for (var stack : rewards) {
            if (gear(stack) && read(stack) == null)
                start(stack, "Награда", player instanceof ServerPlayer real ? name(real) : null, place, false);
        }
    }

    public record Hit(MinecraftServer server, float health, float absorption, UUID weapon, List<UUID> armor) {}

    public static Hit beforeDamage(LivingEntity victim, DamageSource source) {
        if (!active) return null;
        UUID attacking = null;
        if (source.is(DamageTypes.PLAYER_ATTACK) || source.is(DamageTypes.MACE_SMASH) || source.is(DamageTypes.SPEAR)
                || source.is(DamageTypes.ARROW) || source.is(DamageTypes.TRIDENT) || source.is(DamageTypes.FIREWORKS)) {
            if (source.getDirectEntity() instanceof Projectile projectile)
                attacking = ((AttachmentTarget) projectile).getAttached(LAUNCHER);
            var stack = source.getWeaponItem();
            if (gear(stack) && weapon(stack)) {
                CompoundTag info = read(stack);
                if (source.getEntity() instanceof ServerPlayer actor) {
                    if (actor.isCreative()) info = null;
                    else if (info == null && source.getDirectEntity() == actor) info = touch(stack, actor);
                } else if (source.getDirectEntity() == source.getEntity()) {
                    info = null;
                }
                if (info != null) attacking = identity(info);
            }
        }
        if (attacking == null) return null;
        // The last record field remains compatible with already loaded server code.
        return new Hit(victim.level().getServer(), victim.getHealth(), victim.getAbsorptionAmount(), attacking, List.of());
    }

    public static void dealt(boolean accepted, Hit event, LivingEntity victim) {
        if (!accepted || event == null) return;
        double damage = Math.max(0, event.health - victim.getHealth())
            + Math.max(0, event.absorption - victim.getAbsorptionAmount());
        if (!Double.isFinite(damage) || damage <= 0) return;
        var stats = GearStats.get(event.server);
        if (event.weapon != null) stats.add(event.weapon, 0, damage, 0);

    }

    private static void refreshInventories(MinecraftServer server) {
        if (!active || server.getTickCount() % 10 != 0) return;
        for (var player : server.getPlayerList().getPlayers()) {
            var inventory = player.getInventory();
            for (int i = 0; i < inventory.getContainerSize(); i++) {
                var item = inventory.getItem(i);
                boolean registered = gear(item) && read(item) == null && touch(item, player) != null;
                if (refresh(item, server) || registered) inventory.setChanged();
            }
            if (player.containerMenu == player.inventoryMenu) continue;
            for (var slot : player.containerMenu.slots) {
                if (slot.container != inventory && refresh(slot.getItem(), server)) slot.setChanged();
            }
        }
    }

    private static boolean managed(Component line) {
        return line.getContents() instanceof TranslatableContents contents && contents.getKey().startsWith(LORE_PREFIX);
    }

    private static Component line(String key, String text, int color) {
        return Component.translatableWithFallback(LORE_PREFIX + key, text).withColor(color)
            .withStyle(style -> style.withItalic(false));
    }

    private static String entry(CompoundTag info) {
        var text = new StringBuilder(info.getStringOr("source", info.getStringOr("action", "")));
        info.getString("place").ifPresent(place -> text.append(" · ").append(place));
        info.getString("player").ifPresent(player -> text.append(" · ").append(player));
        return text.toString();
    }

    private static String hearts(double value) {
        long tenths = Math.round(value * 5);
        return (tenths / 10) + (tenths % 10 == 0 ? "" : "," + (tenths % 10)) + " ❤";
    }

    private static List<Component> details(ItemStack stack, CompoundTag history, MinecraftServer server) {
        var lines = new ArrayList<Component>();
        lines.add(line("origin", entry(history), HEADER));
        var events = history.getListOrEmpty("events");
        if (!events.isEmpty()) lines.add(line("latest", entry(events.getCompoundOrEmpty(events.size() - 1)), PAPER));
        var stats = GearStats.get(server).read(identity(history));
        if (tool(stack)) lines.add(line("blocks", "Сломано · " + stats.blocks(), BLUE));
        if (weapon(stack)) lines.add(line("dealt", "Нанесено урона · " + hearts(stats.dealt()), GOLD));
        if (armor(stack) && !stack.is(Items.SHIELD)) lines.add(line("absorbed", "Поглощено урона · " + hearts(ArmorAbsorption.read(server, identity(history))), PINK));
        return lines;
    }

    static boolean refresh(ItemStack stack, MinecraftServer server) {
        var info = read(stack);
        if (info == null) return false;
        var original = stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines();
        var composed = new ArrayList<Component>();
        for (Component value : original) if (!managed(value)) composed.add(value);
        var history = details(stack, info, server);
        if (composed.size() + history.size() > ItemLore.MAX_LINES) return false;
        composed.addAll(history);
        if (original.equals(composed)) return false;
        stack.set(DataComponents.LORE, new ItemLore(composed));
        return true;
    }

    private static int show(ServerPlayer player) {
        var stack = player.getMainHandItem();
        var info = touch(stack, player);
        if (info == null) {
            player.sendSystemMessage(Component.literal("Возьми в основную руку инструмент, оружие или броню.").withColor(PINK));
            return 0;
        }
        var server = player.level().getServer();
        refresh(stack, server);
        for (Component line : details(stack, info, server)) player.sendSystemMessage(line);
        if (info.getBooleanOr("legacy", false)) player.sendSystemMessage(Component.literal(
            "Ник записан при первой регистрации этой старой вещи после обновления.").withColor(PAPER));
        player.sendSystemMessage(Component.literal("Первая запись · " + DATE.format(Instant.ofEpochMilli(info.getLongOr("time", 0)))).withColor(PAPER));
        for (var event : info.getListOrEmpty("events")) {
            if (event instanceof CompoundTag work) player.sendSystemMessage(Component.literal(
                DATE.format(Instant.ofEpochMilli(work.getLongOr("time", 0))) + " · " + entry(work)).withColor(PAPER));
        }
        return 1;
    }
}
