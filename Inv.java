package com.example.companionbot.util;

import com.example.companionbot.entity.CompanionEntity;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import java.util.function.Predicate;

/** Операции над инвентарём бота. */
public final class Inv {
    private Inv() {}

    public static int count(CompanionEntity bot, Predicate<ItemStack> p) {
        SimpleInventory inv = bot.getInventory();
        int n = 0;
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (!s.isEmpty() && p.test(s)) n += s.getCount();
        }
        return n;
    }

    public static int count(CompanionEntity bot, Item item) {
        return count(bot, s -> s.isOf(item));
    }

    /** Кладёт предмет; возвращает остаток, который не поместился. */
    public static ItemStack add(CompanionEntity bot, ItemStack stack) {
        return bot.getInventory().addStack(stack);
    }

    /** Забирает до n предметов, подходящих под условие. Возвращает, сколько реально забрано. */
    public static int remove(CompanionEntity bot, Predicate<ItemStack> p, int n) {
        SimpleInventory inv = bot.getInventory();
        int left = n;
        for (int i = 0; i < inv.size() && left > 0; i++) {
            ItemStack s = inv.getStack(i);
            if (s.isEmpty() || !p.test(s)) continue;
            int take = Math.min(left, s.getCount());
            s.decrement(take);
            if (s.isEmpty()) inv.setStack(i, ItemStack.EMPTY);
            left -= take;
        }
        inv.markDirty();
        return n - left;
    }

    public static int remove(CompanionEntity bot, Item item, int n) {
        return remove(bot, s -> s.isOf(item), n);
    }

    public static int freeSlots(CompanionEntity bot) {
        SimpleInventory inv = bot.getInventory();
        int n = 0;
        for (int i = 0; i < inv.size(); i++) if (inv.getStack(i).isEmpty()) n++;
        return n;
    }

    public static boolean isFull(CompanionEntity bot) {
        return freeSlots(bot) <= 0;
    }

    public static ItemStack find(CompanionEntity bot, Predicate<ItemStack> p) {
        SimpleInventory inv = bot.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (!s.isEmpty() && p.test(s)) return s;
        }
        return ItemStack.EMPTY;
    }
}
