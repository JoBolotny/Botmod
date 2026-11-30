package com.example.companionbot.entity;

import com.example.companionbot.config.BotConfig;
import com.example.companionbot.util.BlockUtil;
import com.example.companionbot.util.Inv;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.ArmorItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.MiningToolItem;
import net.minecraft.item.SwordItem;
import net.minecraft.sound.BlockSoundGroup;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.world.event.GameEvent;

/** Низкоуровневые действия бота в мире: ломать, ставить, бить, экипироваться. */
public class BotActions {
    public enum BreakResult { IN_PROGRESS, DONE, IMPOSSIBLE }

    private final CompanionEntity bot;
    private BlockPos breakPos;
    private float progress;
    private int lastStage = -1;
    private int hitTick;
    private int attackCooldown;

    public BotActions(CompanionEntity bot) { this.bot = bot; }

    // ------------------------------------------------------------------ ломание блоков

    /**
     * Ломает блок «как игрок»: учитывает инструмент, твёрдость, эффективность, дроп по правилам.
     * Вызывать каждый тик, пока возвращает IN_PROGRESS. Блок должен быть в зоне досягаемости.
     */
    public BreakResult breakBlock(BlockPos pos) {
        World w = bot.getWorld();
        BlockState state = w.getBlockState(pos);
        if (state.isAir()) { cancelBreak(); return BreakResult.DONE; }
        if (BlockUtil.hasFluid(state) && !state.isOpaque() && state.getCollisionShape(w, pos).isEmpty()) {
            cancelBreak();
            return BreakResult.DONE;
        }
        if (!BlockUtil.canBreak(w, pos, state)) { cancelBreak(); return BreakResult.IMPOSSIBLE; }

        if (!pos.equals(breakPos)) {
            cancelBreak();
            breakPos = pos.toImmutable();
            progress = 0f;
            lastStage = -1;
            equipBestTool(state);
        }
        bot.getLookControl().lookAt(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);

        ItemStack tool = bot.getMainHandStack();
        float hardness = state.getHardness(w, pos);
        boolean canHarvest = !state.isToolRequired() || tool.isSuitableFor(state);
        float speed = tool.getMiningSpeedMultiplier(state);
        if (speed > 1f) {
            int eff = EnchantmentHelper.getEfficiency(bot);
            if (eff > 0 && !tool.isEmpty()) speed += eff * eff + 1;
        }
        if (!bot.isOnGround()) speed /= 5f;
        if (bot.isSubmergedInWater()) speed /= 5f;
        float delta = hardness <= 0f ? 1f
                : speed / hardness / (canHarvest ? 30f : 100f) * (float) BotConfig.get().breakSpeedMultiplier;
        progress += delta;

        hitTick++;
        if (hitTick % 6 == 1) bot.swingHand(Hand.MAIN_HAND);
        if (hitTick % 4 == 1) {
            BlockSoundGroup g = state.getSoundGroup();
            w.playSound(null, pos, g.getHitSound(), SoundCategory.BLOCKS, (g.getVolume() + 1f) / 8f, g.getPitch() * 0.5f);
        }
        int stage = Math.min(9, (int) (progress * 10f));
        if (stage != lastStage) {
            lastStage = stage;
            w.setBlockBreakingInfo(bot.getId(), pos, stage);
        }

        if (progress >= 1f) {
            w.setBlockBreakingInfo(bot.getId(), pos, -1);
            BlockEntity be = w.getBlockEntity(pos);
            w.syncWorldEvent(2001, pos, Block.getRawIdFromState(state));
            if (canHarvest) Block.dropStacks(state, w, pos, be, bot, tool);
            w.setBlockState(pos, w.getFluidState(pos).getBlockState(), Block.NOTIFY_ALL);
            w.emitGameEvent(bot, GameEvent.BLOCK_DESTROY, pos);
            if (!tool.isEmpty() && hardness > 0f) tool.getItem().postMine(tool, w, state, pos, bot);
            breakPos = null;
            progress = 0f;
            lastStage = -1;
            return BreakResult.DONE;
        }
        return BreakResult.IN_PROGRESS;
    }

    public void cancelBreak() {
        if (breakPos != null) bot.getWorld().setBlockBreakingInfo(bot.getId(), breakPos, -1);
        breakPos = null;
        progress = 0f;
        lastStage = -1;
    }

    // ------------------------------------------------------------------ установка блоков

