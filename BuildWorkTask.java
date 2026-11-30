package com.example.companionbot.build;

import com.example.companionbot.ai.Mover;
import com.example.companionbot.entity.BotActions;
import com.example.companionbot.entity.CompanionEntity;
import com.example.companionbot.memory.BotMemory;
import com.example.companionbot.task.Priority;
import com.example.companionbot.task.Task;
import com.example.companionbot.util.BlockUtil;
import com.example.companionbot.util.Inv;
import com.example.companionbot.util.Reach;
import com.example.companionbot.util.Txt;
import net.minecraft.block.BedBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ChestBlock;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.enums.BedPart;
import net.minecraft.block.enums.DoorHinge;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.BlockSoundGroup;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;

/**
 * Универсальный исполнитель стройки: проходит по списку работ (сломать / поставить), сам подходит на нужное
 * расстояние (≤ 4.4 блока, как игрок), проверяет результат каждой клетки и ведёт счёт.
 * Режимы: PREPARE (расчистка и подсыпка площадки) и PLACE (слои чертежа по ролям).
 */
public class BuildWorkTask extends Task {
    public enum Mode { PREPARE, PLACE }

    private enum Kind { BREAK, FILL, PLACE }

    private static final class Work {
        final Kind kind;
        final BlockPos pos;
        final Blueprint.Role role;
        final Direction facing;
        int tries;

        Work(Kind kind, BlockPos pos, Blueprint.Role role, Direction facing) {
            this.kind = kind;
            this.pos = pos;
            this.role = role;
            this.facing = facing;
        }
    }

    private enum PR { OK, RETRY, SKIP, NOMAT, BREAKING }

    private final BuildSession s;
    private final String label;
    private final Mode mode;
    private final Blueprint.Role[] roles;
    private final boolean finalStep;

    private List<Work> items;
    private int idx, ticks, cooldown, moveStart, warnOwner;
    private int doneHere, skippedHere;
    private BlockPos stand, standFor;

    public BuildWorkTask(CompanionEntity bot, BuildSession s, String label, Mode mode, boolean finalStep, Blueprint.Role... roles) {
        super(bot, Priority.COMMAND);
        this.s = s;
        this.label = label;
        this.mode = mode;
        this.roles = roles;
        this.finalStep = finalStep;
        this.quiet = !finalStep;
    }

    @Override public String describe() { return label; }

    @Override public String startMessage() { return null; }

    @Override
    protected void onStart() {
        items = new ArrayList<>();
        if (mode == Mode.PREPARE) {
            for (BlockPos p : s.clear) items.add(new Work(Kind.BREAK, p, null, null));
            for (BlockPos p : s.fill) items.add(new Work(Kind.FILL, p, Blueprint.Role.FLOOR, null));
        } else {
            for (BuildSession.Placed pl : s.byRole(roles)) items.add(new Work(Kind.PLACE, pl.pos(), pl.role(), pl.facing()));
        }
        bot.mover().stop();
        if (!items.isEmpty() && mode == Mode.PREPARE) bot.say("Готовлю площадку: " + items.size() + " операций.");
        else if (!items.isEmpty()) bot.say(label + ": " + items.size() + " блоков…");
    }

    // ================================================================== цикл

    @Override
    protected Status run() {
        ticks++;
        if (cooldown > 0) { cooldown--; return Status.RUNNING; }
        if (idx >= items.size()) return finish();
        Work wk = items.get(idx);
        World w = bot.getWorld();
        BlockPos p = wk.pos;
        BlockState cur = w.getBlockState(p);

        if (wk.kind == Kind.BREAK) {
            if (cur.isAir() || (BlockUtil.hasFluid(cur) && cur.getCollisionShape(w, p).isEmpty())) { next(); return Status.RUNNING; }
            if (!BlockUtil.canBreak(w, p, cur)) { skip(); return Status.RUNNING; }
        } else if (satisfied(wk, cur)) {
            next();
            return Status.RUNNING;
        }

        if (ticks > 20 * 60 * 25) { result = "Стройка идёт слишком долго, останавливаюсь."; return Status.PARTIAL; }

        Boolean access = ensureAccess(p, wk.kind != Kind.BREAK);
        if (access == null) { skip(); return Status.RUNNING; }
        if (!access) return Status.RUNNING;
        bot.getLookControl().lookAt(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5);

        if (wk.kind == Kind.BREAK) {
            BotActions.BreakResult r = bot.actions().breakBlock(p);
            if (r == BotActions.BreakResult.DONE) next();
            else if (r == BotActions.BreakResult.IMPOSSIBLE) skip();
            return Status.RUNNING;
        }

        warnPlayersInside(p);
        PR pr = place(wk, cur);
        switch (pr) {
            case OK -> { s.placedCount++; doneHere++; next(); cooldown = 2; }
            case BREAKING -> { }
            case RETRY -> { if (++wk.tries > 8) skip(); else cooldown = 6; }
            case SKIP -> skip();
            case NOMAT -> {
                result = label + ": материалы закончились (поставлено " + s.placedCount + " блоков). Принеси ещё и повтори команду «построй…».";
                return Status.PARTIAL;
            }
        }
        return Status.RUNNING;
    }

