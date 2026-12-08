package ru.lumine.gearhistory;

import com.mojang.serialization.Codec;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

public final class ArmorAbsorption extends SavedData {
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static final int[] FACTORIAL = {1, 1, 2, 6, 24};
    private static final SavedDataType<ArmorAbsorption> TYPE = new SavedDataType<>(
        Identifier.fromNamespaceAndPath("lumine_item_history", "armor_absorption"), () -> new ArmorAbsorption(Map.of()),
        Codec.unboundedMap(Codec.STRING, Codec.DOUBLE).xmap(ArmorAbsorption::new, data -> data.entries), null);
    private final Map<String, Double> entries;

    private ArmorAbsorption(Map<String, Double> entries) {
        this.entries = new HashMap<>(entries);
    }

    private static ArmorAbsorption get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    static double read(MinecraftServer server, UUID item) {
        return get(server).entries.getOrDefault(item.toString(), 0D);
    }

    private record Piece(UUID id, double points, double toughness) {}
    public record Hit(ServerPlayer player, DamageSource source, float incoming, double baseArmor,
                      double baseToughness, List<Piece> pieces) {}

    public static Hit before(LivingEntity victim, DamageSource source, float damage) {
        if (!(victim instanceof ServerPlayer player) || player.isCreative() || player.isSpectator()
                || damage <= 0 || !Float.isFinite(damage) || source.is(DamageTypeTags.BYPASSES_ARMOR)) return null;
        var pieces = new ArrayList<Piece>(4);
        double baseArmor = player.getAttributeValue(Attributes.ARMOR);
        double baseToughness = player.getAttributeValue(Attributes.ARMOR_TOUGHNESS);
        for (var slot : SLOTS) {
            var item = player.getItemBySlot(slot);
            if (item.isEmpty()) continue;
            var attributes = item.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
            double points = attributes.compute(Attributes.ARMOR, 0, slot);
            double toughness = attributes.compute(Attributes.ARMOR_TOUGHNESS, 0, slot);
            if (!Double.isFinite(points) || !Double.isFinite(toughness) || (points <= 0 && toughness <= 0)) continue;
            ItemHistory.possessed(item, player);
            var custom = item.get(DataComponents.CUSTOM_DATA);
            if (custom == null) continue;
            UUID id = custom.copyTag().getCompoundOrEmpty(ItemHistory.KEY).read("id", UUIDUtil.CODEC).orElse(null);
            if (id == null) continue;
            pieces.add(new Piece(id, points, toughness));
            baseArmor -= points;
            baseToughness -= toughness;
        }
        if (pieces.isEmpty()) return null;
        return new Hit(player, source, damage, Math.max(0, baseArmor), Math.max(0, baseToughness), pieces);
    }

    public static void after(float remaining, Hit hit) {
        if (hit == null || !Float.isFinite(remaining)) return;
        double blocked = hit.incoming - Math.max(0, remaining);
        if (blocked <= 0) return;
        int count = hit.pieces.size();
        int all = (1 << count) - 1;
        var damageBySet = new double[all + 1];
        for (int set = 0; set <= all; set++) {
            double armor = hit.baseArmor;
            double toughness = hit.baseToughness;
            for (int index = 0; index < count; index++) {
                if ((set & (1 << index)) == 0) continue;
                var piece = hit.pieces.get(index);
                armor += piece.points;
                toughness += piece.toughness;
            }
            damageBySet[set] = CombatRules.getDamageAfterAbsorb(hit.player, hit.incoming, hit.source,
                Mth.floor(armor), (float) toughness);
        }
        double modeledTotal = hit.incoming - damageBySet[all];
        double modeledGear = damageBySet[0] - damageBySet[all];
        if (modeledTotal <= 0 || modeledGear <= 0) return;

        // Average each piece's extra mitigation over every order in which the armor could be equipped.
        // This shares nonlinear effects such as toughness and the armor cap between the pieces.
        var contributions = new double[count];
        double totalContribution = 0;
        for (int index = 0; index < count; index++) {
            int bit = 1 << index;
            double contribution = 0;
            for (int set = 0; set < all; set++) {
                if ((set & bit) != 0) continue;
                int size = Integer.bitCount(set);
                double weight = (double) FACTORIAL[size] * FACTORIAL[count - size - 1] / FACTORIAL[count];
                contribution += weight * (damageBySet[set] - damageBySet[set | bit]);
            }
            contributions[index] = Math.max(0, contribution);
            totalContribution += contributions[index];
        }
        if (totalContribution <= 0) return;
        double gearShare = blocked * Math.min(1, modeledGear / modeledTotal);
        var data = get(hit.player.level().getServer());
        for (int index = 0; index < count; index++) {
            double share = gearShare * contributions[index] / totalContribution;
            if (share > 0) data.entries.merge(hit.pieces.get(index).id.toString(), share, Double::sum);
        }
        data.setDirty();
    }
}
