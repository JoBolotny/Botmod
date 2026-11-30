package com.example.companionbot.memory;

import com.example.companionbot.entity.CompanionEntity;
import net.minecraft.block.entity.BarrelBlockEntity;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Память бота: игроки, деревья, руда, структуры, сундуки, безопасные места, постройки. */
public class BotMemory {
    public enum Kind {
        PLAYER("Игроки"), TREE("Деревья"), ORE("Руда"), STRUCTURE("Структуры"), CHEST("Сундуки"),
        SAFE("Безопасные места"), BUILD("Постройки"), HOME("Дом/база"), DEATH("Места гибели"), PLACE("Метки");

        public final String title;

        Kind(String title) { this.title = title; }
    }

    public static class Entry {
        public final Kind kind;
        public final String name;
        public final BlockPos pos;
        public final String dim;
        public long tick;

        public Entry(Kind kind, String name, BlockPos pos, String dim, long tick) {
            this.kind = kind;
            this.name = name;
            this.pos = pos;
            this.dim = dim;
            this.tick = tick;
        }
    }

    private static final int MAX_ENTRIES = 400;
    private static final int MAX_PER_KIND = 80;
    private final List<Entry> entries = new ArrayList<>();

    public static String dimOf(World w) { return w.getRegistryKey().getValue().toString(); }

    public void remember(Kind kind, String name, BlockPos pos, World world) {
        String dim = dimOf(world);
        long now = world.getTime();
        for (Entry e : entries) {
            if (e.kind != kind || !e.dim.equals(dim)) continue;
            boolean sameName = e.name.equalsIgnoreCase(name);
            if (kind == Kind.PLAYER && sameName) { replace(e, new Entry(kind, name, pos.toImmutable(), dim, now)); return; }
            if (sameName && e.pos.getSquaredDistance(pos) <= 9) { e.tick = now; return; }
        }
        entries.add(new Entry(kind, name, pos.toImmutable(), dim, now));
        trim(kind);
    }

    private void replace(Entry old, Entry fresh) { entries.set(entries.indexOf(old), fresh); }

    private void trim(Kind kind) {
        long count = entries.stream().filter(e -> e.kind == kind).count();
        while (count > MAX_PER_KIND) {
            entries.stream().filter(e -> e.kind == kind).min(Comparator.comparingLong(e -> e.tick)).ifPresent(entries::remove);
            count--;
        }
        while (entries.size() > MAX_ENTRIES) {
            entries.stream().filter(e -> e.kind == Kind.TREE || e.kind == Kind.ORE)
                    .min(Comparator.comparingLong(e -> e.tick)).ifPresentOrElse(entries::remove, () -> entries.remove(0));
        }
    }

    /** Ближайшая запись. name == null — любое имя; поиск по подстроке без учёта регистра. */
    public Entry nearest(Kind kind, String name, BlockPos from, World world) {
        String dim = dimOf(world);
        Entry best = null;
        double bd = Double.MAX_VALUE;
        for (Entry e : entries) {
            if (e.kind != kind || !e.dim.equals(dim)) continue;
            if (name != null && !e.name.toLowerCase().contains(name.toLowerCase())) continue;
            double d = e.pos.getSquaredDistance(from);
            if (d < bd) { bd = d; best = e; }
        }
        return best;
    }

    public List<Entry> list(Kind kind) {
        List<Entry> out = new ArrayList<>();
        for (Entry e : entries) if (e.kind == kind) out.add(e);
        return out;
    }

    public List<Entry> all() { return new ArrayList<>(entries); }

    public boolean forget(Kind kind, String name) {
        return entries.removeIf(e -> e.kind == kind && (name == null || e.name.equalsIgnoreCase(name)));
    }

    public void forgetAt(BlockPos pos, Kind kind) {
        entries.removeIf(e -> e.kind == kind && e.pos.getSquaredDistance(pos) <= 4);
    }

    // ------------------------------------------------------------------ периодическое обновление

    public void tick(CompanionEntity bot) {
        World w = bot.getWorld();
        if (bot.age % 100 == 11) {
            ServerPlayerEntity owner = bot.getOwner();
            if (owner != null && owner.getWorld() == w) remember(Kind.PLAYER, owner.getGameProfile().getName(), owner.getBlockPos(), w);
        }
        if (bot.age % 600 == 301) scanContainers(bot);
        if (bot.age % 2400 == 1200 && bot.getHealth() >= bot.getMaxHealth() * 0.9f && bot.isOnGround()
                && !bot.tasks().isDefending()) {
            if (list(Kind.SAFE).size() < 6) remember(Kind.SAFE, "безопасно", bot.getBlockPos(), w);
        }
    }

    private void scanContainers(CompanionEntity bot) {
        World w = bot.getWorld();
        ChunkPos c = new ChunkPos(bot.getBlockPos());
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                Chunk ch = w.getChunk(c.x + dx, c.z + dz, ChunkStatus.FULL, false);
                if (ch == null) continue;
                for (BlockPos p : new ArrayList<>(ch.getBlockEntityPositions())) {
                    BlockEntity be = ch.getBlockEntity(p);
                    if (be instanceof ChestBlockEntity || be instanceof BarrelBlockEntity) {
                        remember(Kind.CHEST, "сундук", p, w);
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ NBT

    public NbtCompound toNbt() {
        NbtCompound root = new NbtCompound();
        NbtList list = new NbtList();
        for (Entry e : entries) {
            NbtCompound c = new NbtCompound();
            c.putString("k", e.kind.name());
            c.putString("n", e.name);
            c.putLong("p", e.pos.asLong());
            c.putString("d", e.dim);
            c.putLong("t", e.tick);
            list.add(c);
        }
        root.put("e", list);
        return root;
    }

    public void fromNbt(NbtCompound root) {
        entries.clear();
        NbtList list = root.getList("e", NbtElement.COMPOUND_TYPE);
        for (int i = 0; i < list.size(); i++) {
            NbtCompound c = list.getCompound(i);
            try {
                entries.add(new Entry(Kind.valueOf(c.getString("k")), c.getString("n"),
                        BlockPos.fromLong(c.getLong("p")), c.getString("d"), c.getLong("t")));
            } catch (IllegalArgumentException ignored) { }
        }
    }
}
