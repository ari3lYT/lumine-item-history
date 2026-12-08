package ru.lumine.gearhistory;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

final class GearStats extends SavedData {
    record Totals(long blocks, double dealt, double received) {
        static final Totals ZERO = new Totals(0, 0, 0);
        static final Codec<Totals> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.LONG.optionalFieldOf("blocks", 0L).forGetter(Totals::blocks),
            Codec.DOUBLE.optionalFieldOf("dealt", 0D).forGetter(Totals::dealt),
            Codec.DOUBLE.optionalFieldOf("received", 0D).forGetter(Totals::received)
        ).apply(instance, Totals::new));
    }

    private static final SavedDataType<GearStats> TYPE = new SavedDataType<>(
        Identifier.fromNamespaceAndPath("lumine_item_history", "stats"), () -> new GearStats(Map.of()),
        Codec.unboundedMap(Codec.STRING, Totals.CODEC).xmap(GearStats::new, data -> data.entries), null);
    private final Map<String, Totals> entries;

    private GearStats(Map<String, Totals> entries) {
        this.entries = new HashMap<>(entries);
    }

    static GearStats get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    Totals read(UUID id) {
        return entries.getOrDefault(id.toString(), Totals.ZERO);
    }

    void add(UUID id, long blocks, double dealt, double received) {
        Totals current = read(id);
        entries.put(id.toString(), new Totals(current.blocks + blocks, current.dealt + dealt, current.received + received));
        setDirty();
    }
}
