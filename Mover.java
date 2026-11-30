package com.example.companionbot.ai;

import com.example.companionbot.config.BotConfig;
import com.example.companionbot.entity.BotActions;
import com.example.companionbot.entity.CompanionEntity;
import com.example.companionbot.util.BlockUtil;
import net.minecraft.block.BlockState;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.FenceGateBlock;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ai.pathing.EntityNavigation;
import net.minecraft.entity.ai.pathing.Path;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;

/**
 * Модуль передвижения: обёртка над ванильным pathfinding.
 * Добавляет: открывание дверей, определение «застрял», перепрокладку маршрута,
 * пробивание естественных препятствий и телепорт-спасение.
 */
public class Mover {
    private final CompanionEntity bot;

    private Vec3d target;
    private double arrive = 2.0;
    private double speed = 1.0;
    private boolean arrived;
    private boolean failed;
    private boolean allowDigging = true;
    private boolean allowSprint = true;

    private int repathCooldown;
    private int noPathCount;
    private double bestDist = Double.MAX_VALUE;
    private int noProgressTicks;
    private BlockPos digPos;
    private final List<BlockPos> openedDoors = new ArrayList<>();

    public Mover(CompanionEntity bot) { this.bot = bot; }

    // ------------------------------------------------------------------ API

    public void goTo(BlockPos pos, double arriveDist) { goTo(Vec3d.ofBottomCenter(pos), arriveDist); }

    public void goTo(Vec3d pos, double arriveDist) {
        if (target != null && target.squaredDistanceTo(pos) < 1.0 && !arrived && !failed) {
            this.arrive = arriveDist;
            return;
        }
        this.target = pos;
        this.arrive = arriveDist;
        this.arrived = false;
        this.failed = false;
        this.repathCooldown = 0;
        this.noPathCount = 0;
        this.bestDist = Double.MAX_VALUE;
        this.noProgressTicks = 0;
        this.digPos = null;
    }

    public void goTo(Entity e, double arriveDist) { goTo(e.getPos(), arriveDist); }

    public void stop() {
        target = null;
        arrived = false;
        failed = false;
        digPos = null;
        bot.getNavigation().stop();
        bot.setSprinting(false);
        bot.actions().cancelBreak();
    }

    public boolean isMoving() { return target != null; }

    public boolean hasArrived() { return arrived; }

    public boolean hasFailed() { return failed; }

    public Vec3d target() { return target; }

    public void setAllowDigging(boolean v) { this.allowDigging = v; }

    public void setAllowSprint(boolean v) { this.allowSprint = v; }

    public void setSpeed(double s) { this.speed = s; }

    // ------------------------------------------------------------------ тик

    public void tick() {
        closeDoorsBehind();
        if (target == null) return;
        if (bot.isEating()) { bot.getNavigation().stop(); return; }

        double dx = target.x - bot.getX();
        double dz = target.z - bot.getZ();
        double dy = target.y - bot.getY();
        double horiz = Math.sqrt(dx * dx + dz * dz);
        if (horiz <= arrive && Math.abs(dy) <= 3.0) {
            finish(true);
            return;
        }

        EntityNavigation nav = bot.getNavigation();
        bot.setSprinting(allowSprint && horiz > 10.0 && !bot.isTouchingWater());

        double dist3 = bot.getPos().distanceTo(target);
        if (dist3 < bestDist - 0.5) {
            bestDist = dist3;
            noProgressTicks = 0;
        } else {
            noProgressTicks++;
        }

        // пробиваем препятствие, если уже решили копать
        if (digPos != null) {
            if (!continueDigging()) { digPos = null; noProgressTicks = 40; }
            return;
        }

        openDoorsAhead();

        if (nav.isIdle()) {
            if (repathCooldown > 0) {
                repathCooldown--;
            } else {
                boolean ok = nav.startMovingTo(target.x, target.y, target.z, speed * BotConfig.get().moveSpeed);
                if (ok) { noPathCount = 0; repathCooldown = 8; }
                else { noPathCount++; repathCooldown = 20; }
            }
        }

        // эскалация при отсутствии прогресса
        if (noProgressTicks == 40 || noProgressTicks == 41) {
            bot.getJumpControl().setActive();
            nav.stop();
            repathCooldown = 0;
        }
        if ((noProgressTicks >= 80 || noPathCount >= 3) && allowDigging) {
            if (startDigging()) return;
        }
        if (noProgressTicks >= 220 || noPathCount >= 8) {
            finish(false);
        }
    }

    private void finish(boolean success) {
        bot.getNavigation().stop();
        bot.setSprinting(false);
        arrived = success;
        failed = !success;
        target = null;
        digPos = null;
    }

    // ------------------------------------------------------------------ двери

