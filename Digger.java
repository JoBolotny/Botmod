package com.example.companionbot.ai;

import com.example.companionbot.config.BotConfig;
import com.example.companionbot.entity.BotActions;
import com.example.companionbot.entity.CompanionEntity;
import com.example.companionbot.util.BlockUtil;
import com.example.companionbot.util.LoadedView;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * «Туннелёр»: планирует путь A* через твёрдую породу (с учётом стоимости копания),
 * избегает лавы/воды/непробиваемых блоков и затем проходит его, пробивая нужные клетки.
 * Шаги: горизонтальные, подъём на 1 (ступенька) и спуск до 3 блоков.
 */
public final class Digger {
    public enum State { RUNNING, DONE, FAILED }

    private static final int[][] DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private final CompanionEntity bot;
    private final List<BlockPos> path = new ArrayList<>();
    private Set<BlockPos> goals = new HashSet<>();
    private int idx;
    private int stuckTicks;
    private int totalTicks;
    private Vec3d lastPos = Vec3d.ZERO;
    private int cellsDone;
    public String failReason = "";

    public Digger(CompanionEntity bot) { this.bot = bot; }

    public boolean hasPath() { return !path.isEmpty(); }

    public int cellsDone() { return cellsDone; }

    public BlockPos previousCell() { return idx >= 2 ? path.get(idx - 2) : (idx >= 1 ? path.get(idx - 1) : null); }

    public void cancel() {
        path.clear();
        idx = 0;
        bot.actions().cancelBreak();
    }

    private static final class Node implements Comparable<Node> {
        final BlockPos pos;
        final long key;
        final double g, f;
        Node parent;

        Node(BlockPos pos, double g, double f) { this.pos = pos; this.key = pos.asLong(); this.g = g; this.f = f; }

        @Override public int compareTo(Node o) { return Double.compare(f, o.f); }
    }

    private record Move(BlockPos pos, double cost) {}

    // ================================================================== планирование

    /** Цели — клетки, где должны оказаться НОГИ бота. */
    public boolean plan(Collection<BlockPos> goalCells, int maxNodes) {
        path.clear();
        idx = 0;
        stuckTicks = 0;
        totalTicks = 0;
        failReason = "";
        goals = new HashSet<>();
        for (BlockPos g : goalCells) goals.add(g.toImmutable());
        if (goals.isEmpty()) { failReason = "нет целей"; return false; }

        LoadedView view = new LoadedView(bot.getWorld());
        BlockPos start = bot.getBlockPos();
        Map<Long, Node> best = new HashMap<>();
        Set<Long> closed = new HashSet<>();
        PriorityQueue<Node> open = new PriorityQueue<>();
        Node s = new Node(start, 0, heuristic(start));
        best.put(s.key, s);
        open.add(s);
        Node found = null;
        int expanded = 0;
        while (!open.isEmpty() && expanded < maxNodes) {
            Node cur = open.poll();
            if (!closed.add(cur.key)) continue;
            expanded++;
            if (goals.contains(cur.pos)) { found = cur; break; }
            for (int[] d : DIRS) {
                for (int dy = 1; dy >= -3; dy--) {
                    Move mv = evaluate(view, cur.pos, d[0], d[1], dy);
                    if (mv == null) continue;
                    long k = mv.pos().asLong();
                    if (closed.contains(k)) continue;
                    double g = cur.g + mv.cost();
                    Node ex = best.get(k);
                    if (ex != null && ex.g <= g) continue;
                    Node n = new Node(mv.pos(), g, g + heuristic(mv.pos()));
                    n.parent = cur;
                    best.put(k, n);
                    open.add(n);
                }
            }
        }
        if (found == null) {
            failReason = expanded >= maxNodes ? "слишком далеко или сложно" : "безопасный путь не найден";
            return false;
        }
        LinkedList<BlockPos> rev = new LinkedList<>();
        for (Node n = found; n != null; n = n.parent) rev.addFirst(n.pos);
        path.addAll(rev);
        return true;
    }

    private double heuristic(BlockPos p) {
        double best = Double.MAX_VALUE;
        for (BlockPos g : goals) {
            double h = Math.abs(g.getX() - p.getX()) + Math.abs(g.getZ() - p.getZ()) + Math.abs(g.getY() - p.getY()) * 0.7;
            if (h < best) best = h;
        }
        return best;
    }

    /** Клетки, которые должны быть свободны при шаге из c в соседний столбец с изменением высоты dy. */
    private static List<BlockPos> cellsFor(BlockPos c, int dx, int dz, int dy) {
        int nx = c.getX() + dx, nz = c.getZ() + dz, fy = c.getY() + dy;
        List<BlockPos> cells = new ArrayList<>();
        if (dy > 0) {
            cells.add(c.up(2));
            cells.add(new BlockPos(nx, fy, nz));
            cells.add(new BlockPos(nx, fy + 1, nz));
        } else if (dy == 0) {
            cells.add(new BlockPos(nx, fy, nz));
            cells.add(new BlockPos(nx, fy + 1, nz));
        } else {
            for (int y = c.getY() + 1; y >= fy; y--) cells.add(new BlockPos(nx, y, nz));
        }
        return cells;
    }

