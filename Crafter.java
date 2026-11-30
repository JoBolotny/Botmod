package com.example.companionbot.util;

import com.example.companionbot.config.BotConfig;
import com.example.companionbot.entity.CompanionEntity;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.recipe.CraftingRecipe;
import net.minecraft.recipe.Ingredient;
import net.minecraft.recipe.RecipeType;
import net.minecraft.recipe.SpecialCraftingRecipe;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Универсальный крафт по рецептам игры (в любом месте, без верстака — настройка craftAnywhere).
 * Умеет цепочки: брёвна → доски → палки → кирка; уголь + палка → факелы.
 */
public final class Crafter {
    private Crafter() {}

    /** Пытается добиться, чтобы в инвентаре было минимум `need` предметов item (крафтит недостающее). */
    public static boolean ensure(CompanionEntity bot, Item item, int need) {
        if (!BotConfig.get().craftAnywhere) return Inv.count(bot, item) >= need;
        return make(bot, item, need, 0);
    }

    private static boolean make(CompanionEntity bot, Item item, int need, int depth) {
        int have = Inv.count(bot, item);
        if (have >= need) return true;
        if (depth > 3) return false;
        World w = bot.getWorld();
        List<CraftingRecipe> recipes = new ArrayList<>();
        for (CraftingRecipe r : w.getRecipeManager().listAllOfType(RecipeType.CRAFTING)) {
            if (r instanceof SpecialCraftingRecipe) continue;
            ItemStack out = r.getOutput(w.getRegistryManager());
            if (!out.isEmpty() && out.isOf(item)) recipes.add(r);
        }
        recipes.sort(Comparator.comparingInt(r -> r.getIngredients().size()));
        for (CraftingRecipe r : recipes) {
            int perCraft = r.getOutput(w.getRegistryManager()).getCount();
            int crafts = (int) Math.ceil((need - have) / (double) perCraft);
            if (tryRecipe(bot, r, crafts, perCraft, depth)) return true;
        }
        return false;
    }

    private static boolean tryRecipe(CompanionEntity bot, CraftingRecipe r, int crafts, int perCraft, int depth) {
        // выбираем для каждого ингредиента конкретный предмет (тот, что есть; иначе пробуем скрафтить)
        List<Item> chosen = new ArrayList<>();
        Map<Item, Integer> reserved = new HashMap<>();
        for (Ingredient ing : r.getIngredients()) {
            if (ing.isEmpty()) continue;
            Item pick = null;
            for (ItemStack alt : ing.getMatchingStacks()) {
                int free = Inv.count(bot, alt.getItem()) - reserved.getOrDefault(alt.getItem(), 0);
                if (free >= crafts) { pick = alt.getItem(); break; }
            }
            if (pick == null) {
                for (ItemStack alt : ing.getMatchingStacks()) {
                    int already = reserved.getOrDefault(alt.getItem(), 0);
                    if (make(bot, alt.getItem(), already + crafts, depth + 1)) { pick = alt.getItem(); break; }
                }
            }
            if (pick == null) return false;
            chosen.add(pick);
            reserved.merge(pick, crafts, Integer::sum);
        }
        for (Map.Entry<Item, Integer> e : reserved.entrySet()) {
            if (Inv.count(bot, e.getKey()) < e.getValue()) return false;
        }
        for (Map.Entry<Item, Integer> e : reserved.entrySet()) Inv.remove(bot, e.getKey(), e.getValue());
        ItemStack out = r.getOutput(bot.getWorld().getRegistryManager()).copy();
        out.setCount(perCraft * crafts);
        ItemStack rest = Inv.add(bot, out);
        if (!rest.isEmpty()) bot.dropStack(rest);
        return true;
    }

    /** Гарантировать кирку нужного уровня (0..3). Для железной и алмазной нужны слитки/алмазы в инвентаре. */
    public static boolean ensurePickaxe(CompanionEntity bot, int tier) {
        if (Tools.bestPickaxeTier(bot) >= tier) return true;
        for (int t = tier; t <= Math.min(3, tier + 1); t++) {
            Item pick = Tools.pickaxeForTier(t);
            if (ensure(bot, pick, 1)) return true;
        }
        return Tools.bestPickaxeTier(bot) >= tier;
    }

    /** Сколько «единиц дерева» (доски) у бота: брёвна дают по 4. */
    public static int woodUnits(CompanionEntity bot) {
        int logs = Inv.count(bot, s -> s.isIn(ItemTags.LOGS));
        int planks = Inv.count(bot, s -> s.isIn(ItemTags.PLANKS));
        return logs * 4 + planks;
    }

    public static boolean hasTorchMaterials(CompanionEntity bot) {
        return Inv.count(bot, Items.TORCH) > 0
                || (Inv.count(bot, s -> s.isOf(Items.COAL) || s.isOf(Items.CHARCOAL)) > 0 && woodUnits(bot) >= 2);
    }
}
