package com.example.companionbot.task;

import com.example.companionbot.config.BotConfig;
import com.example.companionbot.entity.CompanionEntity;
import com.example.companionbot.memory.BotMemory;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;

import java.util.List;

/**
 * Рефлекс отступления: при низком здоровье или превосходящих силах бот прекращает работу,
 * уходит к владельцу / в безопасное место, ест, просит о помощи. Если его настигли — бьётся.
 */
public class RetreatTask extends Task {
    public enum Reason { LOW_HEALTH, THREAT }

    private final Reason reason;
    private Vec3d dest;
    private int retarget;
    private int ticks;
    private int calmTicks;

    public RetreatTask(CompanionEntity bot, Reason reason, List<MobEntity> threats) {
        super(bot, Priority.DEFENSE);
        this.reason = reason;
    }

    @Override
    public String describe() {
        return reason == Reason.LOW_HEALTH ? "восстанавливаюсь (низкое здоровье)" : "отступаю от угрозы";
    }

    @Override public String startMessage() { return null; }

    @Override
    protected void onStart() {
        bot.mover().stop();
        bot.actions().cancelBreak();
        if (reason == Reason.LOW_HEALTH) {
            bot.say("Мне плохо (❤ " + (int) bot.getHealth() + "/" + (int) bot.getMaxHealth()
                    + "). Прекращаю работу и ухожу в безопасное место.");
        }
    }

    @Override
    protected Status run() {
        BotConfig cfg = BotConfig.get();
        ticks++;
        List<MobEntity> threats = bot.survival().findThreats();
        MobEntity close = threats.isEmpty() ? null : threats.get(0);

        // настигли — отбиваемся
        if (close != null && bot.distanceTo(close) <= 2.6) bot.actions().attack(close);

        if (dest == null || --retarget <= 0 || bot.mover().hasFailed() || bot.mover().hasArrived()) {
            dest = chooseSafeSpot(threats);
            retarget = 40;
            if (dest != null) bot.mover().goTo(dest, 2.5);
        }

        float pct = 100f * bot.getHealth() / bot.getMaxHealth();
        boolean healthy = pct >= Math.min(95f, cfg.lowHealthPercent + 25f);

        if (reason == Reason.LOW_HEALTH) {
            if (healthy && threats.isEmpty()) { bot.say("Я восстановился, продолжаю."); return Status.SUCCESS; }
            if (!healthy && threats.isEmpty() && ticks % 400 == 399) {
                bot.survival().askForHelp("Здоровье низкое, а еды для лечения нет");
            }
            return Status.RUNNING;
        }
        // отступление от угрозы
        if (threats.isEmpty()) calmTicks++; else calmTicks = 0;
        if (calmTicks > 60) return Status.SUCCESS;
        if (ticks > 600) return Status.SUCCESS;
        return Status.RUNNING;
    }

    private Vec3d chooseSafeSpot(List<MobEntity> threats) {
        World w = bot.getWorld();
        ServerPlayerEntity owner = bot.getOwner();
        if (owner != null && owner.getWorld() == w && owner.distanceTo(bot) < 64 && owner.distanceTo(bot) > 4) {
            return owner.getPos();
        }
        if (owner != null && owner.getWorld() == w && owner.distanceTo(bot) <= 4) return null;   // уже рядом с владельцем
        BotMemory.Entry safe = bot.memory().nearest(BotMemory.Kind.SAFE, null, bot.getBlockPos(), w);
        if (safe != null && safe.pos.getSquaredDistance(bot.getBlockPos()) < 80 * 80) return Vec3d.ofBottomCenter(safe.pos);
        if (!threats.isEmpty()) {
            Vec3d avg = Vec3d.ZERO;
            for (MobEntity m : threats) avg = avg.add(m.getPos());
            avg = avg.multiply(1.0 / threats.size());
            Vec3d away = bot.getPos().subtract(avg);
            if (away.lengthSquared() < 0.01) away = new Vec3d(1, 0, 0);
            away = away.normalize().multiply(18);
            int x = (int) Math.floor(bot.getX() + away.x), z = (int) Math.floor(bot.getZ() + away.z);
            BlockPos top = w.getTopPosition(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, new BlockPos(x, 0, z));
            return Vec3d.ofBottomCenter(top);
        }
        return Vec3d.ofBottomCenter(bot.getHome());
    }

    @Override
    protected void onStop() {
        bot.mover().stop();
    }
}
