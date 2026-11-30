package com.example.companionbot.build;

import com.example.companionbot.entity.CompanionEntity;
import com.example.companionbot.task.Priority;
import com.example.companionbot.task.Task;
import com.example.companionbot.util.BlockUtil;
import com.example.companionbot.util.Txt;
import net.minecraft.block.BlockState;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Шаг 2: выбор площадки. Ищет ровный (перепад ≤ 2) свободный участок рядом с владельцем: без воды, деревьев
 * и чужих построек; дверь поворачивается к игроку. Считает, что надо расчистить и чем подсыпать.
 */
public class FindSiteTask extends Task {
    private record Cand(BlockPos c, int rot, int x0, int z0, int minH, int maxH, double score) {}

    private final BuildSession s;

    public FindSiteTask(CompanionEntity bot, BuildSession s) {
        super(bot, Priority.COMMAND);
        this.s = s;
        this.quiet = true;
    }

    @Override public String describe() { return "ищу площадку под «" + s.bp.ru + "»"; }

    static int rotFor(Direction d) {
        return switch (d) { case SOUTH -> 0; case WEST -> 1; case NORTH -> 2; default -> 3; };
    }

    @Override
    protected Status run() {
        World w = bot.getWorld();
        ServerPlayerEntity owner = bot.getOwner();
        BlockPos center = (owner != null && owner.getWorld() == w) ? owner.getBlockPos() : bot.getBlockPos();
        int R = 22;
        Blueprint bp = s.bp;
        List<Cand> cands = new ArrayList<>();

        for (int dx = -R; dx <= R; dx += 2) {
            for (int dz = -R; dz <= R; dz += 2) {
                int d2 = dx * dx + dz * dz;
                if (d2 < 36 || d2 > R * R) continue;
                BlockPos c = center.add(dx, 0, dz);
                int rot = rotFor(Direction.getFacing(-dx, 0, -dz));
                int fw = rot % 2 == 0 ? bp.w : bp.d, fd = rot % 2 == 0 ? bp.d : bp.w;
                int x0 = c.getX() - fw / 2, z0 = c.getZ() - fd / 2;
                int minH = Integer.MAX_VALUE, maxH = Integer.MIN_VALUE;
                boolean ok = true;
                for (int x = x0; x < x0 + fw && ok; x++) {
                    for (int z = z0; z < z0 + fd; z++) {
                        if (!w.isChunkLoaded(x >> 4, z >> 4)) { ok = false; break; }
                        int h = w.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z);
                        BlockState g = w.getBlockState(new BlockPos(x, h - 1, z));
                        if (BlockUtil.hasFluid(g) || g.isIn(BlockTags.LOGS) || g.isIn(BlockTags.LEAVES) || !BlockUtil.isNatural(g)) { ok = false; break; }
                        minH = Math.min(minH, h);
                        maxH = Math.max(maxH, h);
                        if (maxH - minH > 2) { ok = false; break; }
                    }
                }
                if (!ok) continue;
                cands.add(new Cand(c, rot, x0, z0, minH, maxH, (maxH - minH) * 6.0 + Math.sqrt(d2) * 0.4));
            }
        }
        cands.sort(Comparator.comparingDouble(Cand::score));

        int checked = 0;
        for (Cand cd : cands) {
            if (++checked > 12) break;
            if (tryAccept(w, cd, center)) return Status.SUCCESS;
        }
        result = "Не нашёл ровной свободной площадки для «" + bp.ru + "» рядом с тобой (радиус " + R
                + " блоков). Выйди на открытое ровное место без деревьев и воды и повтори команду.";
        return Status.FAILED;
    }

    /** Проверка объёма над площадкой: нет воды, брёвен и чужих построек; всё лишнее — в список расчистки. */
    private boolean tryAccept(World w, Cand cd, BlockPos center) {
        Blueprint bp = s.bp;
        int fw = cd.rot() % 2 == 0 ? bp.w : bp.d, fd = cd.rot() % 2 == 0 ? bp.d : bp.w;
        int fy = cd.maxH() - 1;                    // мировая высота слоя пола
        int top = bp.topY();
        List<BlockPos> clear = new ArrayList<>();
        List<BlockPos> fill = new ArrayList<>();
        for (int x = cd.x0(); x < cd.x0() + fw; x++) {
            for (int z = cd.z0(); z < cd.z0() + fd; z++) {
                for (int y = fy; y <= fy + top + 1; y++) {
                    BlockPos p = new BlockPos(x, y, z);
                    BlockState st = w.getBlockState(p);
                    if (st.isAir()) continue;
                    if (BlockUtil.hasFluid(st) || st.isIn(BlockTags.LOGS)) return false;
                    if (!BlockUtil.canBreak(w, p, st) || !(BlockUtil.isNatural(st) || st.isReplaceable())) return false;
                    clear.add(p);
                }
                int h = w.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z);
                for (int y = h; y < fy; y++) fill.add(new BlockPos(x, y, z));
            }
        }
        clear.sort(Comparator.comparingInt((BlockPos p) -> -p.getY()));
        s.origin = new BlockPos(cd.x0(), fy, cd.z0());
        s.rot = cd.rot();
        s.clear.clear();
        s.clear.addAll(clear);
        s.fill.clear();
        s.fill.addAll(fill);
        s.computePlacements();
        BlockPos from = bot.getBlockPos();
        bot.say("Выбрал площадку: " + Txt.where(from, s.center) + ", перепад высот " + (cd.maxH() - cd.minH())
                + ". Расчистить блоков: " + clear.size() + ", подсыпать: " + fill.size() + ". Дверь будет смотреть в твою сторону.");
        return true;
    }
}
