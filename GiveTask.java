package com.example.companionbot.task;

import com.example.companionbot.config.BotConfig;
import com.example.companionbot.entity.CompanionEntity;
import com.example.companionbot.util.Catalog;
import com.example.companionbot.util.Txt;
import net.minecraft.block.Block;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.ArmorItem;
import net.minecraft.item.BlockItem;
import net.minecraft.item.BowItem;
import net.minecraft.item.CrossbowItem;
import net.minecraft.item.FishingRodItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.ShieldItem;
import net.minecraft.item.ToolItem;
import net.minecraft.item.TridentItem;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec3d;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Predicate;

/** Отдать добычу владельцу: подойти и выбросить предметы ему под ноги. «all» — всё, кроме инструментов, брони, еды и факелов. */
public class GiveTask extends Task {
    private final String subject;
    private final int amount;
    private int ticks;
    private int retarget;

    public GiveTask(CompanionEntity bot, String subject, int amount) {
        super(bot, Priority.COMMAND);
        this.subject = subject == null || subject.isEmpty() ? "all" : subject;
        this.amount = amount;
        this.quiet = true;    // итог сообщаем сами (с названиями предметов)
    }

    @Override public String describe() { return "несу вещи владельцу"; }

    @Override public String startMessage() { return null; }

    static boolean isGear(ItemStack s) {
        Item i = s.getItem();
        return i instanceof ToolItem || i instanceof ArmorItem || i instanceof ShieldItem || i instanceof BowItem
                || i instanceof CrossbowItem || i instanceof TridentItem || i instanceof FishingRodItem
                || s.isFood() || s.isOf(Items.TORCH) || s.isIn(ItemTags.SAPLINGS);
    }

    private Predicate<ItemStack> filter() {
        if (subject.equals("all")) return s -> !isGear(s);
        if (subject.startsWith("log_")) {
            String wid = subject.substring(4);
            return s -> {
                if (!(s.getItem() instanceof BlockItem bi)) return false;
                Block b = bi.getBlock();
                if (wid.equals("any")) { for (Catalog.Wood w : Catalog.WOODS) if (b == w.log()) return true; return false; }
                Catalog.Wood w = Catalog.wood(wid);
                return w != null && b == w.log();
            };
        }
        Catalog.Res r = Catalog.ore(subject);
        if (r != null) return s -> s.isOf(r.drop());
        return s -> false;
    }

    @Override
    protected Status run() {
        ServerPlayerEntity owner = bot.getOwner();
        if (owner == null || owner.getWorld() != bot.getWorld()) {
            result = "Владельца нет рядом — не могу передать вещи.";
            return Status.FAILED;
        }
        if (++ticks > 20 * 90) { result = "Не смог дойти до владельца."; return Status.FAILED; }
        double d = bot.distanceTo(owner);
        if (d > 3.5) {
            if (--retarget <= 0 || !bot.mover().isMoving()) {
                bot.mover().goTo(owner, 2.5);
                retarget = 20;
            }
            if (bot.mover().hasFailed()) {
                if (BotConfig.get().teleportWhenFar && bot.mover().teleportNear(owner)) return Status.RUNNING;
                result = "Не могу добраться до владельца.";
                return Status.FAILED;
            }
            return Status.RUNNING;
        }
        bot.mover().stop();
        bot.getLookControl().lookAt(owner, 30f, 30f);

        Predicate<ItemStack> f = filter();
        Map<Item, Integer> given = new LinkedHashMap<>();
        SimpleInventory inv = bot.getInventory();
        int left = amount > 0 ? amount : Integer.MAX_VALUE;
        for (int i = 0; i < inv.size() && left > 0; i++) {
            ItemStack s = inv.getStack(i);
            if (s.isEmpty() || !f.test(s)) continue;
            Item it = s.getItem();
            int n = bot.actions().dropTo(new Vec3d(owner.getX(), owner.getY(), owner.getZ()), x -> x == s, left);
            if (n > 0) { given.merge(it, n, Integer::sum); left -= n; }
        }
        if (given.isEmpty()) {
            result = "У меня нет того, что нужно отдать («" + subjectName() + "»).";
            return Status.FAILED;
        }
        bot.say(Text.literal("✔ Отдал: ").append(Txt.items(given)));
        return Status.SUCCESS;
    }

    private String subjectName() {
        if (subject.equals("all")) return "ресурсы";
        if (subject.startsWith("log_")) return "брёвна";
        Catalog.Res r = Catalog.ore(subject);
        return r == null ? subject : r.ru();
    }

    @Override protected void onStop() { bot.mover().stop(); }
}
