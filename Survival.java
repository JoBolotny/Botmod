package com.example.companionbot.survival;

import com.example.companionbot.config.BotConfig;
import com.example.companionbot.entity.CompanionEntity;
import com.example.companionbot.task.DefendTask;
import com.example.companionbot.task.GuardTask;
import com.example.companionbot.task.RetreatTask;
import com.example.companionbot.util.Inv;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.effect.StatusEffectCategory;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.mob.Angerable;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.FoodComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import com.mojang.datafixers.util.Pair;
import net.minecraft.util.math.Box;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Модуль выживания и безопасности: симуляция сытости, еда, лечение,
 * обнаружение угроз, оценка «драться или отступать», предупреждения игроку.
 */
public class Survival {
    private final CompanionEntity bot;

    private float food = 20f;
    private float saturation = 5f;
    private int hungerTimer;
    private int eatTicks;
    private int eatCooldown;
    private ItemStack eating = ItemStack.EMPTY;
    private long lastWarnTick = -10000;
    private long lastNoFoodTick = -10000;
    private long lastHelpTick = -10000;
    private long lastArmorWarn = -100000;
    private int lastThreatCount;

    public Survival(CompanionEntity bot) { this.bot = bot; }

    public boolean isEating() { return eatTicks > 0; }

    public float food() { return food; }

    public void setFood(float f) { this.food = Math.max(0f, Math.min(20f, f)); }

    // ------------------------------------------------------------------ тик

    public void tick() {
        if (!(bot.getWorld() instanceof ServerWorld world)) return;
        simulateHunger();
        if (eatTicks > 0) { tickEating(world); return; }
        if (bot.age % 100 == 7) {
            bot.actions().equipBestArmor();
            armorWarning(world);
        }
        if (bot.age % 10 == 3) scanDanger(world);
        if (BotConfig.get().autonomy >= 1) {
            maybeEat();
            lowHealthCheck(world);
        }
    }

    private void simulateHunger() {
        BotConfig cfg = BotConfig.get();
        if (++hungerTimer >= cfg.hungerIntervalTicks) {
            hungerTimer = 0;
            if (saturation > 0f) saturation = Math.max(0f, saturation - 1f);
            else food = Math.max(0f, food - 1f);
        }
        if (bot.age % 80 == 0) {
            if (food >= 18f && bot.getHealth() < bot.getMaxHealth()) {
                bot.heal(1f);
            } else if (food <= 0f && bot.getHealth() > 6f) {
                bot.damage(bot.getDamageSources().starve(), 1f);
            }
        }
    }

    // ------------------------------------------------------------------ еда