    private void next() { idx++; stand = null; standFor = null; }

    private void skip() { s.skippedCount++; skippedHere++; next(); }

    private Status finish() {
        if (!finalStep) {
            result = label + " готово.";
            return Status.SUCCESS;
        }
        World w = bot.getWorld();
        bot.memory().remember(BotMemory.Kind.BUILD, s.bp.id, s.center, w);
        StringBuilder sb = new StringBuilder("🏠 Построил «" + s.bp.ru + "» (" + s.mat.ru + ") " + Txt.where(bot.getBlockPos(), s.center)
                + ". Поставлено блоков: " + s.placedCount + ".");
        List<String> notes = new ArrayList<>();
        if (s.noDoor) notes.add("двери нет (не из чего сделать) — вход открыт");
        if (s.noBed && s.bp.count(Blueprint.Role.BED) > 0) notes.add("кровати нет (нужна шерсть)");
        if (s.noWindows) notes.add("окна остались проёмами (нет стекла)");
        if (s.noTorches) notes.add("без факелов");
        if (s.noChest) notes.add("сундука нет");
        if (s.skippedCount > 0) notes.add("пропущено клеток: " + s.skippedCount);
        if (!notes.isEmpty()) sb.append(" Примечания: ").append(String.join("; ", notes)).append(".");
        result = sb.toString();
        return Status.SUCCESS;
    }

    // ================================================================== доступ к клетке

    /** true — можно работать; false — иду; null — недоступно. */
    private Boolean ensureAccess(BlockPos target, boolean needFreeBody) {
        Vec3d eye = bot.getEyePos();
        boolean inReach = Reach.inReach(eye, target);
        boolean colliding = needFreeBody && bot.getBoundingBox().intersects(new Box(target));
        if (inReach && !colliding) {
            if (bot.mover().isMoving()) bot.mover().stop();
            return true;
        }
        if (stand == null || !target.equals(standFor) || bot.mover().hasFailed()) {
            stand = findStand(target);
            standFor = target;
            moveStart = ticks;
            if (stand == null) return null;
        }
        bot.mover().goTo(stand, 0.4);
        if (ticks - moveStart > 20 * 20) return null;
        return false;
    }