    private Move evaluate(LoadedView v, BlockPos c, int dx, int dz, int dy) {
        int nx = c.getX() + dx, nz = c.getZ() + dz;
        if (!v.isLoaded(nx, nz)) return null;
        BlockPos f = new BlockPos(nx, c.getY() + dy, nz);
        double cost = 1.0 + (dy < 0 ? 0.25 * -dy : 0) + (dy > 0 ? 0.5 : 0);
        for (BlockPos p : cellsFor(c, dx, dz, dy)) {
            double cc = cellCost(v, p);
            if (cc < 0) return null;
            cost += cc;
        }
        BlockPos floor = f.down();
        BlockState fs = v.get(floor);
        if (!BlockUtil.isSupport(v.world, floor, fs)) return null;
        return new Move(f, cost);
    }

    /** -1 — клетка непроходима; иначе стоимость (0 — воздух). */
    private double cellCost(LoadedView v, BlockPos p) {
        BlockState s = v.get(p);
        if (BlockUtil.hasFluid(s) || BlockUtil.isHazard(s)) return -1;
        if (BlockUtil.lavaNear(v, p.getX(), p.getY(), p.getZ())) return -1;
        if (BlockUtil.isPassable(v.world, p, s)) return 0;
        if (!BlockUtil.canBreak(v.world, p, s)) return -1;
        if (BlockUtil.waterNear(v, p.getX(), p.getY(), p.getZ())) return -1;
        double hardness = Math.max(0.0, s.getHardness(v.world, p));
        double cost = 2.5 + Math.min(hardness, 6.0) * 0.4;
        if (BlockUtil.isFalling(v.get(p.up()))) cost += 3;
        return cost;
    }

    // ================================================================== выполнение

    public State tick() {
        if (path.isEmpty()) { failReason = "пути нет"; return State.FAILED; }
        if (++totalTicks > 20 * 180) { failReason = "слишком долго"; return State.FAILED; }
        World w = bot.getWorld();
        BotConfig cfg = BotConfig.get();

        while (idx < path.size() && reached(path.get(idx))) { idx++; cellsDone++; }
        if (idx >= path.size()) return State.DONE;
        BlockPos next = path.get(idx);
        BlockPos cur = bot.getBlockPos();
        if (cur.getManhattanDistance(next) > 5) { failReason = "сбился с пути"; return State.FAILED; }

        BlockPos from = idx > 0 ? path.get(idx - 1) : cur;
        int dx = next.getX() - from.getX(), dz = next.getZ() - from.getZ(), dy = next.getY() - from.getY();
        if (Math.abs(dx) + Math.abs(dz) == 1) {
            List<BlockPos> need = new ArrayList<>(cellsFor(from, dx, dz, dy));
            need.sort(Comparator.comparingDouble(p -> bot.getEyePos().squaredDistanceTo(Vec3d.ofCenter(p))));
            for (BlockPos p : need) {
                BlockState s = w.getBlockState(p);
                if (BlockUtil.isPassable(w, p, s)) continue;
                if (BlockUtil.hasFluid(s)) { failReason = "жидкость на пути"; return State.FAILED; }
                if (!BlockUtil.canBreak(w, p, s)) { failReason = "непробиваемый блок"; return State.FAILED; }
                if (BlockUtil.lavaNear(new LoadedView(w), p.getX(), p.getY(), p.getZ())) { failReason = "рядом лава"; return State.FAILED; }
                bot.getNavigation().stop();
                BotActions.BreakResult r = bot.actions().breakBlock(p);
                if (r == BotActions.BreakResult.IMPOSSIBLE) { failReason = "не могу сломать блок"; return State.FAILED; }
                stuckTicks = 0;
                return State.RUNNING;
            }
        }
        // всё свободно — идём
        bot.getNavigation().stop();
        bot.getMoveControl().moveTo(next.getX() + 0.5, next.getY(), next.getZ() + 0.5, cfg.moveSpeed);
        bot.getLookControl().lookAt(next.getX() + 0.5, next.getY() + 1.2, next.getZ() + 0.5);

        Vec3d pos = bot.getPos();
        if (pos.squaredDistanceTo(lastPos) < 0.0004) stuckTicks++; else stuckTicks = 0;
        lastPos = pos;
        if (stuckTicks == 25) bot.getJumpControl().setActive();
        if (stuckTicks > 90) { failReason = "застрял"; return State.FAILED; }
        return State.RUNNING;
    }

    private boolean reached(BlockPos node) {
        BlockPos cur = bot.getBlockPos();
        if (!cur.equals(node)) return false;
        return Math.abs(bot.getX() - (node.getX() + 0.5)) < 0.45 && Math.abs(bot.getZ() - (node.getZ() + 0.5)) < 0.45;
    }
}
