package com.example.companionbot.task;

import com.example.companionbot.ai.Digger;
import com.example.companionbot.config.BotConfig;
import com.example.companionbot.entity.BotActions;
import com.example.companionbot.entity.CompanionEntity;
import com.example.companionbot.memory.BotMemory;
import com.example.companionbot.util.BlockUtil;
import com.example.companionbot.util.Catalog;
import com.example.companionbot.util.Crafter;
import com.example.companionbot.util.Inv;
import com.example.companionbot.util.LoadedView;
import com.example.companionbot.util.Reach;
import com.example.companionbot.util.Scan;
import com.example.companionbot.util.Tools;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.Items;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Добыча ресурса: найти ближайший блок (с учётом глубины залегания), безопасно добраться (копая туннель A*,
 * обходя лаву/воду), добыть жилу целиком, ставить факелы в темноте, подбирать дроп.
 * Если рядом нет — спуститься на оптимальную глубину и прокладывать коридор. Останавливается при полном инвентаре.
 */
public class MineTask extends Task {
    private enum S { SCAN, GO, MINE, COLLECT, DESCEND, TUNNEL, WANDER }

    private final String resId;
    private final int amount;
    private Catalog.Res res;
    private int target;
    private int startCount;
    private String failMsg;

    private S state = S.SCAN;
    private BlockPos ore;
    private final ArrayDeque<BlockPos> vein = new ArrayDeque<>();
    private final Set<BlockPos> bad = new HashSet<>();
    private final Set<Integer> ignoredDrops = new HashSet<>();
    private final Digger digger;
    private int ticks, stateTicks, cooldown, torchCooldown, dirStart, turns, corridorLen, totalCorridor, wanders;
    private Direction corridorDir;
    private BlockPos lastTorch;
    private boolean noTorchWarned, exploreAnnounced;
    private int mined;

    public MineTask(CompanionEntity bot, String resId, int amount) {
        super(bot, Priority.COMMAND);
        this.resId = resId;
        this.amount = amount;
        this.digger = new Digger(bot);
        this.res = Catalog.ore(resId);
    }

    @Override
    public String describe() {
        int t = amount > 0 ? amount : BotConfig.get().defaultAmount;
        return "добываю " + (res == null ? resId : res.ru()) + " ×" + t;
    }

    private int got() { return Inv.count(bot, res.drop()) - startCount; }

    @Override
    protected void onStart() {
        BotConfig cfg = BotConfig.get();
        bot.mover().stop();
        if (res == null) { failMsg = "Не знаю такого ресурса: " + resId + "."; return; }
        if (!cfg.isResourceAllowed(res.id())) {
            failMsg = "Добыча «" + res.ru() + "» отключена в настройках (allowedResources).";
            return;
        }
        World w = bot.getWorld();
        if (res.dim().equals("overworld") && w.getRegistryKey() != World.OVERWORLD) {
            failMsg = "«" + res.ru() + "» добывают в Верхнем мире, а я сейчас не там.";
            return;
        }
        if (res.dim().equals("nether") && w.getRegistryKey() != World.NETHER) {
            failMsg = "«" + res.ru() + "» добывают в Незере, а я сейчас не там.";
            return;
        }
        if (res.tier() >= 0 && !Crafter.ensurePickaxe(bot, res.tier())) {
            int best = Tools.bestPickaxeTier(bot);
            failMsg = "Для добычи «" + res.ru() + "» нужна " + Tools.tierName(res.tier()) + " кирка, а у меня "
                    + (best < 0 ? "кирки нет" : Tools.tierName(best) + " кирка") + ". "
                    + (res.tier() <= 1 ? "Дай мне дерево или булыжник (Shift+ПКМ по мне) либо скажи «добудь камень»."
                    : "Дай мне железные слитки или готовую кирку (Shift+ПКМ по мне).");
            return;
        }
        target = amount > 0 ? amount : cfg.defaultAmount;
        startCount = Inv.count(bot, res.drop());
    }

    // ================================================================== цикл

