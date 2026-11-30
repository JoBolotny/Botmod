package com.example.companionbot.util;

import com.example.companionbot.entity.CompanionEntity;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.PickaxeItem;

/** Проверка инструментов бота. */
public final class Tools {
    private Tools() {}

    /** Уровень лучшей кирки (0 дерево/золото, 1 камень, 2 железо, 3 алмаз/незерит); -1 — кирки нет. */
    public static int bestPickaxeTier(CompanionEntity bot) {
        int best = tier(bot.getMainHandStack());
        SimpleInventory inv = bot.getInventory();
        for (int i = 0; i < inv.size(); i++) best = Math.max(best, tier(inv.getStack(i)));
        return best;
    }

    private static int tier(ItemStack s) {
        if (s.isEmpty() || !(s.getItem() instanceof PickaxeItem p)) return -1;
        if (s.isDamageable() && s.getMaxDamage() - s.getDamage() <= 1) return -1;
        return p.getMaterial().getMiningLevel();
    }

    public static Item pickaxeForTier(int tier) {
        return switch (tier) {
            case 0 -> Items.WOODEN_PICKAXE;
            case 1 -> Items.STONE_PICKAXE;
            case 2 -> Items.IRON_PICKAXE;
            default -> Items.DIAMOND_PICKAXE;
        };
    }

    public static String tierName(int tier) {
        return switch (tier) {
            case 0 -> "деревянная";
            case 1 -> "каменная";
            case 2 -> "железная";
            default -> "алмазная";
        };
    }
}