    private BlockPos findStand(BlockPos target) {
        World w = bot.getWorld();
        BlockPos best = null;
        double bd = Double.MAX_VALUE;
        Vec3d tc = Vec3d.ofCenter(target);
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                for (int dy = -5; dy <= 1; dy++) {
                    BlockPos p = target.add(dx, dy, dz);
                    if (p.equals(target) || p.up().equals(target)) continue;
                    if (!Mover.safeStand(w, p)) continue;
                    Vec3d eyeAt = new Vec3d(p.getX() + 0.5, p.getY() + 1.62, p.getZ() + 0.5);
                    if (eyeAt.squaredDistanceTo(tc) > 4.0 * 4.0) continue;
                    double d = bot.squaredDistanceTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
                    if (d < bd) { bd = d; best = p; }
                }
            }
        }
        return best;
    }

    private void warnPlayersInside(BlockPos p) {
        if (warnOwner > 0) { warnOwner--; return; }
        ServerPlayerEntity owner = bot.getOwner();
        if (owner != null && owner.getWorld() == bot.getWorld() && owner.getBoundingBox().intersects(new Box(p))) {
            bot.say("Отойди, пожалуйста, с площадки — ты стоишь на месте стройки.");
            warnOwner = 200;
        }
    }

    // ================================================================== проверки и установка

    private boolean satisfied(Work wk, BlockState cur) {
        return switch (wk.role) {
            case FLOOR, WALL, ROOF -> s.mat == BuildSession.Mat.WOOD ? cur.isIn(BlockTags.PLANKS)
                    : (cur.isOf(Blocks.COBBLESTONE) || cur.isOf(Blocks.COBBLED_DEEPSLATE) || cur.isOf(Blocks.BLACKSTONE));
            case DOOR -> cur.getBlock() instanceof DoorBlock;
            case WINDOW -> cur.isOf(Blocks.GLASS_PANE);
            case TORCH -> cur.isOf(Blocks.TORCH);
            case BED -> cur.getBlock() instanceof BedBlock;
            case CHEST -> cur.isOf(Blocks.CHEST);
        };
    }

    private boolean free(World w, BlockPos p) {
        BlockState st = w.getBlockState(p);
        return st.isAir() || st.isReplaceable() || BlockUtil.hasFluid(st);
    }

    private PR place(Work wk, BlockState cur) {
        World w = bot.getWorld();
        BlockPos p = wk.pos;
        // мешающий блок — сначала убрать
        if (!free(w, p)) {
            if (!BlockUtil.canBreak(w, p, cur)) return PR.SKIP;
            BotActions.BreakResult r = bot.actions().breakBlock(p);
            return r == BotActions.BreakResult.IMPOSSIBLE ? PR.SKIP : PR.BREAKING;
        }
        switch (wk.role) {
            case FLOOR, WALL, ROOF -> {
                Materials.StructMat m = Materials.struct(bot, s.mat);
                if (m == null) return PR.NOMAT;
                return bot.actions().placeBlock(p, m.state(), m.item()) ? PR.OK : PR.RETRY;
            }
            case DOOR -> { return placeDoor(wk, w); }
            case WINDOW -> {
                if (!Materials.hasGlass(bot)) { s.noWindows = true; return PR.SKIP; }
                return bot.actions().placeBlock(p, Blocks.GLASS_PANE.getDefaultState(), Items.GLASS_PANE) ? PR.OK : PR.RETRY;
            }
            case TORCH -> {
                if (!Materials.torch(bot)) { s.noTorches = true; return PR.SKIP; }
                return bot.actions().placeBlock(p, Blocks.TORCH.getDefaultState(), Items.TORCH) ? PR.OK : PR.RETRY;
            }
            case CHEST -> {
                if (!Materials.chest(bot)) { s.noChest = true; return PR.SKIP; }
                BlockState st = Blocks.CHEST.getDefaultState().with(ChestBlock.FACING, wk.facing);
                return bot.actions().placeBlock(p, st, Items.CHEST) ? PR.OK : PR.RETRY;
            }
            case BED -> { return placeBed(wk, w); }
        }
        return PR.SKIP;
    }

    private PR placeDoor(Work wk, World w) {
        BlockPos p = wk.pos;
        if (!free(w, p.up())) return PR.RETRY;
        Item door = Materials.door(bot);
        if (door == null) { s.noDoor = true; return PR.SKIP; }
        Block db = Materials.blockOf(door);
        if (!(db instanceof DoorBlock)) { s.noDoor = true; return PR.SKIP; }
        if (!Reach.inReach(bot.getEyePos(), p.up())) return PR.RETRY;
        BlockState lower = db.getDefaultState().with(DoorBlock.FACING, wk.facing).with(DoorBlock.HINGE, DoorHinge.LEFT)
                .with(DoorBlock.OPEN, false).with(DoorBlock.POWERED, false).with(DoorBlock.HALF, DoubleBlockHalf.LOWER);
        BlockState upper = lower.with(DoorBlock.HALF, DoubleBlockHalf.UPPER);
        Inv.remove(bot, door, 1);
        w.setBlockState(p, lower, Block.NOTIFY_ALL);
        w.setBlockState(p.up(), upper, Block.NOTIFY_ALL);
        BlockSoundGroup g = lower.getSoundGroup();
        w.playSound(null, p, g.getPlaceSound(), SoundCategory.BLOCKS, 1f, g.getPitch() * 0.8f);
        bot.swingHand(net.minecraft.util.Hand.MAIN_HAND);
        return PR.OK;
    }

    private PR placeBed(Work wk, World w) {
        BlockPos foot = wk.pos;
        BlockPos head = foot.offset(wk.facing);
        ItemStack bed = Materials.bed(bot);
        if (bed.isEmpty()) { s.noBed = true; return PR.SKIP; }
        if (!free(w, head)) return PR.SKIP;
        Block bb = Materials.blockOf(bed.getItem());
        if (!(bb instanceof BedBlock)) return PR.SKIP;
        Item item = bed.getItem();
        Inv.remove(bot, item, 1);
        BlockState base = bb.getDefaultState().with(BedBlock.FACING, wk.facing);
        w.setBlockState(foot, base.with(BedBlock.PART, BedPart.FOOT), Block.NOTIFY_ALL);
        w.setBlockState(head, base.with(BedBlock.PART, BedPart.HEAD), Block.NOTIFY_ALL);
        w.updateNeighbors(foot, bb);
        w.updateNeighbors(head, bb);
        bot.swingHand(net.minecraft.util.Hand.MAIN_HAND);
        return PR.OK;
    }

    @Override
    protected void onStop() {
        bot.mover().stop();
        bot.actions().cancelBreak();
    }
}