    @Override
    protected Status run() {
        BotConfig cfg = BotConfig.get();
        if (failMsg != null) { result = failMsg; return Status.FAILED; }
        ticks++;
        stateTicks++;
        int got = got();
        if (got >= target) {
            result = "Добыто: " + got + " × " + res.ru() + ".";
            return Status.SUCCESS;
        }
        if (Inv.freeSlots(bot) < cfg.minFreeSlots) {
            result = "Инвентарь заполнен: добыто " + got + " из " + target + " (" + res.ru() + ").";
            return got > 0 ? Status.PARTIAL : Status.FAILED;
        }
        if (ticks > 20 * 60 * 20) {
            result = "Слишком долго ищу «" + res.ru() + "»: добыто " + got + " из " + target + ".";
            return got > 0 ? Status.PARTIAL : Status.FAILED;
        }
        World w = bot.getWorld();
        switch (state) {
            case SCAN -> scan();
            case GO -> goToOre(w);
            case MINE -> mine(w);
            case COLLECT -> collect();
            case DESCEND -> descend(w);
            case TUNNEL -> tunnel(w);
            case WANDER -> wander(w);
        }
        if (failMsg != null) { result = failMsg; return got > 0 ? Status.PARTIAL : Status.FAILED; }
        return Status.RUNNING;
    }

    private void to(S s) { state = s; stateTicks = 0; }

    // ------------------------------------------------------------------ поиск

    private void scan() {
        if (--cooldown > 0) return;
        cooldown = 10;
        BlockPos v = pollVein();
        if (v != null) { ore = v; digger.cancel(); to(S.GO); return; }
        BlockPos found = findOre();
        if (found != null) {
            ore = found;
            bot.memory().remember(BotMemory.Kind.ORE, res.id(), found, bot.getWorld());
            digger.cancel();
            to(S.GO);
            return;
        }
        explore();
    }

    private BlockPos pollVein() {
        World w = bot.getWorld();
        while (!vein.isEmpty()) {
            BlockPos p = vein.poll();
            if (!bad.contains(p) && res.matches(w.getBlockState(p))) return p;
        }
        return null;
    }

    private boolean exposed(LoadedView v, BlockPos p) {
        for (Direction d : Direction.values()) {
            BlockPos n = p.offset(d);
            BlockState s = v.get(n);
            if (!BlockUtil.hasFluid(s) && BlockUtil.isPassable(v.world, n, s)) return true;
        }
        return false;
    }

    private BlockPos findOre() {
        World w = bot.getWorld();
        BotConfig cfg = BotConfig.get();
        BlockPos c = bot.getBlockPos();
        int r = cfg.scanRadius;
        int yLo = Math.max(w.getBottomY(), c.getY() - r);
        int yHi = Math.min(w.getTopY() - 1, c.getY() + r / 2 + 4);
        List<BlockPos> list = Scan.findAll(w, c, r, yLo, yHi, res::matches, 400);
        LoadedView v = new LoadedView(w);
        BlockPos below = c.down();
        for (BlockPos p : list) {
            if (bad.contains(p) || p.equals(below)) continue;
            if (!cfg.oreXray && !exposed(v, p)) continue;
            if (BlockUtil.lavaNear(v, p.getX(), p.getY(), p.getZ())) continue;
            if (BlockUtil.waterNear(v, p.getX(), p.getY(), p.getZ())) continue;
            return p;
        }
        return null;
    }

    private void explore() {
        World w = bot.getWorld();
        if (res.tier() < 0) { wanders = 0; to(S.WANDER); return; }
        int bestY = Math.max(w.getBottomY() + 4, Math.min(res.bestY(), w.getTopY() - 12));
        if (!exploreAnnounced) {
            exploreAnnounced = true;
            bot.say("Рядом «" + res.ru() + "» не видно. Лучше всего оно встречается на глубине Y≈" + bestY
                    + " (" + res.minY() + ".." + res.maxY() + "). Иду туда" + (res.id().equals("emerald") ? " (изумруды бывают только в горах — шансов мало)." : "."));
        }
        if (Math.abs(bot.getBlockY() - bestY) > 3) { dirStart = bot.getRandom().nextInt(4); to(S.DESCEND); }
        else { corridorDir = null; corridorLen = 0; to(S.TUNNEL); }
    }

    // ------------------------------------------------------------------ подход к руде

    private List<BlockPos> standCells(BlockPos o) {
        List<BlockPos> cells = new ArrayList<>();
        for (Direction d : Direction.Type.HORIZONTAL) {
            BlockPos n = o.offset(d);
            cells.add(n);
            cells.add(n.down());
        }
        cells.add(o.down(2));
        return cells;
    }

