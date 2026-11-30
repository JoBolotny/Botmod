package com.example.companionbot.task;

import com.example.companionbot.config.BotConfig;
import com.example.companionbot.entity.BotActions;
import com.example.companionbot.entity.CompanionEntity;
import com.example.companionbot.memory.BotMemory;
import com.example.companionbot.util.BlockUtil;
import com.example.companionbot.util.Catalog;
import com.example.companionbot.util.Inv;
import com.example.companionbot.util.Reach;
import com.example.companionbot.util.Scan;
import com.example.companionbot.util.Spots;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.LeavesBlock;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.util.Identifier;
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
 * Рубка деревьев: найти ближайшее настоящее дерево нужной породы (не постройку игрока),
 * подойти, срубить доступные брёвна снизу вверх (убирая мешающую листву), подобрать дроп,
 * по возможности посадить саженец. Считает реально попавшие в инвентарь брёвна.
 */
public class ChopTask extends Task {
    private static final class Tree {
        final BlockPos base;
        final Block species;
        final List<BlockPos> logs = new ArrayList<>();
        final Set<BlockPos> unreachable = new HashSet<>();
        boolean touched;

        Tree(BlockPos base, Block species) { this.base = base; this.species = species; }
    }

    private enum S { FIND, GO, CUT, COLLECT, WANDER }

    private final String woodId;
    private final int amount;
    private final boolean byTrees;

    private int targetLogs;
    private int startLogs;
    private int treesDone;
    private Tree tree;
    private final Set<BlockPos> badBases = new HashSet<>();
    private final Set<Integer> ignoredDrops = new HashSet<>();
    private S state = S.FIND;
    private int ticks, stateTicks, wanders, cooldown;
    private BlockPos stand;

    public ChopTask(CompanionEntity bot, String woodId, int amount, boolean byTrees) {
        super(bot, Priority.COMMAND);
        this.woodId = (woodId == null || woodId.isEmpty()) ? "any" : woodId;
        this.amount = amount;
        this.byTrees = byTrees;
    }

    private String woodName() {
        Catalog.Wood w = Catalog.wood(woodId);
        return w == null ? "любое дерево" : w.ru();
    }

    @Override
    public String describe() {
        int t = amount > 0 ? amount : BotConfig.get().defaultChopAmount;
        return "рублю " + woodName() + (byTrees ? " (деревьев: " + amount + ")" : " (брёвен: " + t + ")");
    }

    @Override
    protected void onStart() {
        targetLogs = amount > 0 ? amount : BotConfig.get().defaultChopAmount;
        startLogs = countLogs();
        bot.mover().stop();
    }

    // ------------------------------------------------------------------ предикаты

    private boolean isWantedBlock(Block b) {
        if (woodId.equals("any")) {
            for (Catalog.Wood w : Catalog.WOODS) if (b == w.log()) return true;
            return false;
        }
        Catalog.Wood w = Catalog.wood(woodId);
        return w != null && b == w.log();
    }

    private boolean isWantedLog(BlockState s) { return isWantedBlock(s.getBlock()); }

    private boolean isWantedLogItem(ItemStack s) {
        return s.getItem() instanceof BlockItem bi && isWantedBlock(bi.getBlock());
    }

    private int countLogs() { return Inv.count(bot, this::isWantedLogItem); }

    private boolean done() {
        return byTrees ? treesDone >= amount : countLogs() - startLogs >= targetLogs;
    }

    // ------------------------------------------------------------------ основной цикл

