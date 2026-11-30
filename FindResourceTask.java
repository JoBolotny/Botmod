package com.example.companionbot.task;

import com.example.companionbot.config.BotConfig;
import com.example.companionbot.entity.CompanionEntity;
import com.example.companionbot.memory.BotMemory;
import com.example.companionbot.util.BlockUtil;
import com.example.companionbot.util.Catalog;
import com.example.companionbot.util.LoadedView;
import com.example.companionbot.util.Scan;
import com.example.companionbot.util.Txt;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;

/** Разведка: найти ближайшие залежи руды (с учётом глубины) или дерево, запомнить и сообщить координаты. */
public class FindResourceTask extends Task {
    private final String subject;
    private final boolean goThere;

    public FindResourceTask(CompanionEntity bot, String subject, boolean goThere) {
        super(bot, Priority.COMMAND);
        this.subject = subject;
        this.goThere = goThere;
    }

    private String ruName() {
        if (subject.startsWith("log_")) {
            Catalog.Wood w = Catalog.wood(subject.substring(4));
            return w == null ? "дерево" : w.ru();
        }
        Catalog.Res r = Catalog.ore(subject);
        return r == null ? subject : r.ru();
    }

    @Override public String describe() { return "ищу «" + ruName() + "»"; }

    @Override
    protected Status run() {
        return subject.startsWith("log_") ? findTree() : findOre();
    }

    private Status findOre() {
        Catalog.Res res = Catalog.ore(subject);
        if (res == null) { result = "Не знаю ресурс «" + subject + "»."; return Status.FAILED; }
        World w = bot.getWorld();
        BotConfig cfg = BotConfig.get();
        BlockPos c = bot.getBlockPos();
        if (res.dim().equals("overworld") && w.getRegistryKey() != World.OVERWORLD) {
            result = "«" + res.ru() + "» встречается в Верхнем мире, а я не там.";
            return Status.FAILED;
        }
        if (res.dim().equals("nether") && w.getRegistryKey() != World.NETHER) {
            result = "«" + res.ru() + "» встречается в Незере, а я не там.";
            return Status.FAILED;
        }
        int r = Math.min(48, Math.max(cfg.scanRadius, 40));
        List<BlockPos> list = Scan.findAll(w, c, r, Math.max(w.getBottomY(), res.minY()),
                Math.min(w.getTopY() - 1, res.maxY()), res::matches, 800);
        LoadedView v = new LoadedView(w);
        List<BlockPos> ok = new ArrayList<>();
        for (BlockPos p : list) {
            if (!cfg.oreXray && !hasOpenFace(v, p)) continue;
            ok.add(p);
        }
        if (ok.isEmpty()) {
            result = "«" + res.ru() + "» в радиусе " + r + " блоков (в загруженной области) не нашёл. Чаще всего встречается на глубине Y≈"
                    + res.bestY() + " (" + res.minY() + ".." + res.maxY() + "). Скажи «добудь " + res.ru() + "» — я прокопаюсь туда.";
            return Status.FAILED;
        }
        BlockPos nearest = ok.get(0);
        int cluster = 0;
        for (BlockPos p : ok) if (p.getSquaredDistance(nearest) <= 49) cluster++;
        int remembered = 0;
        List<BlockPos> shown = new ArrayList<>();
        for (BlockPos p : ok) {
            boolean far = true;
            for (BlockPos s : shown) if (s.getSquaredDistance(p) < 100) { far = false; break; }
            if (!far) continue;
            shown.add(p);
            bot.memory().remember(BotMemory.Kind.ORE, res.id(), p, w);
            if (++remembered >= 3) break;
        }
        result = "Нашёл «" + res.ru() + "»: " + Txt.where(c, nearest) + ", глубина Y=" + nearest.getY()
                + (cluster > 1 ? ", рядом ещё ~" + (cluster - 1) + " блоков" : "")
                + (shown.size() > 1 ? ". Всего запомнил залежей: " + shown.size() : "")
                + ". Скажи «добудь " + res.ru() + "», чтобы я это добыл.";
        return Status.SUCCESS;
    }

    private boolean hasOpenFace(LoadedView v, BlockPos p) {
        for (Direction d : Direction.values()) {
            BlockPos n = p.offset(d);
            BlockState s = v.get(n);
            if (!BlockUtil.hasFluid(s) && BlockUtil.isPassable(v.world, n, s)) return true;
        }
        return false;
    }

    private Status findTree() {
        World w = bot.getWorld();
        BlockPos c = bot.getBlockPos();
        String wid = subject.substring(4);
        int r = Math.min(48, Math.max(BotConfig.get().scanRadius, 32));
        List<BlockPos> logs = Scan.findAll(w, c, r, c.getY() - 15, c.getY() + 30, s -> {
            if (wid.equals("any")) {
                for (Catalog.Wood cw : Catalog.WOODS) if (s.isOf(cw.log())) return true;
                return false;
            }
            Catalog.Wood cw = Catalog.wood(wid);
            return cw != null && s.isOf(cw.log());
        }, 300);
        if (logs.isEmpty()) {
            result = "Деревьев («" + ruName() + "») в радиусе " + r + " блоков не вижу.";
            return Status.FAILED;
        }
        BlockPos nearest = logs.get(0);
        bot.memory().remember(BotMemory.Kind.TREE, wid, nearest, w);
        result = "Ближайшее дерево («" + ruName() + "»): " + Txt.where(c, nearest) + ".";
        return Status.SUCCESS;
    }
}
