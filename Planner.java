package com.example.companionbot.command;

import com.example.companionbot.build.BuildPlanner;
import com.example.companionbot.config.BotConfig;
import com.example.companionbot.entity.CompanionEntity;
import com.example.companionbot.memory.BotMemory;
import com.example.companionbot.task.ChopTask;
import com.example.companionbot.task.FindResourceTask;
import com.example.companionbot.task.FindStructureTask;
import com.example.companionbot.task.GiveTask;
import com.example.companionbot.task.GotoTask;
import com.example.companionbot.task.GuardTask;
import com.example.companionbot.task.FollowTask;
import com.example.companionbot.task.MineTask;
import com.example.companionbot.task.Task;
import com.example.companionbot.util.Catalog;
import com.example.companionbot.util.Txt;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Планировщик: превращает намерения в цепочку простых задач и отдаёт её в очередь TaskManager.
 * «Построй дом» → проверка материалов → поиск площадки → подготовка → фундамент → стены → крыша → обстановка.
 */
public final class Planner {
    private Planner() {}

    public static void execute(CompanionEntity bot, ServerPlayerEntity sender, List<Intent> intents) {
        BotConfig cfg = BotConfig.get();

        for (Intent it : intents) {
            if (it.type == IntentType.STOP && cfg.isCommandAllowed("STOP")) {
                bot.tasks().clearAll();
                bot.tasks().setStanding(null);
                bot.setSavedMode("");
                bot.say("Остановился. Жду команд.");
                return;
            }
        }

        List<Task> plan = new ArrayList<>();
        boolean immediate = false;
        boolean gathered = false;
        String lastGather = null;
        Task standing = null;
        String standingMode = "";

        for (Intent it : intents) {
            if (!cfg.isCommandAllowed(it.type.name())) {
                bot.say("Команда " + it.type + " отключена в настройках (allowedCommands).");
                continue;
            }
            if (it.immediate) immediate = true;

            switch (it.type) {
                case HELP -> help(bot);
                case STATUS -> status(bot);
                case INVENTORY -> inventory(bot);
                case MEMORY -> memory(bot, sender, it);
                case SETTINGS -> settings(bot);

                case FOLLOW -> {
                    if ("\u0000none".equals(it.player)) {
                        bot.say("Не вижу другого игрока рядом. Назови ник: «иди за Steve».");
                        break;
                    }
                    if (it.player != null && (bot.getServer() == null || bot.getServer().getPlayerManager().getPlayer(it.player) == null)) {
                        bot.say("Игрока «" + it.player + "» нет в сети.");
                        break;
                    }
                    FollowTask ft = new FollowTask(bot, it.player);
                    standing = ft;
                    standingMode = it.player == null ? "FOLLOW" : "";
                    bot.say("Иду за " + ft.label() + ". Скажи «стоп», чтобы остановить.");
                }
                case GUARD -> {
                    standing = new GuardTask(bot);
                    standingMode = "GUARD";
                    bot.say("Охраняю " + ((GuardTask) standing).label() + ". Буду держаться рядом и атаковать врагов.");
                }
                case COME -> {
                    plan.add(GotoTask.toOwner(bot));
                    immediate = true;
                }
                case GOTO -> {
                    Task t = gotoTask(bot, sender, it);
                    if (t != null) plan.add(t);
                }
                case CHOP -> {
                    plan.add(new ChopTask(bot, it.subject.replace("log_", ""), it.amount, it.byTrees));
                    gathered = true;
                    lastGather = it.subject;
                }
                case MINE -> {
                    if (it.subject.isEmpty() || Catalog.ore(it.subject) == null) {
                        if (it.subject.startsWith("log_")) {
                            plan.add(new ChopTask(bot, it.subject.replace("log_", ""), it.amount, false));
                            gathered = true;
                            lastGather = it.subject;
                        } else {
                            bot.say("Что именно добывать? Например: «добудь 16 железа». Умею: " + String.join(", ", Catalog.allResourceNames()) + ".");
                        }
                        break;
                    }
                    plan.add(new MineTask(bot, it.subject, it.amount));
                    gathered = true;
                    lastGather = it.subject;
                }
                case FETCH -> {
                    if (it.subject.equals("all") || it.subject.isEmpty()) {
                        plan.add(new GiveTask(bot, lastGather == null ? "all" : lastGather, 0));
                    } else {
                        if (it.subject.startsWith("log_")) plan.add(new ChopTask(bot, it.subject.replace("log_", ""), it.amount, false));
                        else if (Catalog.ore(it.subject) != null) plan.add(new MineTask(bot, it.subject, it.amount));
                        plan.add(new GiveTask(bot, it.subject, it.amount));
                        gathered = true;
                        lastGather = it.subject;
                    }
                }
                case GIVE -> plan.add(new GiveTask(bot, it.subject.isEmpty() ? "all" : it.subject, it.amount));
                case FIND_RESOURCE -> {
                    if (it.subject.isEmpty()) { bot.say("Что искать? Например: «найди алмазы»."); break; }
                    plan.add(new FindResourceTask(bot, it.subject, it.goThere));
                }
                case FIND_STRUCTURE -> {
                    if (it.subject.isEmpty()) { bot.say("Какую структуру искать? Деревню, шахту, крепость, храм, аванпост, портал..."); break; }
                    plan.add(new FindStructureTask(bot, it.subject.replace("struct:", ""), it.goThere));
                }
                case BUILD -> {
                    if ("list".equals(it.action)) { BuildPlanner.listBlueprints(bot); break; }
                    List<Task> bp = BuildPlanner.plan(bot, sender, it);
                    plan.addAll(bp);
                }
                default -> { }
            }
        }

        if (standing != null) {
            bot.setSavedMode(standingMode);
            if (plan.isEmpty()) bot.tasks().clearAll();
            bot.tasks().setStanding(standing);
        }

        if (plan.isEmpty()) return;

        // единый «возврат к владельцу» в конце цепочки, если делали добычу
        boolean endsWithGive = plan.get(plan.size() - 1) instanceof GiveTask;
        if (gathered && !endsWithGive && cfg.returnAfterTask && bot.getOwner() != null) {
            Task back = GotoTask.toOwner(bot);
            back.quiet = true;
            back.runEvenIfPlanFailed = true;
            plan.add(back);
        }
        bot.tasks().submitPlan(plan, immediate);
    }

