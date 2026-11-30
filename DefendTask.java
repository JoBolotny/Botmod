package com.example.companionbot.task;

import com.example.companionbot.config.BotConfig;
import com.example.companionbot.entity.CompanionEntity;
import net.minecraft.entity.mob.MobEntity;

import java.util.List;

/** Рефлекс защиты (высший приоритет): подойти и убить ближайшую угрозу. */
public class DefendTask extends Task {
    private MobEntity target;
    private int ticks;
    private int retarget;
    private int kills;

    public DefendTask(CompanionEntity bot, List<MobEntity> threats) {
        super(bot, Priority.DEFENSE);
        this.target = threats.isEmpty() ? null : threats.get(0);
    }

    @Override public String describe() { return "сражаюсь"; }

    @Override public String startMessage() { return null; }

    @Override
    protected void onStart() {
        bot.mover().stop();
        bot.actions().equipBestWeapon();
    }

    @Override
    protected Status run() {
        BotConfig cfg = BotConfig.get();
        if (++ticks > 1200) return Status.SUCCESS;
        float pct = 100f * bot.getHealth() / bot.getMaxHealth();
        if (pct <= cfg.lowHealthPercent) return Status.FAILED;   // модуль выживания запустит отступление

        if (target != null && !target.isAlive()) { kills++; target = null; }
        if (target == null || target.distanceTo(bot) > 28) target = pickTarget();
        if (target == null) {
            if (kills > 0) bot.say("✔ Угроза устранена.");
            return Status.SUCCESS;
        }
        double d = bot.distanceTo(target);
        bot.setSprinting(d > 5);
        bot.getLookControl().lookAt(target, 30f, 30f);
        if (d <= 2.9 && bot.canSee(target)) {
            bot.getNavigation().stop();
            bot.actions().attack(target);
        } else if (--retarget <= 0 || bot.getNavigation().isIdle()) {
            bot.getNavigation().startMovingTo(target, 1.2);
            retarget = 6;
        }
        return Status.RUNNING;
    }

    private MobEntity pickTarget() {
        List<MobEntity> list = bot.survival().findThreats();
        return list.isEmpty() ? null : list.get(0);
    }

    @Override
    protected void onStop() {
        bot.getNavigation().stop();
        bot.setSprinting(false);
    }
}