    private void goToOre(World w) {
        if (ore == null || !res.matches(w.getBlockState(ore))) { ore = null; to(S.SCAN); cooldown = 0; return; }
        if (Reach.canTouch(bot, ore)) { digger.cancel(); bot.mover().stop(); to(S.MINE); return; }
        if (!digger.hasPath()) {
            if (!digger.plan(standCells(ore), 14000)) {
                bad.add(ore);
                ore = null;
                to(S.SCAN);
                cooldown = 2;
                return;
            }
        }
        Digger.State ds = digger.tick();
        maybeTorch();
        if (ds == Digger.State.DONE) { digger.cancel(); to(S.MINE); }
        else if (ds == Digger.State.FAILED) { bad.add(ore); ore = null; digger.cancel(); to(S.SCAN); cooldown = 2; }
        else if (stateTicks > 20 * 90) { bad.add(ore); ore = null; digger.cancel(); to(S.SCAN); }
    }

    // ------------------------------------------------------------------ добыча

    private void mine(World w) {
        if (ore == null || !res.matches(w.getBlockState(ore))) { afterMined(); return; }
        if (!Reach.inReach(bot, ore)) { digger.cancel(); to(S.GO); return; }
        BlockPos blocker = Reach.blocker(bot, ore);
        BlockPos tgt = ore;
        if (blocker != null && !blocker.equals(ore)) {
            BlockState bs = w.getBlockState(blocker);
            if (BlockUtil.canBreak(w, blocker, bs) && !BlockUtil.hasFluid(bs) && Reach.inReach(bot, blocker)) tgt = blocker;
            else { digger.cancel(); to(S.GO); return; }
        }
        LoadedView v = new LoadedView(w);
        if (BlockUtil.waterNear(v, tgt.getX(), tgt.getY(), tgt.getZ()) || BlockUtil.lavaNear(v, tgt.getX(), tgt.getY(), tgt.getZ())) {
            bad.add(ore);
            ore = null;
            to(S.SCAN);
            return;
        }
        BotActions.BreakResult r = bot.actions().breakBlock(tgt);
        if (r == BotActions.BreakResult.IMPOSSIBLE) { bad.add(ore); ore = null; to(S.SCAN); }
        else if (r == BotActions.BreakResult.DONE && tgt.equals(ore)) afterMined();
    }

