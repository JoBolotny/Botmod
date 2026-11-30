package com.example.companionbot.util;

import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

/** Поиск блоков только в уже загруженных чанках (никогда не генерирует и не подгружает мир). */
public final class Scan {
    private Scan() {}

    /** Все блоки, подходящие под условие, в цилиндре радиуса r и диапазоне высот; отсортированы по «взвешенному» расстоянию. */
    public static List<BlockPos> findAll(World w, BlockPos c, int r, int yMin, int yMax,
                                         Predicate<BlockState> pred, int limit) {
        List<BlockPos> out = new ArrayList<>();
        int lo = Math.max(yMin, w.getBottomY());
        int hi = Math.min(yMax, w.getTopY() - 1);
        BlockPos.Mutable m = new BlockPos.Mutable();
        Chunk chunk = null;
        int lastCx = Integer.MIN_VALUE, lastCz = Integer.MIN_VALUE;
        long r2 = (long) r * r;
        for (int x = c.getX() - r; x <= c.getX() + r; x++) {
            for (int z = c.getZ() - r; z <= c.getZ() + r; z++) {
                long dx = x - c.getX(), dz = z - c.getZ();
                if (dx * dx + dz * dz > r2) continue;
                int cx = x >> 4, cz = z >> 4;
                if (cx != lastCx || cz != lastCz) {
                    chunk = w.getChunk(cx, cz, ChunkStatus.FULL, false);
                    lastCx = cx;
                    lastCz = cz;
                }
                if (chunk == null) continue;
                for (int y = lo; y <= hi; y++) {
                    BlockState s = chunk.getBlockState(m.set(x, y, z));
                    if (s.isAir()) continue;
                    if (pred.test(s)) {
                        out.add(new BlockPos(x, y, z));
                        if (out.size() >= limit * 4) break;
                    }
                }
                if (out.size() >= limit * 4) break;
            }
            if (out.size() >= limit * 4) break;
        }
        out.sort(Comparator.comparingDouble(p -> weighted(c, p)));
        if (out.size() > limit) return new ArrayList<>(out.subList(0, limit));
        return out;
    }

    /** Вертикаль «дороже» горизонтали: идти вниз/вверх тяжелее. */
    public static double weighted(BlockPos a, BlockPos b) {
        double dx = a.getX() - b.getX(), dz = a.getZ() - b.getZ(), dy = (a.getY() - b.getY()) * 1.6;
        return dx * dx + dz * dz + dy * dy;
    }
}