    // ------------------------------------------------------------------ GOTO

    private static Task gotoTask(CompanionEntity bot, ServerPlayerEntity sender, Intent it) {
        World w = bot.getWorld();
        if (it.x != null) {
            int y;
            if (it.y != null) y = it.y;
            else if (w.isChunkLoaded(new BlockPos(it.x, 64, it.z))) y = w.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, it.x, it.z);
            else y = bot.getBlockY();
            return GotoTask.toPos(bot, "к координатам " + it.x + " " + y + " " + it.z, new BlockPos(it.x, y, it.z));
        }
        BlockPos from = bot.getBlockPos();
        switch (it.subject) {
            case "home" -> { return GotoTask.toPos(bot, "домой", bot.getHome()); }
            case "chest" -> {
                BotMemory.Entry e = bot.memory().nearest(BotMemory.Kind.CHEST, null, from, w);
                if (e == null) { bot.say("Я не знаю ни одного сундука поблизости."); return null; }
                return GotoTask.toPos(bot, "к сундуку", e.pos);
            }
            default -> {
                if (it.subject.startsWith("struct:")) {
                    String id = it.subject.substring(7);
                    BotMemory.Entry e = bot.memory().nearest(BotMemory.Kind.STRUCTURE, id, from, w);
                    Catalog.Struct st = Catalog.structure(id);
                    String ru = st == null ? id : st.ru();
                    if (e == null) { bot.say("Я ещё не находил объект «" + ru + "». Сначала скажи: «найди " + ru + "»."); return null; }
                    return GotoTask.toPos(bot, "к объекту «" + ru + "»", e.pos);
                }
                String name = it.name.isEmpty() ? it.subject.replace("place:", "") : it.name;
                if (!name.isEmpty()) {
                    BotMemory.Entry e = bot.memory().nearest(BotMemory.Kind.PLACE, name, from, w);
                    if (e != null) return GotoTask.toPos(bot, "к метке «" + e.name + "»", e.pos);
                    ServerPlayerEntity pl = bot.getServer() == null ? null : bot.getServer().getPlayerManager().getPlayer(name);
                    if (pl != null && pl.getWorld() == w) return GotoTask.toPos(bot, "к игроку " + pl.getGameProfile().getName(), pl.getBlockPos());
                }
                bot.say("Куда идти? Назови координаты («иди на 100 64 -200»), «домой» или имя метки.");
                return null;
            }
        }
    }

    // ------------------------------------------------------------------ мгновенные ответы

    private static void help(CompanionEntity bot) {
        bot.say("Понимаю обычную речь (можно начинать с «" + bot.getBotName() + ",» или «!»). Примеры:");
        bot.say("• Деревья: «сруби 20 блоков дуба», «срубить 3 дерева», «нарубай берёзу»");
        bot.say("• Движение: «следуй за мной», «иди за Steve», «ко мне», «иди домой», «иди на 100 64 -200», «защищай меня»");
        bot.say("• Руда: «добудь 32 железа», «найди алмазы», «принеси уголь», «отдай всё»");
        bot.say("• Структуры: «найди деревню / шахту / крепость / храм / аванпост / портал»");
        bot.say("• Дом: «построй небольшой деревянный дом», «построй убежище», «чертежи»");
        bot.say("• Прочее: «статус», «инвентарь», «что запомнил», «запомни это место как База», «стоп»");
        bot.say("Shift+ПКМ по мне — открыть мой инвентарь. Команды: /bot help");
    }

    private static void status(CompanionEntity bot) {
        bot.say(bot.survival().statusLine());
        BlockPos p = bot.getBlockPos();
        bot.say("Я нахожусь в точке " + Txt.pos(p) + ", владелец: " + (bot.getOwnerName().isEmpty() ? "не назначен" : bot.getOwnerName()) + ".");
    }

    private static void inventory(CompanionEntity bot) {
        Map<Item, Integer> m = new LinkedHashMap<>();
        for (int i = 0; i < bot.getInventory().size(); i++) {
            ItemStack s = bot.getInventory().getStack(i);
            if (!s.isEmpty()) m.merge(s.getItem(), s.getCount(), Integer::sum);
        }
        ItemStack hand = bot.getMainHandStack();
        if (!hand.isEmpty()) m.merge(hand.getItem(), hand.getCount(), Integer::sum);
        if (m.isEmpty()) { bot.say("Мой инвентарь пуст."); return; }
        bot.say(net.minecraft.text.Text.literal("🎒 ").append(Txt.items(m)));
    }

    private static void settings(CompanionEntity bot) {
        BotConfig c = BotConfig.get();
        bot.say("Настройки: имя «" + c.botName + "», владелец «" + (c.ownerName.isEmpty() ? "кто призвал" : c.ownerName)
                + "», дистанция следования " + c.followDistance + ", самостоятельность " + c.autonomy + "/3.");
        bot.say("Добываю: " + String.join(", ", c.allowedResources) + ". Изменить: /bot config set <ключ> <значение> или файл config/companionbot.json");
    }

    private static void memory(CompanionEntity bot, ServerPlayerEntity sender, Intent it) {
        World w = bot.getWorld();
        BlockPos from = bot.getBlockPos();
        switch (it.action) {
            case "remember" -> {
                BlockPos p = sender != null ? sender.getBlockPos() : from;
                bot.memory().remember(BotMemory.Kind.PLACE, it.name, p, w);
                bot.say("Запомнил место «" + it.name + "»: " + Txt.where(from, p));
            }
            case "forget" -> {
                boolean ok = !it.name.isEmpty() && (bot.memory().forget(BotMemory.Kind.PLACE, it.name)
                        || bot.memory().forget(BotMemory.Kind.STRUCTURE, it.name));
                bot.say(ok ? "Забыл «" + it.name + "»." : "Не нашёл метку «" + it.name + "».");
            }
            default -> {
                int lines = 0;
                for (BotMemory.Kind k : new BotMemory.Kind[]{BotMemory.Kind.STRUCTURE, BotMemory.Kind.PLACE, BotMemory.Kind.ORE,
                        BotMemory.Kind.TREE, BotMemory.Kind.CHEST, BotMemory.Kind.BUILD, BotMemory.Kind.SAFE, BotMemory.Kind.DEATH}) {
                    List<BotMemory.Entry> list = new ArrayList<>(bot.memory().list(k));
                    list.removeIf(e -> !e.dim.equals(BotMemory.dimOf(w)));
                    if (list.isEmpty()) continue;
                    list.sort(Comparator.comparingDouble(e -> e.pos.getSquaredDistance(from)));
                    StringBuilder sb = new StringBuilder(k.title).append(" (").append(list.size()).append("): ");
                    for (int i = 0; i < Math.min(3, list.size()); i++) {
                        BotMemory.Entry e = list.get(i);
                        if (i > 0) sb.append("; ");
                        sb.append(e.name).append(" ").append(Txt.where(from, e.pos));
                    }
                    bot.say(sb.toString());
                    lines++;
                }
                if (lines == 0) bot.say("Пока ничего не запомнил. Поручи что-нибудь найти или скажи «запомни это место как База».");
            }
        }
    }
}