    private void afterMined() {
        if (ore != null) {
            mined++;
            World w = bot.getWorld();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        BlockPos n = ore.add(dx, dy, dz);
                        if ((dx != 0 || dy != 0 || dz != 0) && vein.size() < 60 && res.matches(w.getBlockState(n))
                                && !bad.contains(n) && !vein.contains(n)) vein.add(n);
                    }
                }
            }
        }
        ore = null;
        to(S.COLLECT);
    }

    private void collect() {
        List<ItemEntity> drops = bot.getWorld().getEntitiesByClass(ItemEntity.class, bot.getBoundingBox().expand(7),
                e -> e.isAlive() && !ignoredDrops.contains(e.getId()));
        drops.sort(Comparator.comparingDouble(e -> e.squaredDistanceTo(bot)));
        if (stateTicks < 10) return;                      // даём предметам вылететь
        if (!drops.isEmpty() && stateTicks < 20 * 6 && Inv.freeSlots(bot) > 0) {
            ItemEntity d = drops.get(0);
            if (bot.squaredDistanceTo(d) > 1.0) bot.mover().goTo(d.getPos(), 0.6);
            if (bot.mover().hasFailed()) ignoredDrops.add(d.getId());
            return;
        }
        bot.mover().stop();
        cooldown = 0;
        to(S.SCAN);
    }

    // ------------------------------------------------------------------ спуск и коридор

    private void descend(World w) {
        if (!digger.hasPath()) {
            int bestY = Math.max(w.getBottomY() + 4, Math.min(res.bestY(), w.getTopY() - 12));
            int curY = bot.getBlockY();
            if (Math.abs(curY - bestY) <= 3) { corridorDir = null; corridorLen = 0; to(S.TUNNEL); return; }
            int run = Math.min(12, Math.abs(bestY - curY));
            int dy = bestY > curY ? run : -run;
            boolean planned = false;
            for (int i = 0; i < 4 && !planned; i++) {
                Direction d = Direction.fromHorizontal((dirStart + i) % 4);
                BlockPos goal = new BlockPos(bot.getBlockX() + d.getOffsetX() * run, curY + dy, bot.getBlockZ() + d.getOffsetZ() * run);
                planned = digger.plan(List.of(goal), 12000);
            }
            if (!planned) {
                if (++turns > 6) { failMsg = "Не могу спуститься на нужную глубину (мешают лава/вода/непробиваемые блоки)."; return; }
                dirStart++;
                return;
            }
        }
        Digger.State ds = digger.tick();
        maybeTorch();
        if (ds == Digger.State.DONE) { digger.cancel(); cooldown = 0; to(S.SCAN); explorePending(); }
        else if (ds == Digger.State.FAILED) {
            digger.cancel();
            if (++turns > 6) { failMsg = "Спуск прерван: " + digger.failReason + "."; return; }
            dirStart++;
        } else if (stateTicks % 60 == 0) {
            BlockPos f = findOre();
            if (f != null) { ore = f; digger.cancel(); to(S.GO); }
        }
    }

    /** После завершённого сегмента спуска — снова «не нашли», значит продолжаем explore() при следующем SCAN. */
    private void explorePending() { exploreAnnounced = true; }

    private void tunnel(World w) {
        if (!digger.hasPath()) {
            if (corridorDir == null) corridorDir = Direction.fromHorizontal(bot.getRandom().nextInt(4));
            if (corridorLen >= BotConfig.get().maxTunnelSearchBlocks) { turnCorridor(); return; }
            BlockPos goal = bot.getBlockPos().offset(corridorDir, 4);
            if (!digger.plan(List.of(goal), 4000)) { turnCorridor(); return; }
        }
        Digger.State ds = digger.tick();
        maybeTorch();
        if (ds == Digger.State.DONE) {
            corridorLen += 4;
            totalCorridor += 4;
            digger.cancel();
            BlockPos f = findOre();
            if (f != null) { ore = f; to(S.GO); }
        } else if (ds == Digger.State.FAILED) {
            digger.cancel();
            turnCorridor();
        }
    }

    private void turnCorridor() {
        turns++;
        if (turns > 8) {
            failMsg = "Не нашёл «" + res.ru() + "»: прокопал около " + totalCorridor + " блоков на глубине Y=" + bot.getBlockY() + ".";
            return;
        }
        corridorDir = corridorDir == null ? Direction.NORTH : corridorDir.rotateYClockwise();
        corridorLen = 0;
        digger.cancel();
    }

    // ------------------------------------------------------------------ поверхностные ресурсы: бродим

    private void wander(World w) {
        if (stateTicks == 1) {
            if (++wanders > 5) { failMsg = "Не нашёл «" + res.ru() + "» поблизости."; return; }
            double ang = Math.toRadians(wanders * 72 + bot.getRandom().nextInt(30));
            int x = (int) (bot.getX() + Math.cos(ang) * 28), z = (int) (bot.getZ() + Math.sin(ang) * 28);
            int y = w.isChunkLoaded(x >> 4, z >> 4) ? w.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z) : bot.getBlockY();
            bot.mover().goTo(Vec3d.ofBottomCenter(new BlockPos(x, y, z)), 3.0);
        }
        if (bot.mover().hasArrived() || bot.mover().hasFailed() || stateTicks > 20 * 30) {
            bot.mover().stop();
            cooldown = 0;
            to(S.SCAN);
            BlockPos f = findOre();
            if (f != null) { ore = f; to(S.GO); }
        }
    }

    // ------------------------------------------------------------------ факелы

    private void maybeTorch() {
        BotConfig cfg = BotConfig.get();
        if (!cfg.placeTorches || --torchCooldown > 0) return;
        torchCooldown = 10;
        World w = bot.getWorld();
        BlockPos feet = bot.getBlockPos();
        if (w.getLightLevel(feet) > 6) return;
        if (lastTorch != null && lastTorch.getSquaredDistance(feet) < 36) return;
        if (Inv.count(bot, Items.TORCH) == 0 && !Crafter.ensure(bot, Items.TORCH, 4)) {
            if (!noTorchWarned) {
                noTorchWarned = true;
                bot.say("Темно, а факелов нет (нужны уголь и палки/дерево) — работаю без освещения.");
            }
            return;
        }
        BlockPos prev = digger.previousCell();
        BlockPos at = prev != null ? prev : feet;
        if (bot.actions().placeBlock(at, Blocks.TORCH.getDefaultState(), Items.TORCH)) lastTorch = at.toImmutable();
    }

    @Override
    protected void onStop() {
        digger.cancel();
        bot.mover().stop();
        bot.actions().cancelBreak();
    }
}
