package com.example.companionbot.util;

import com.example.companionbot.config.BotConfig;
import net.minecraft.block.AbstractFireBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.BlockWithEntity;
import net.minecraft.block.FallingBlock;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockView;

public final class BlockUtil {
    private BlockUtil() {}

    public static boolean isLava(BlockState s) { return s.getFluidState().isIn(FluidTags.LAVA); }

    public static boolean isWater(BlockState s) { return s.getFluidState().isIn(FluidTags.WATER); }

    public static boolean hasFluid(BlockState s) { return !s.getFluidState().isEmpty(); }

    public static boolean isLeaves(BlockState s) { return s.isIn(BlockTags.LEAVES); }

    public static boolean isLog(BlockState s) { return s.isIn(BlockTags.LOGS); }

    /** Блок, на который нельзя наступать/в котором нельзя стоять. */
    public static boolean isHazard(BlockState s) {
        return s.getBlock() instanceof AbstractFireBlock
                || s.isOf(Blocks.CACTUS) || s.isOf(Blocks.MAGMA_BLOCK) || s.isOf(Blocks.SWEET_BERRY_BUSH)
                || s.isOf(Blocks.COBWEB) || s.isOf(Blocks.POWDER_SNOW) || s.isOf(Blocks.WITHER_ROSE)
                || s.isOf(Blocks.CAMPFIRE) || s.isOf(Blocks.SOUL_CAMPFIRE) || s.isOf(Blocks.BUBBLE_COLUMN);
    }

    /** Можно ли пройти сквозь клетку (воздух, трава, факел...) без опасностей и жидкостей. */
    public static boolean isPassable(BlockView w, BlockPos pos, BlockState s) {
        if (hasFluid(s) || isHazard(s)) return false;
        return s.getCollisionShape(w, pos).isEmpty();
    }

    /** Твёрдая безопасная опора под ногами. */
    public static boolean isSupport(BlockView w, BlockPos pos, BlockState s) {
        if (hasFluid(s) || isHazard(s)) return false;
        return s.isSideSolidFullSquare(w, pos, Direction.UP);
    }

    public static boolean isFalling(BlockState s) { return s.getBlock() instanceof FallingBlock; }

    /** Политика: что бот вправе ломать. Не трогаем постройки игрока, контейнеры, бедрок и т.п. */
    public static boolean canBreak(BlockView w, BlockPos pos, BlockState s) {
        if (s.isAir()) return true;
        float hardness = s.getHardness(w, pos);
        if (hardness < 0 || hardness >= 50) return false;               // бедрок, обсидиан, барьер...
        if (s.getBlock() instanceof BlockWithEntity) return false;      // сундуки, печи, таблички...
        if (BotConfig.get().breakNonNaturalBlocks) return true;
        return isNatural(s);
    }

    public static boolean isNatural(BlockState s) {
        return s.isIn(BlockTags.BASE_STONE_OVERWORLD) || s.isIn(BlockTags.BASE_STONE_NETHER)
                || s.isIn(BlockTags.DIRT) || s.isIn(BlockTags.SAND) || s.isIn(BlockTags.LEAVES)
                || s.isIn(BlockTags.LOGS) || s.isIn(BlockTags.COAL_ORES) || s.isIn(BlockTags.IRON_ORES)
                || s.isIn(BlockTags.COPPER_ORES) || s.isIn(BlockTags.GOLD_ORES) || s.isIn(BlockTags.REDSTONE_ORES)
                || s.isIn(BlockTags.LAPIS_ORES) || s.isIn(BlockTags.DIAMOND_ORES) || s.isIn(BlockTags.EMERALD_ORES)
                || s.isIn(BlockTags.FLOWERS) || s.isIn(BlockTags.SNOW)
                || s.isOf(Blocks.GRAVEL) || s.isOf(Blocks.CLAY) || s.isOf(Blocks.SANDSTONE)
                || s.isOf(Blocks.RED_SANDSTONE) || s.isOf(Blocks.NETHER_QUARTZ_ORE) || s.isOf(Blocks.NETHER_GOLD_ORE)
                || s.isOf(Blocks.ANCIENT_DEBRIS) || s.isOf(Blocks.GRASS) || s.isOf(Blocks.TALL_GRASS)
                || s.isOf(Blocks.FERN) || s.isOf(Blocks.DEAD_BUSH) || s.isOf(Blocks.VINE) || s.isOf(Blocks.MOSS_BLOCK)
                || s.isOf(Blocks.TUFF) || s.isOf(Blocks.CALCITE) || s.isOf(Blocks.DRIPSTONE_BLOCK)
                || s.isOf(Blocks.COBBLESTONE) || s.isOf(Blocks.MOSSY_COBBLESTONE);
    }

    /** Есть ли лава в 6 соседних клетках (опасно ломать/стоять рядом). */
    public static boolean lavaNear(LoadedView v, int x, int y, int z) {
        return isLava(v.get(x + 1, y, z)) || isLava(v.get(x - 1, y, z)) || isLava(v.get(x, y, z + 1))
                || isLava(v.get(x, y, z - 1)) || isLava(v.get(x, y + 1, z)) || isLava(v.get(x, y - 1, z));
    }

    public static boolean waterNear(LoadedView v, int x, int y, int z) {
        return isWater(v.get(x + 1, y, z)) || isWater(v.get(x - 1, y, z)) || isWater(v.get(x, y, z + 1))
                || isWater(v.get(x, y, z - 1)) || isWater(v.get(x, y + 1, z));
    }
}
