package com.example.companionbot.util;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;

import java.util.HashMap;
import java.util.Map;

/**
 * Безопасное чтение блоков: НИКОГДА не заставляет сервер генерировать/загружать чанки.
 * Для незагруженных чанков возвращает коренную породу (непроходимо и неразрушимо).
 */
public final class LoadedView {
    private static final BlockState UNLOADED = Blocks.BEDROCK.getDefaultState();

    public final World world;
    private final Map<Long, Chunk> chunks = new HashMap<>();
    private final Map<Long, BlockState> states = new HashMap<>();

    public LoadedView(World world) { this.world = world; }

    public boolean isLoaded(int x, int z) {
        return chunk(x >> 4, z >> 4) != null;
    }

    private Chunk chunk(int cx, int cz) {
        long key = ((long) cx & 0xFFFFFFFFL) | (((long) cz & 0xFFFFFFFFL) << 32);
        if (chunks.containsKey(key)) return chunks.get(key);
        Chunk c = world.getChunk(cx, cz, ChunkStatus.FULL, false);
        chunks.put(key, c);
        return c;
    }

    public BlockState get(BlockPos pos) { return get(pos.getX(), pos.getY(), pos.getZ()); }

    public BlockState get(int x, int y, int z) {
        if (y < world.getBottomY() || y >= world.getTopY()) return Blocks.AIR.getDefaultState();
        long key = BlockPos.asLong(x, y, z);
        BlockState cached = states.get(key);
        if (cached != null) return cached;
        Chunk c = chunk(x >> 4, z >> 4);
        BlockState s = c == null ? UNLOADED : c.getBlockState(new BlockPos(x, y, z));
        if (states.size() < 400_000) states.put(key, s);
        return s;
    }

    /** Состояние изменилось (мы сломали/поставили блок) — сбросить кэш. */
    public void invalidate() { states.clear(); }
}
