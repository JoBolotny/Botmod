package com.example.companionbot.build;

import com.example.companionbot.entity.CompanionEntity;
import com.example.companionbot.util.Catalog;
import com.example.companionbot.util.Crafter;
import com.example.companionbot.util.Inv;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.util.Identifier;

/** Подбор и добыча материалов для стройки: доски из брёвен, булыжник, дверь/сундук/стекло/кровать/факелы. */
public final class Materials {
    private Materials() {}

    public record StructMat(BlockState state, Item item) {}

    public static Item itemOf(String path) { return Registries.ITEM.get(new Identifier("minecraft", path)); }

    public static int totalPlanks(CompanionEntity bot) { return Inv.count(bot, s -> s.isIn(ItemTags.PLANKS)); }

    public static int stoneCount(CompanionEntity bot) {
        return Inv.count(bot, Items.COBBLESTONE) + Inv.count(bot, Items.COBBLED_DEEPSLATE) + Inv.count(bot, Items.BLACKSTONE);
    }

    /** Доски, которых у бота больше всего (null — досок нет). */
    public static Item bestPlanks(CompanionEntity bot) {
        Item best = null;
        int bc = 0;
        for (Catalog.Wood w : Catalog.WOODS) {
            Item it = itemOf(w.id() + "_planks");
            int c = Inv.count(bot, it);
            if (c > bc) { bc = c; best = it; }
        }
        return best;
    }

    /** Крафтит доски из брёвен, пока досок меньше need. Возвращает общее число досок. */
    public static int ensurePlanks(CompanionEntity bot, int need) {
        int have = totalPlanks(bot);
        if (have >= need) return have;
        for (Catalog.Wood w : Catalog.WOODS) {
            Item log = itemOf(w.id() + "_log");
            Item planks = itemOf(w.id() + "_planks");
            int logs = Inv.count(bot, log);
            if (logs <= 0) continue;
            int crafts = Math.min(logs, (int) Math.ceil((need - have) / 4.0));
            Crafter.ensure(bot, planks, Inv.count(bot, planks) + crafts * 4);
            have = totalPlanks(bot);
            if (have >= need) break;
        }
        return totalPlanks(bot);
    }

    /** Основной строительный блок для выбранного материала; null — материал закончился. */
    public static StructMat struct(CompanionEntity bot, BuildSession.Mat mat) {
        if (mat == BuildSession.Mat.WOOD) {
            Item p = bestPlanks(bot);
            if (p == null) {
                ensurePlanks(bot, 8);
                p = bestPlanks(bot);
            } else if (Inv.count(bot, p) < 2) {
                ensurePlanks(bot, 16);
                p = bestPlanks(bot);
            }
            if (p == null || !(p instanceof BlockItem bi)) return null;
            return new StructMat(bi.getBlock().getDefaultState(), p);
        }
        Item[] opts = {Items.COBBLESTONE, Items.COBBLED_DEEPSLATE, Items.BLACKSTONE};
        Item best = null;
        int bc = 0;
        for (Item o : opts) {
            int c = Inv.count(bot, o);
            if (c > bc) { bc = c; best = o; }
        }
        if (best == null || !(best instanceof BlockItem bi)) return null;
        return new StructMat(bi.getBlock().getDefaultState(), best);
    }

    /** Дверь: берём вид, из которого можно скрафтить (6 досок). null — не получилось. */
    public static Item door(CompanionEntity bot) {
        Item existing = null;
        for (Catalog.Wood w : Catalog.WOODS) {
            Item d = itemOf(w.id() + "_door");
            if (Inv.count(bot, d) > 0) existing = d;
        }
        if (existing != null) return existing;
        ensurePlanks(bot, 6);
        Item best = bestPlanks(bot);
        if (best != null) {
            String path = Registries.ITEM.getId(best).getPath().replace("_planks", "_door");
            Item d = itemOf(path);
            if (Crafter.ensure(bot, d, 1)) return d;
        }
        for (Catalog.Wood w : Catalog.WOODS) {
            Item d = itemOf(w.id() + "_door");
            if (Crafter.ensure(bot, d, 1)) return d;
        }
        return null;
    }

    public static boolean hasGlass(CompanionEntity bot) {
        return Inv.count(bot, Items.GLASS_PANE) > 0 || Crafter.ensure(bot, Items.GLASS_PANE, 1);
    }

    public static ItemStack bed(CompanionEntity bot) { return Inv.find(bot, s -> s.isIn(ItemTags.BEDS)); }

    public static boolean chest(CompanionEntity bot) {
        if (Inv.count(bot, Items.CHEST) > 0) return true;
        ensurePlanks(bot, 8);
        return Crafter.ensure(bot, Items.CHEST, 1);
    }

    public static boolean torch(CompanionEntity bot) {
        return Inv.count(bot, Items.TORCH) > 0 || Crafter.ensure(bot, Items.TORCH, 4);
    }

    public static Block blockOf(Item i) { return i instanceof BlockItem bi ? bi.getBlock() : Blocks.AIR; }
}
