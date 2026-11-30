package com.example.companionbot.task;

import com.example.companionbot.config.BotConfig;
import com.example.companionbot.entity.CompanionEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.function.Supplier;

/** Дойти до точки (или до движущейся цели, например владельца). */
public class GotoTask extends Task {
    private final String label;
    private final Supplier<Vec3d> dest;
    private final double arrive;
    private final boolean teleportFallback;
    private int retarget;
    private int ticks;

    public GotoTask(CompanionEntity bot, String label, Supplier<Vec3d> dest, double arrive, boolean teleportFallback) {
        super(bot, Priority.COMMAND);
        this.label = label;
        this.dest = dest;
        this.arrive = arrive;
        this.teleportFallback = teleportFallback;
    }

    public static GotoTask toPos(CompanionEntity bot, String label, BlockPos pos) {
        Vec3d v = Vec3d.ofBottomCenter(pos);
        return new GotoTask(bot, label, () -> v, 2.0, false);
    }

    public static GotoTask toOwner(CompanionEntity bot) {
        return new GotoTask(bot, "к владельцу", () -> {
            ServerPlayerEntity o = bot.getOwner();
            return (o == null || o.getWorld() != bot.getWorld()) ? null : o.getPos();
        }, Math.max(2.5, BotConfig.get().followDistance), true);
    }

    @Override public String describe() { return "иду " + label; }

    @Override public String startMessage() { return "Иду " + label + "."; }

    @Override
    protected void onStart() { bot.mover().stop(); }

    @Override
    protected Status run() {
        Vec3d d = dest.get();
        if (d == null) { result = "Не знаю, куда идти (" + label + ")."; return Status.FAILED; }
        if (++ticks > 20 * 60 * 10) { result = "Иду слишком долго, отменяю (" + label + ")."; return Status.FAILED; }
        if (--retarget <= 0) {
            bot.mover().goTo(d, arrive);
            retarget = 20;
        }
        if (bot.mover().hasArrived()) { result = "Пришёл " + label + "."; return Status.SUCCESS; }
        if (bot.mover().hasFailed()) {
            ServerPlayerEntity o = bot.getOwner();
            if (teleportFallback && BotConfig.get().teleportWhenFar && o != null && o.getWorld() == bot.getWorld()
                    && bot.mover().teleportNear(o)) {
                result = "Не нашёл пути и телепортировался к владельцу.";
                return Status.SUCCESS;
            }
            result = "Не могу добраться " + label + " (путь заблокирован).";
            return Status.FAILED;
        }
        return Status.RUNNING;
    }

    @Override protected void onStop() { bot.mover().stop(); }
}
