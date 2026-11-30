package com.example.companionbot.task;

import com.example.companionbot.CompanionBotMod;
import com.example.companionbot.ai.Mover;
import com.example.companionbot.config.BotConfig;
import com.example.companionbot.entity.CompanionEntity;
import net.fabricmc.fabric.api.dimension.v1.FabricDimensions;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.TeleportTarget;

/** Постоянный приказ: следовать за владельцем или за игроком по имени, пока не придёт другая команда. */
public class FollowTask extends Task {
    protected final String targetName;
    private int retarget;
    private int failCooldown;
    private int otherDimTicks;
    private boolean lostAnnounced;

    /** targetName == null — следовать за владельцем. */
    public FollowTask(CompanionEntity bot, String targetName) {
        super(bot, Priority.FOLLOW);
        this.targetName = (targetName == null || targetName.isBlank()) ? null : targetName;
    }

    public String label() {
        if (targetName != null) return targetName;
        return bot.getOwnerName().isEmpty() ? "владельцем" : bot.getOwnerName();
    }

    @Override public String describe() { return "следую за " + label(); }

    @Override public String startMessage() { return "Иду за " + label() + "."; }

    protected ServerPlayerEntity resolve() {
        MinecraftServer server = bot.getServer();
        if (server == null) return null;
        if (targetName == null) return bot.getOwner();
        return server.getPlayerManager().getPlayer(targetName);
    }

    @Override
    protected void onStart() { bot.mover().stop(); }

    @Override
    protected Status run() {
        BotConfig cfg = BotConfig.get();
        Mover mover = bot.mover();
        ServerPlayerEntity t = resolve();
        if (t == null || t.isSpectator()) {
            if (!lostAnnounced) {
                lostAnnounced = true;
                bot.say("Не вижу " + label() + " (нет в игре?). Жду.");
            }
            mover.stop();
            return Status.RUNNING;
        }
        lostAnnounced = false;
        if (t.getWorld() != bot.getWorld()) {
            followAcrossDimension(t);
            return Status.RUNNING;
        }
        otherDimTicks = 0;

        double d = bot.distanceTo(t);
        double keep = cfg.followDistance;
        if (failCooldown > 0) failCooldown--;

        if (d > cfg.teleportDistance && cfg.teleportWhenFar) {
            if (mover.teleportNear(t)) mover.stop();
            return Status.RUNNING;
        }
        if (mover.hasFailed() && failCooldown == 0) {
            failCooldown = 60;
            if (cfg.teleportWhenFar && d > 24) mover.teleportNear(t);
            mover.stop();
        }
        if (d > keep + 1.5) {
            if (failCooldown == 0) {
                boolean tooFar = mover.target() != null && mover.target().squaredDistanceTo(t.getPos()) > 9;
                if (--retarget <= 0 || !mover.isMoving() || tooFar) {
                    mover.goTo(t, keep);
                    retarget = 10;
                }
            }
        } else {
            if (mover.isMoving() && d <= keep + 0.5) mover.stop();
            bot.getLookControl().lookAt(t, 20f, 20f);
        }
        return Status.RUNNING;
    }

    private void followAcrossDimension(ServerPlayerEntity t) {
        if (!BotConfig.get().teleportWhenFar) return;
        if (++otherDimTicks < 60) return;
        otherDimTicks = 0;
        try {
            ServerWorld dest = (ServerWorld) t.getWorld();
            FabricDimensions.teleport(bot, dest, new TeleportTarget(t.getPos(), Vec3d.ZERO, t.getYaw(), t.getPitch()));
        } catch (Exception e) {
            CompanionBotMod.LOGGER.warn("Не удалось последовать за игроком в другое измерение", e);
        }
    }

    @Override protected void onStop() { bot.mover().stop(); }

    @Override public boolean reportsResult() { return false; }
}
