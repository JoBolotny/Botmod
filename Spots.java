package com.example.companionbot.util;

import com.example.companionbot.ai.Mover;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

/** Поиск «стоячих» клеток рядом с целью. */
public final class Spots {
    private Spots() {}

    /** Ближайшая к from клетка, где бот может стоять, на расстоянии minR..maxR (по горизонтали) от цели. */
    public static BlockPos standNear(World w, BlockPos target, int minR, int maxR, Vec3d from) {
        BlockPos best = null;
        double bd = Double.MAX_VALUE;
        for (int dx = -maxR; dx <= maxR; dx++) {
            for (int dz = -maxR; dz <= maxR; dz++) {
                int ring = Math.max(Math.abs(dx), Math.abs(dz));
                if (ring < minR || ring > maxR) continue;
                for (int dy = 1; dy >= -2; dy--) {
                    BlockPos p = target.add(dx, dy, dz);
                    if (!w.isChunkLoaded(p)) continue;
                    if (Mover.safeStand(w, p)) {
                        double d = from.squaredDistanceTo(Vec3d.ofBottomCenter(p));
                        if (d < bd) { bd = d; best = p; }
                        break;
                    }
                }
            }
        }
        return best;
    }
}
