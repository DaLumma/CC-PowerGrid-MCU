package net.dalumma.ccpowergridmcu.runtime;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.Map;

/**
 * Per-dimension storage of the chips that are plugged into sockets.
 */
public class ChipStorage extends SavedData {
    private static final String NAME = "ccpowergridmcu_chips";

    private record Entry(SocketKey key, ItemStack stack) {
        static final Codec<Entry> CODEC = RecordCodecBuilder.create(i -> i.group(
                SocketKey.CODEC.fieldOf("socket").forGetter(Entry::key),
                ItemStack.CODEC.fieldOf("chip").forGetter(Entry::stack)
        ).apply(i, Entry::new));
    }

    private final Map<SocketKey, ItemStack> chips = new HashMap<>();

    public static ChipStorage get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new Factory<>(ChipStorage::new, ChipStorage::load, null), NAME);
    }

    private static ChipStorage load(CompoundTag tag, HolderLookup.Provider registries) {
        var storage = new ChipStorage();
        var ops = registries.createSerializationContext(NbtOps.INSTANCE);
        for (var element : tag.getList("Chips", Tag.TAG_COMPOUND)) {
            Entry.CODEC.parse(ops, element).result().ifPresent(e -> storage.chips.put(e.key(), e.stack()));
        }
        return storage;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        var ops = registries.createSerializationContext(NbtOps.INSTANCE);
        var list = new ListTag();
        for (var e : chips.entrySet()) {
            Entry.CODEC.encodeStart(ops, new Entry(e.getKey(), e.getValue())).result().ifPresent(list::add);
        }
        tag.put("Chips", list);
        return tag;
    }

    public ItemStack get(SocketKey key) {
        return chips.getOrDefault(key, ItemStack.EMPTY);
    }

    public boolean has(SocketKey key) {
        return chips.containsKey(key);
    }

    public void put(SocketKey key, ItemStack stack) {
        chips.put(key, stack);
        setDirty();
    }

    public ItemStack remove(SocketKey key) {
        var stack = chips.remove(key);
        if (stack != null) setDirty();
        return stack == null ? ItemStack.EMPTY : stack;
    }

    public Map<SocketKey, ItemStack> all() {
        return chips;
    }
}