    private void openDoorsAhead() {
        Path p = bot.getNavigation().getCurrentPath();
        World w = bot.getWorld();
        if (p != null && !p.isFinished()) {
            int from = p.getCurrentNodeIndex();
            int to = Math.min(from + 2, p.getLength() - 1);
            for (int i = from; i <= to; i++) {
                BlockPos np = p.getNode(i).getBlockPos();
                tryOpen(w, np);
                tryOpen(w, np.up());
            }
        }
        // дверь прямо перед носом
        Direction f = bot.getHorizontalFacing();
        tryOpen(w, bot.getBlockPos().offset(f));
        tryOpen(w, bot.getBlockPos().offset(f).up());
    }

    private void tryOpen(World w, BlockPos pos) {
        BlockState s = w.getBlockState(pos);
        if (s.isIn(BlockTags.WOODEN_DOORS) && s.getBlock() instanceof DoorBlock door && !s.get(DoorBlock.OPEN)) {
            door.setOpen(bot, w, s, pos, true);
            openedDoors.add(pos.toImmutable());
        } else if (s.isIn(BlockTags.FENCE_GATES) && !s.get(FenceGateBlock.OPEN)) {
            w.setBlockState(pos, s.with(FenceGateBlock.OPEN, true), 10);
            openedDoors.add(pos.toImmutable());
        }
    }

    private void closeDoorsBehind() {
        if (openedDoors.isEmpty() || bot.age % 20 != 0) return;
        World w = bot.getWorld();
        openedDoors.removeIf(pos -> {
            if (bot.squaredDistanceTo(Vec3d.ofCenter(pos)) < 9.0) return false;
            BlockState s = w.getBlockState(pos);
            if (s.getBlock() instanceof DoorBlock door && s.contains(DoorBlock.OPEN) && s.get(DoorBlock.OPEN)) {
                door.setOpen(bot, w, s, pos, false);
            } else if (s.getBlock() instanceof FenceGateBlock && s.contains(FenceGateBlock.OPEN) && s.get(FenceGateBlock.OPEN)) {
                w.setBlockState(pos, s.with(FenceGateBlock.OPEN, false), 10);
            }
            return true;
        });
    }

    // ------------------------------------------------------------------ пробивание препятствий

    private boolean startDigging() {
        World w = bot.getWorld();
        Vec3d dir = target.subtract(bot.getPos());
        Direction d = Direction.getFacing(dir.x, 0, dir.z);
        BlockPos feet = bot.getBlockPos();
        BlockPos[] cells = {feet.offset(d).up(), feet.offset(d)};
        for (BlockPos p : cells) {
            BlockState s = w.getBlockState(p);
            if (BlockUtil.isPassable(w, p, s)) continue;
            if (BlockUtil.hasFluid(s) || !BlockUtil.canBreak(w, p, s)) return false;
            if (lavaBehind(w, p)) return false;
            digPos = p.toImmutable();
            bot.getNavigation().stop();
            return true;
        }
        return false;
    }

    private boolean lavaBehind(World w, BlockPos p) {
        for (Direction d : Direction.values()) {
            if (BlockUtil.isLava(w.getBlockState(p.offset(d)))) return true;
        }
        return false;
    }

    /** true — продолжать копать, false — закончили/невозможно. */
    private boolean continueDigging() {
        World w = bot.getWorld();
        BlockState s = w.getBlockState(digPos);
        if (BlockUtil.isPassable(w, digPos, s)) {
            noProgressTicks = 0;
            bestDist = Double.MAX_VALUE;
            return false;
        }
        BotActions.BreakResult r = bot.actions().breakBlock(digPos);
        if (r == BotActions.BreakResult.DONE) {
            noProgressTicks = 0;
            bestDist = Double.MAX_VALUE;
            return false;
        }
        return r == BotActions.BreakResult.IN_PROGRESS;
    }

    // ------------------------------------------------------------------ телепорт

    /** Телепорт на безопасную клетку рядом с сущностью. */
    public boolean teleportNear(Entity e) {
        World w = bot.getWorld();
        BlockPos c = e.getBlockPos();
        for (int r = 1; r <= 3; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    for (int dy = 1; dy >= -2; dy--) {
                        BlockPos p = c.add(dx, dy, dz);
                        if (safeStand(w, p)) {
                            bot.getNavigation().stop();
                            bot.refreshPositionAndAngles(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, bot.getYaw(), bot.getPitch());
                            bot.fallDistance = 0;
                            target = null;
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    public static boolean safeStand(World w, BlockPos p) {
        BlockState feet = w.getBlockState(p);
        BlockState head = w.getBlockState(p.up());
        BlockState below = w.getBlockState(p.down());
        return BlockUtil.isPassable(w, p, feet) && BlockUtil.isPassable(w, p.up(), head)
                && BlockUtil.isSupport(w, p.down(), below);
    }
}
