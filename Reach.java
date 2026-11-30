package com.example.companionbot.util;

import com.example.companionbot.entity.CompanionEntity;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

/** Достижимость блоков как у игрока в выживании (~4.5 блока) и прямая видимость. */
public final class Reach {
    private Reach() {}

    public static final double REACH = 4.4;

    public static boolean inReach(CompanionEntity bot, BlockPos pos) {
        return bot.getEyePos().squaredDistanceTo(Vec3d.ofCenter(pos)) <= REACH * REACH;
    }

    public static boolean inReach(Vec3d eye, BlockPos pos) {
        return eye.squaredDistanceTo(Vec3d.ofCenter(pos)) <= REACH * REACH;
    }

    /** Первый блок на линии взгляда к цели (сама цель, если путь свободен). null — луч ничего не задел. */
    public static BlockPos blocker(CompanionEntity bot, BlockPos target) {
        return blocker(bot, bot.getEyePos(), target);
    }

    public static BlockPos blocker(CompanionEntity bot, Vec3d eye, BlockPos target) {
        BlockHitResult hit = bot.getWorld().raycast(new RaycastContext(
                eye, Vec3d.ofCenter(target),
                RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, bot));
        if (hit.getType() == HitResult.Type.MISS) return null;
        return hit.getBlockPos();
    }

    public static boolean canTouch(CompanionEntity bot, BlockPos target) {
        if (!inReach(bot, target)) return false;
        BlockPos b = blocker(bot, target);
        return b == null || b.equals(target);
    }
}