    /**
     * Ставит блок state в pos, списывая из инвентаря один предмет consume.
     * @return true если блок поставлен.
     */
    public boolean placeBlock(BlockPos pos, BlockState state, Item consume) {
        World w = bot.getWorld();
        BlockState cur = w.getBlockState(pos);
        if (!(cur.isAir() || cur.isReplaceable() || BlockUtil.hasFluid(cur))) return false;
        if (!state.canPlaceAt(w, pos)) return false;
        if (!w.canPlace(state, pos, net.minecraft.block.ShapeContext.absent())) return false;
        if (consume != null && Inv.count(bot, consume) <= 0) return false;
        if (consume != null) Inv.remove(bot, consume, 1);
        bot.getLookControl().lookAt(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        w.setBlockState(pos, state, Block.NOTIFY_ALL);
        BlockSoundGroup g = state.getSoundGroup();
        w.playSound(null, pos, g.getPlaceSound(), SoundCategory.BLOCKS, (g.getVolume() + 1f) / 2f, g.getPitch() * 0.8f);
        w.emitGameEvent(bot, GameEvent.BLOCK_PLACE, pos);
        bot.swingHand(Hand.MAIN_HAND);
        return true;
    }

    /** Поставить блок, взяв предмет, соответствующий блоку. */
    public boolean placeBlock(BlockPos pos, BlockState state) {
        return placeBlock(pos, state, state.getBlock().asItem());
    }

    // ------------------------------------------------------------------ бой

    public boolean canAttack() { return attackCooldown <= 0; }

    public void tickCooldown() { if (attackCooldown > 0) attackCooldown--; }

    public boolean attack(LivingEntity target) {
        if (attackCooldown > 0) return false;
        equipBestWeapon();
        bot.getLookControl().lookAt(target, 30f, 30f);
        bot.swingHand(Hand.MAIN_HAND);
        boolean hit = bot.tryAttack(target);
        ItemStack w = bot.getMainHandStack();
        if (hit && !w.isEmpty()) w.getItem().postHit(w, target, bot);
        attackCooldown = 12;
        return hit;
    }

    // ------------------------------------------------------------------ экипировка

    private void swapToHand(int invSlot) {
        SimpleInventory inv = bot.getInventory();
        ItemStack inHand = bot.getMainHandStack();
        ItemStack candidate = inv.getStack(invSlot);
        bot.equipStack(EquipmentSlot.MAINHAND, candidate);
        inv.setStack(invSlot, inHand);
    }

    private static double toolScore(ItemStack s, BlockState state) {
        if (s.isEmpty()) return 1.0;
        double sc = s.getMiningSpeedMultiplier(state);
        if (s.isSuitableFor(state)) sc += 1000;
        if (s.isDamageable() && s.getMaxDamage() - s.getDamage() <= 1) sc -= 500;
        return sc;
    }

    public void equipBestTool(BlockState state) {
        SimpleInventory inv = bot.getInventory();
        double best = toolScore(bot.getMainHandStack(), state);
        int bestSlot = -1;
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (s.isEmpty()) continue;
            double sc = toolScore(s, state);
            if (sc > best + 1e-6) { best = sc; bestSlot = i; }
        }
        if (bestSlot >= 0) swapToHand(bestSlot);
    }

    public static double weaponDamage(ItemStack s) {
        if (s.isEmpty()) return 0;
        Item it = s.getItem();
        if (it instanceof SwordItem sw) return sw.getAttackDamage() + 1.0;
        if (it instanceof MiningToolItem mt) return mt.getAttackDamage() + 0.5;
        return 0;
    }

    public void equipBestWeapon() {
        SimpleInventory inv = bot.getInventory();
        double best = weaponDamage(bot.getMainHandStack());
        int bestSlot = -1;
        for (int i = 0; i < inv.size(); i++) {
            double d = weaponDamage(inv.getStack(i));
            if (d > best + 1e-6) { best = d; bestSlot = i; }
        }
        if (bestSlot >= 0) swapToHand(bestSlot);
    }

    public boolean hasWeapon() {
        if (weaponDamage(bot.getMainHandStack()) > 0) return true;
        SimpleInventory inv = bot.getInventory();
        for (int i = 0; i < inv.size(); i++) if (weaponDamage(inv.getStack(i)) > 0) return true;
        return false;
    }

    private static double armorScore(ItemStack s) {
        if (s.isEmpty() || !(s.getItem() instanceof ArmorItem a)) return -1;
        double dur = s.isDamageable() ? 1.0 - (double) s.getDamage() / Math.max(1, s.getMaxDamage()) : 1.0;
        return (a.getProtection() + a.getToughness()) * (0.5 + 0.5 * dur);
    }

    /** Надеть лучшую броню из инвентаря (старая убирается в инвентарь). */
    public void equipBestArmor() {
        SimpleInventory inv = bot.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (s.isEmpty() || !(s.getItem() instanceof ArmorItem a)) continue;
            EquipmentSlot slot = a.getSlotType();
            if (slot.getType() != EquipmentSlot.Type.ARMOR) continue;
            ItemStack worn = bot.getEquippedStack(slot);
            if (armorScore(s) > armorScore(worn) + 1e-6) {
                bot.equipStack(slot, s);
                inv.setStack(i, worn);
            }
        }
    }

    /** Самая «изношенная» часть брони в процентах прочности (100 — всё целое / брони нет). */
    public int worstArmorPercent() {
        int worst = 100;
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST,
                EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            ItemStack s = bot.getEquippedStack(slot);
            if (s.isEmpty() || !s.isDamageable()) continue;
            int pct = 100 - (int) (100.0 * s.getDamage() / Math.max(1, s.getMaxDamage()));
            worst = Math.min(worst, pct);
        }
        return worst;
    }

    /** Бросить предметы под ноги цели (отдать игроку): помечаются, чтобы бот не подобрал их обратно. */
    public int dropTo(Vec3d at, java.util.function.Predicate<ItemStack> filter, int max) {
        SimpleInventory inv = bot.getInventory();
        int given = 0;
        for (int i = 0; i < inv.size() && given < max; i++) {
            ItemStack s = inv.getStack(i);
            if (s.isEmpty() || !filter.test(s)) continue;
            int n = Math.min(s.getCount(), max - given);
            ItemStack drop = s.copyWithCount(n);
            s.decrement(n);
            if (s.isEmpty()) inv.setStack(i, ItemStack.EMPTY);
            net.minecraft.entity.ItemEntity ie = new net.minecraft.entity.ItemEntity(
                    bot.getWorld(), at.x, at.y + 0.3, at.z, drop);
            ie.setPickupDelay(20);
            ie.addCommandTag("companion_gift");
            ie.setVelocity(0, 0.1, 0);
            bot.getWorld().spawnEntity(ie);
            given += n;
        }
        inv.markDirty();
        return given;
    }
}