    private void maybeEat() {
        BotConfig cfg = BotConfig.get();
        if (eatCooldown > 0) { eatCooldown--; return; }
        float hpFrac = bot.getHealth() / bot.getMaxHealth();
        boolean hungry = food <= cfg.eatBelowFood;
        boolean needHeal = hpFrac < 0.7f && food < 20f;
        if (!hungry && !needHeal) return;
        if (hpFrac > 0.35f) {
            List<MobEntity> near = findThreats();
            if (!near.isEmpty() && near.get(0).distanceTo(bot) < 6) return;
        }
        SimpleInventory inv = bot.getInventory();
        int bestSlot = -1;
        double bestScore = -1;
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (s.isEmpty() || !s.isFood()) continue;
            FoodComponent fc = s.getItem().getFoodComponent();
            if (fc == null) continue;
            boolean harmful = false;
            for (Pair<StatusEffectInstance, Float> p : fc.getStatusEffects()) {
                if (p.getFirst().getEffectType().getCategory() == StatusEffectCategory.HARMFUL) harmful = true;
            }
            if (harmful && food > 4f) continue;
            if ((s.isOf(Items.GOLDEN_APPLE) || s.isOf(Items.ENCHANTED_GOLDEN_APPLE)) && hpFrac > 0.35f) continue;
            double score = fc.getHunger() + fc.getSaturationModifier() * 2.0 - (harmful ? 5 : 0);
            if (score > bestScore) { bestScore = score; bestSlot = i; }
        }
        if (bestSlot < 0) {
            if (hungry && ((ServerWorld) bot.getWorld()).getTime() - lastNoFoodTick > 3000) {
                lastNoFoodTick = ((ServerWorld) bot.getWorld()).getTime();
                bot.say("Я голоден (сытость " + (int) food + "/20), а еды нет. Положи мне еду: Shift+ПКМ по мне.");
            }
            eatCooldown = 200;
            return;
        }
        ItemStack src = inv.getStack(bestSlot);
        eating = src.copyWithCount(1);
        src.decrement(1);
        if (src.isEmpty()) inv.setStack(bestSlot, ItemStack.EMPTY);
        inv.markDirty();
        bot.equipStack(EquipmentSlot.OFFHAND, eating);
        eatTicks = 32;
    }

    private void tickEating(ServerWorld world) {
        bot.getNavigation().stop();
        eatTicks--;
        if (eatTicks % 5 == 0) {
            world.playSound(null, bot.getBlockPos(), SoundEvents.ENTITY_GENERIC_EAT, SoundCategory.NEUTRAL, 0.6f, 1f);
        }
        if (eatTicks <= 0) {
            FoodComponent fc = eating.getItem().getFoodComponent();
            if (fc != null) {
                food = Math.min(20f, food + fc.getHunger());
                saturation = Math.min(food, saturation + fc.getHunger() * fc.getSaturationModifier() * 2f);
            }
            bot.eatFood(world, eating);
            bot.equipStack(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
            eating = ItemStack.EMPTY;
            eatCooldown = 20;
        }
    }

    // ------------------------------------------------------------------ низкое здоровье

    private void lowHealthCheck(ServerWorld world) {
        BotConfig cfg = BotConfig.get();
        float pct = 100f * bot.getHealth() / bot.getMaxHealth();
        if (pct > cfg.lowHealthPercent) return;
        if (bot.tasks().current() instanceof RetreatTask) return;
        bot.tasks().interrupt(new RetreatTask(bot, RetreatTask.Reason.LOW_HEALTH, new ArrayList<>()));
    }

    /** Просьба о помощи (не чаще раза в 30 с). */
    public void askForHelp(String why) {
        if (!(bot.getWorld() instanceof ServerWorld w)) return;
        if (w.getTime() - lastHelpTick < 600) return;
        lastHelpTick = w.getTime();
        bot.say("⚠ " + why + " (❤ " + (int) bot.getHealth() + "/" + (int) bot.getMaxHealth() + "). Помоги мне!");
    }

    private void armorWarning(ServerWorld world) {
        if (world.getTime() - lastArmorWarn < 6000) return;
        int worst = bot.actions().worstArmorPercent();
        if (worst <= 15) {
            lastArmorWarn = world.getTime();
            bot.say("Моя броня почти сломана (" + worst + "% прочности).");
        }
    }

    // ------------------------------------------------------------------ угрозы

    public boolean isThreat(MobEntity m, ServerPlayerEntity owner) {
        BotConfig cfg = BotConfig.get();
        if (!(m instanceof Monster) || !m.isAlive()) return false;
        if (m instanceof Angerable a && !a.hasAngerTime()) return false;
        double d = m.distanceTo(bot);
        if (d <= 8) return true;
        if (m.getTarget() == bot && d <= 16) return true;
        if (cfg.autonomy >= 2 && owner != null && owner.getWorld() == bot.getWorld()) {
            boolean guard = bot.tasks().standing() instanceof GuardTask;
            if (m.distanceTo(owner) <= (guard ? 16 : 10)) return true;
        }
        return false;
    }

    public List<MobEntity> findThreats() {
        ServerPlayerEntity owner = bot.getOwner();
        Box box = bot.getBoundingBox().expand(BotConfig.get().autonomy >= 2 ? 22 : 12);
        List<MobEntity> list = new ArrayList<>(bot.getWorld().getEntitiesByClass(MobEntity.class, box, m -> isThreat(m, owner)));
        list.sort(Comparator.comparingDouble(m -> m.squaredDistanceTo(bot)));
        return list;
    }

    private void scanDanger(ServerWorld world) {
        BotConfig cfg = BotConfig.get();
        List<MobEntity> threats = findThreats();
        int n = threats.size();
        if (n == 0) { lastThreatCount = 0; return; }
        if (n != lastThreatCount && world.getTime() - lastWarnTick > 200) {
            lastWarnTick = world.getTime();
            MobEntity first = threats.get(0);
            bot.say(Text.literal("⚠ Опасность: ").append(first.getType().getName())
                    .append(n > 1 ? Text.literal(" и ещё " + (n - 1)) : Text.empty())
                    .append(" в " + (int) first.distanceTo(bot) + " бл."));
        }
        lastThreatCount = n;
        if (cfg.autonomy <= 0) return;
        if (bot.tasks().isDefending()) return;
        if (canFight(threats)) {
            bot.tasks().interrupt(new DefendTask(bot, threats));
        } else {
            bot.tasks().interrupt(new RetreatTask(bot, RetreatTask.Reason.THREAT, threats));
            askForHelp("Слишком опасно, отступаю");
        }
    }

    /** Грубая оценка исхода боя: сколько урона бот получит, пока убьёт всех. */
    public boolean canFight(List<MobEntity> threats) {
        BotConfig cfg = BotConfig.get();
        float pct = 100f * bot.getHealth() / bot.getMaxHealth();
        if (pct <= cfg.lowHealthPercent) return false;
        double atk = Math.max(1.0, bot.getAttributeValue(EntityAttributes.GENERIC_ATTACK_DAMAGE));
        double cum = 0, taken = 0;
        for (MobEntity m : threats) {
            double ttk = Math.max(1.0, m.getHealth() + m.getArmor() * 0.5) / atk * 0.6;
            cum += ttk;
            taken += dps(m) * cum;
        }
        taken *= 1.0 - Math.min(0.8, bot.getArmor() * 0.04);
        boolean guard = bot.tasks().standing() instanceof GuardTask;
        return taken < bot.getHealth() * (guard ? 1.0 : 0.7);
    }

    private double dps(MobEntity m) {
        double a = m.getAttributeContainer().hasAttribute(EntityAttributes.GENERIC_ATTACK_DAMAGE)
                ? m.getAttributeValue(EntityAttributes.GENERIC_ATTACK_DAMAGE) : 4.0;
        if (m instanceof CreeperEntity) a = 22.0;
        EntityType<?> t = m.getType();
        if (t == EntityType.GHAST || t == EntityType.WITHER || t == EntityType.WARDEN
                || t == EntityType.ENDER_DRAGON || t == EntityType.RAVAGER) a = Math.max(a, 30.0);
        return a * 0.8;
    }

    // ------------------------------------------------------------------ статус

    public String statusLine() {
        int slots = 36 - Inv.freeSlots(bot);
        StringBuilder sb = new StringBuilder();
        sb.append("❤ ").append((int) Math.ceil(bot.getHealth())).append("/").append((int) bot.getMaxHealth());
        sb.append(" | 🍗 ").append((int) food).append("/20");
        sb.append(" | 🎒 ").append(slots).append("/36");
        sb.append(" | ").append(bot.tasks().describe());
        int armor = bot.actions().worstArmorPercent();
        if (bot.getArmor() > 0) sb.append(" | броня ").append(bot.getArmor()).append(" (мин. прочность ").append(armor).append("%)");
        return sb.toString();
    }
}