    @Override
    protected Status run() {
        BotConfig cfg = BotConfig.get();
        ticks++;
        int got = countLogs() - startLogs;
        if (done()) {
            result = byTrees ? "Срубил деревьев: " + treesDone + ", брёвен получено: " + got + "."
                    : "Нарубил брёвен: " + got + " (" + woodName() + ").";
            return Status.SUCCESS;
        }
        if (Inv.freeSlots(bot) < cfg.minFreeSlots && !hasRoomForLogs()) {
            result = "Инвентарь заполнен: нарубил " + got + (byTrees ? "" : " из " + targetLogs) + ".";
            return got > 0 ? Status.PARTIAL : Status.FAILED;
        }
        if (ticks > 20 * 60 * 12) {
            result = "Слишком долго рублю, останавливаюсь: " + got + " брёвен.";
            return got > 0 ? Status.PARTIAL : Status.FAILED;
        }
        stateTicks++;
        World w = bot.getWorld();
        switch (state) {
            case FIND -> {
                if (--cooldown > 0) return Status.RUNNING;
                tree = findTree();
                if (tree == null) { state = S.WANDER; stateTicks = 0; return Status.RUNNING; }
                bot.memory().remember(BotMemory.Kind.TREE, woodId, tree.base, w);
                state = S.GO;
                stateTicks = 0;
                stand = null;
            }
            case GO -> {
                BlockPos next = pickLog(false);
                if (next == null) { treeFinished(); return Status.RUNNING; }
                if (Reach.inReach(bot, next)) {
                    bot.mover().stop();
                    state = S.CUT;
                    stateTicks = 0;
                    return Status.RUNNING;
                }
                if (stand == null) {
                    stand = Spots.standNear(w, tree.base, 1, 2, bot.getPos());
                    if (stand == null) { abandonTree(); return Status.RUNNING; }
                }
                bot.mover().goTo(stand, 0.7);
                if (bot.mover().hasFailed() || stateTicks > 20 * 40) abandonTree();
            }
            case CUT -> cut();
            case COLLECT -> collect();
            case WANDER -> {
                if (stateTicks == 1) {
                    if (++wanders > 5) return noTrees(got);
                    if (wanders == 1) bot.say("Подходящих деревьев рядом нет, иду искать дальше.");
                    double ang = Math.toRadians(wanders * 72 + bot.getRandom().nextInt(30));
                    int x = (int) (bot.getX() + Math.cos(ang) * 28), z = (int) (bot.getZ() + Math.sin(ang) * 28);
                    int y = w.isChunkLoaded(x >> 4, z >> 4) ? w.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z) : bot.getBlockY();
                    bot.mover().goTo(Vec3d.ofBottomCenter(new BlockPos(x, y, z)), 3.0);
                }
                if (bot.mover().hasArrived() || bot.mover().hasFailed() || stateTicks > 20 * 30) {
                    bot.mover().stop();
                    state = S.FIND;
                    cooldown = 10;
                    stateTicks = 0;
                }
            }
        }
        return Status.RUNNING;
    }

    private boolean hasRoomForLogs() {
        // есть ли частично заполненный стак брёвен нужного типа
        for (int i = 0; i < bot.getInventory().size(); i++) {
            ItemStack s = bot.getInventory().getStack(i);
            if (isWantedLogItem(s) && s.getCount() < s.getMaxCount()) return true;
        }
        return false;
    }

    private Status noTrees(int got) {
        BotConfig cfg = BotConfig.get();
        if (got > 0) {
            result = "Дальше деревьев не нашёл: нарубил " + got + (byTrees ? "" : " из " + targetLogs) + ".";
            return Status.PARTIAL;
        }
        result = "Не нашёл подходящих деревьев (" + woodName() + ") в радиусе " + cfg.scanRadius + " блоков и поблизости.";
        return Status.FAILED;
    }

    private void abandonTree() {
        if (tree != null) badBases.add(tree.base);
        tree = null;
        bot.mover().stop();
        state = S.FIND;
        cooldown = 10;
        stateTicks = 0;
    }

    // ------------------------------------------------------------------ рубка

    private void cut() {
        World w = bot.getWorld();
        if (tree == null) { state = S.FIND; return; }
        BlockPos next = pickLog(true);
        if (next == null) {
            // доступных брёвен нет: если остались недосягаемые — закончили с этим деревом
            if (pickLog(false) != null && stateTicks < 3) { state = S.GO; stateTicks = 0; stand = null; return; }
            treeFinished();
            return;
        }
        BlockPos blocker = Reach.blocker(bot, next);
        BlockPos target = next;
        if (blocker != null && !blocker.equals(next)) {
            BlockState bs = w.getBlockState(blocker);
            if (BlockUtil.canBreak(w, blocker, bs) && Reach.inReach(bot, blocker)) {
                target = blocker;
            } else {
                tree.unreachable.add(next);
                return;
            }
        }
        BotActions.BreakResult r = bot.actions().breakBlock(target);
        if (r == BotActions.BreakResult.IMPOSSIBLE) tree.unreachable.add(next);
        else if (r == BotActions.BreakResult.DONE && target.equals(next)) tree.touched = true;
    }

    /** Нижнее оставшееся бревно; если requireReach — только в зоне досягаемости. */
    private BlockPos pickLog(boolean requireReach) {
        if (tree == null) return null;
        World w = bot.getWorld();
        tree.logs.removeIf(p -> !isWantedLog(w.getBlockState(p)));
        BlockPos best = null;
        for (BlockPos p : tree.logs) {
            if (tree.unreachable.contains(p)) continue;
            if (requireReach && !Reach.inReach(bot, p)) continue;
            if (best == null || p.getY() < best.getY()
                    || (p.getY() == best.getY() && bot.squaredDistanceTo(Vec3d.ofCenter(p)) < bot.squaredDistanceTo(Vec3d.ofCenter(best)))) {
                best = p;
            }
        }
        return best;
    }

    private void treeFinished() {
        if (tree != null) {
            treesDone++;
            replant(tree);
        }
        tree = null;
        stateTicks = 0;
        state = S.COLLECT;
    }

    private void replant(Tree t) {
        if (!BotConfig.get().replantSaplings) return;
        Catalog.Wood wood = null;
        for (Catalog.Wood cw : Catalog.WOODS) if (cw.log() == t.species) wood = cw;
        if (wood == null || wood.id().equals("dark_oak")) return;
        Block sapling = Registries.BLOCK.get(new Identifier("minecraft", wood.saplingId()));
        if (Inv.count(bot, sapling.asItem()) <= 0) return;
        World w = bot.getWorld();
        if (!w.getBlockState(t.base).isAir()) return;
        if (!w.getBlockState(t.base.down()).isIn(BlockTags.DIRT)) return;
        if (!Reach.inReach(bot, t.base)) return;
        bot.actions().placeBlock(t.base, sapling.getDefaultState());
    }

    // ------------------------------------------------------------------ подбор дропа

    private boolean wantedDrop(ItemStack s) {
        return isWantedLogItem(s) || s.isIn(ItemTags.SAPLINGS) || s.isOf(Items.STICK) || s.isOf(Items.APPLE);
    }

    private void collect() {
        List<ItemEntity> drops = bot.getWorld().getEntitiesByClass(ItemEntity.class, bot.getBoundingBox().expand(14),
                e -> e.isAlive() && !ignoredDrops.contains(e.getId()) && wantedDrop(e.getStack()));
        drops.sort(Comparator.comparingDouble(e -> e.squaredDistanceTo(bot)));
        if (!drops.isEmpty() && stateTicks < 20 * 12 && Inv.freeSlots(bot) > 0) {
            ItemEntity d = drops.get(0);
            bot.mover().goTo(d.getPos(), 0.6);
            if (bot.mover().hasFailed()) ignoredDrops.add(d.getId());
            return;
        }
        bot.mover().stop();
        state = S.FIND;
        cooldown = 5;
        stateTicks = 0;
    }

    // ------------------------------------------------------------------ поиск дерева

    private Tree findTree() {
        World w = bot.getWorld();
        BotConfig cfg = BotConfig.get();
        BlockPos c = bot.getBlockPos();
        List<BlockPos> logs = Scan.findAll(w, c, cfg.scanRadius, c.getY() - 10, c.getY() + 24, this::isWantedLog, 1500);
        List<BlockPos> bases = new ArrayList<>();
        for (BlockPos p : logs) {
            BlockState below = w.getBlockState(p.down());
            if (isWantedLog(below)) continue;
            if (!below.isIn(BlockTags.DIRT)) continue;     // настоящее дерево растёт на земле
            if (badBases.contains(p)) continue;
            bases.add(p);
        }
        int checked = 0;
        for (BlockPos base : bases) {
            if (++checked > 8) break;
            Tree t = buildTree(w, base);
            if (t != null) return t;
            badBases.add(base);
        }
        // память: деревья, замеченные раньше
        BotMemory.Entry e = bot.memory().nearest(BotMemory.Kind.TREE, woodId.equals("any") ? null : woodId, c, w);
        if (e != null && e.pos.getSquaredDistance(c) <= 80 * 80 && !badBases.contains(e.pos)) {
            if (w.isChunkLoaded(e.pos) && isWantedLog(w.getBlockState(e.pos))) {
                Tree t = buildTree(w, e.pos);
                if (t != null) return t;
            } else if (w.isChunkLoaded(e.pos)) {
                bot.memory().forgetAt(e.pos, BotMemory.Kind.TREE);
            } else {
                // далеко и не загружено — идём туда
                bot.mover().goTo(e.pos, 4.0);
            }
        }
        return null;
    }

    /** Собирает брёвна дерева заливкой и проверяет, что оно настоящее (есть естественная листва). */
    private Tree buildTree(World w, BlockPos base) {
        BlockState bs = w.getBlockState(base);
        Tree t = new Tree(base, bs.getBlock());
        ArrayDeque<BlockPos> q = new ArrayDeque<>();
        Set<BlockPos> seen = new HashSet<>();
        q.add(base);
        seen.add(base);
        while (!q.isEmpty() && t.logs.size() < 150) {
            BlockPos p = q.poll();
            t.logs.add(p);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        BlockPos n = p.add(dx, dy, dz);
                        if (seen.contains(n)) continue;
                        if (Math.abs(n.getX() - base.getX()) > 7 || Math.abs(n.getZ() - base.getZ()) > 7
                                || n.getY() < base.getY() || n.getY() > base.getY() + 32) continue;
                        if (w.getBlockState(n).getBlock() != t.species) continue;
                        seen.add(n);
                        q.add(n);
                    }
                }
            }
        }
        // естественность: рядом с верхними брёвнами есть листва, не поставленная игроком (persistent=false)
        List<BlockPos> top = new ArrayList<>(t.logs);
        top.sort(Comparator.comparingInt((BlockPos p) -> -p.getY()));
        boolean natural = false;
        for (int i = 0; i < Math.min(10, top.size()) && !natural; i++) {
            BlockPos p = top.get(i);
            for (int dx = -2; dx <= 2 && !natural; dx++) {
                for (int dy = -2; dy <= 2 && !natural; dy++) {
                    for (int dz = -2; dz <= 2 && !natural; dz++) {
                        BlockState s = w.getBlockState(p.add(dx, dy, dz));
                        if (s.getBlock() instanceof LeavesBlock && s.contains(LeavesBlock.PERSISTENT) && !s.get(LeavesBlock.PERSISTENT)) natural = true;
                    }
                }
            }
        }
        return natural ? t : null;
    }

    @Override
    protected void onStop() {
        bot.mover().stop();
        bot.actions().cancelBreak();
    }
}
