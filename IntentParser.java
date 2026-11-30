package com.example.companionbot.command;

import com.example.companionbot.util.Catalog;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Модуль понимания речи (правила + словари): превращает обычный текст в список намерений.
 * Понимает русский и английский, числа цифрами и словами («двадцать пять», «два стака»),
 * цепочки «сруби 20 дубов и принеси мне», продолжения вроде «железо и уголь».
 */
public final class IntentParser {
    private IntentParser() {}

    public static final class Result {
        public final List<Intent> intents = new ArrayList<>();
        public final List<String> unknown = new ArrayList<>();
    }

    private static final Pattern SPLIT = Pattern.compile(
            "\\s*[,;]\\s*|\\s+(?:и потом|а потом|и затем|а затем|потом|затем|после этого|and then|then|и|and)\\s+");

    private static final Map<String, Integer> NUM = new HashMap<>();

    static {
        String[] words = {
                "ноль=0", "один=1", "одна=1", "одну=1", "одно=1", "одного=1", "два=2", "две=2", "двух=2", "три=3", "трех=3",
                "четыре=4", "четырех=4", "пять=5", "пяти=5", "шесть=6", "шести=6", "семь=7", "семи=7", "восемь=8", "восьми=8",
                "девять=9", "девяти=9", "десять=10", "десяти=10", "одиннадцать=11", "двенадцать=12", "тринадцать=13",
                "четырнадцать=14", "пятнадцать=15", "шестнадцать=16", "семнадцать=17", "восемнадцать=18", "девятнадцать=19",
                "двадцать=20", "тридцать=30", "сорок=40", "пятьдесят=50", "шестьдесят=60", "семьдесят=70", "восемьдесят=80",
                "девяносто=90", "сто=100", "двести=200", "триста=300", "четыреста=400", "пятьсот=500",
                "пару=2", "пара=2", "несколько=5", "десяток=10", "дюжину=12",
                "one=1", "two=2", "three=3", "four=4", "five=5", "six=6", "seven=7", "eight=8", "nine=9", "ten=10",
                "twenty=20", "thirty=30", "forty=40", "fifty=50", "hundred=100"
        };
        for (String w : words) {
            String[] kv = w.split("=");
            NUM.put(kv[0], Integer.parseInt(kv[1]));
        }
    }

    // ================================================================== вход

    public static Result parse(String raw, ServerPlayerEntity sender) {
        Result res = new Result();
        String lower = raw.toLowerCase(Locale.ROOT).replace('ё', 'е');
        Matcher m = SPLIT.matcher(lower);
        List<String> segs = new ArrayList<>();
        List<String> rawSegs = new ArrayList<>();
        int last = 0;
        while (m.find()) {
            segs.add(lower.substring(last, m.start()));
            rawSegs.add(raw.substring(last, m.start()));
            last = m.end();
        }
        segs.add(lower.substring(last));
        rawSegs.add(raw.substring(last));

        Intent prev = null;
        for (int i = 0; i < segs.size(); i++) {
            String seg = segs.get(i);
            if (seg.isBlank()) continue;
            String padded = " " + seg.trim() + " ";
            if (prev != null && prev.type == IntentType.BUILD
                    && has(padded, "кроват", "сундук", "факел", "окн", "двер", "освещ", "bed", "chest", "torch")
                    && !has(padded, "постро", "строй", "build")) {
                continue;   // уточнение к постройке: кровать/сундук/освещение уже есть в чертеже
            }
            Intent it = parseSegment(seg, rawSegs.get(i), prev, sender);
            if (it != null && it.type == IntentType.GOTO && prev != null
                    && (prev.type == IntentType.FIND_STRUCTURE || prev.type == IntentType.FIND_RESOURCE)
                    && it.x == null && (it.subject.isEmpty() || isPronoun(it.name))) {
                prev.goThere = true;
                continue;
            }
            if (it == null) {
                res.unknown.add(rawSegs.get(i).trim());
            } else {
                res.intents.add(it);
                prev = it;
            }
        }
        return res;
    }

    // ================================================================== сегмент

    private static boolean isPronoun(String w) {
        return w != null && (w.equals("ней") || w.equals("нему") || w.equals("нее") || w.equals("туда") || w.equals("нем")
                || w.equals("ним") || w.equals("этому") || w.equals("этой") || w.equals("ним") || w.equals("there") || w.equals("it"));
    }

    private static boolean has(String t, String... stems) {
        for (String s : stems) if (t.contains(" " + s)) return true;
        return false;
    }

    private static Intent parseSegment(String seg, String rawSeg, Intent prev, ServerPlayerEntity sender) {
        String t = " " + seg.replaceAll("[!?.:\"'«»()\\[\\]]", " ").replaceAll("\\s+", " ").trim() + " ";
        if (t.trim().isEmpty()) return null;

        String woodId = Catalog.findWoodId(t);
        Catalog.Res ore = Catalog.findOre(t);
        Catalog.Struct struct = Catalog.findStructure(t);
        IntentType type = detect(t, prev, woodId, ore, struct);
        if (type == IntentType.UNKNOWN) return null;

        Intent it = new Intent(type);
        it.raw = rawSeg.trim();
        it.immediate = has(t, "сейчас", "немедленно", "срочно", "сначала", "сразу", "now", "urgent", "asap");
        int amount = extractAmount(t);

        switch (type) {
            case CHOP -> {
                it.subject = "log_" + (woodId == null ? "any" : woodId);
                it.amount = amount;
                it.byTrees = amount > 0 && has(t, "дерев", "ствол", "tree") && !has(t, "блок", "брев", "бревн", "log", "шт");
            }
            case MINE, FIND_RESOURCE, FETCH, GIVE -> {
                if (ore != null) it.subject = ore.id();
                else if (woodId != null) it.subject = "log_" + woodId;
                else if (type == IntentType.GIVE || type == IntentType.FETCH) it.subject = "all";
                it.amount = amount;
                if (type == IntentType.GIVE || type == IntentType.FETCH) {
                    if (has(t, "все", "всё", "добыч", "ресурс", "вещи", "all", "everything", "лут")) it.subject = "all";
                    it.player = null;
                }
            }
            case FIND_STRUCTURE -> {
                it.subject = struct == null ? "" : "struct:" + struct.id();
                it.goThere = has(t, "отведи", "веди", "проведи", "сходи", "иди туда", "отправ", "lead", "take me");
            }
            case FOLLOW -> it.player = followTarget(t, rawSeg, sender);
            case GOTO -> fillGoto(it, t);
            case BUILD -> fillBuild(it, t, amount);
            case MEMORY -> fillMemory(it, t, rawSeg);
            default -> { }
        }
        return it;
    }

    private static IntentType detect(String t, Intent prev, String woodId, Catalog.Res ore, Catalog.Struct struct) {
        if (has(t, "стоп", "стой", "останов", "прекрат", "хватит", "отмен", "cancel", "stop", "замри")) return IntentType.STOP;
        if (has(t, "помощь", "помощи", "help", "команды", "что умеешь", "что ты умеешь", "что можешь", "справка")) return IntentType.HELP;
        if (has(t, "статус", "как дела", "как ты", "здоровь", "что делаешь", "чем занят", "status", "сколько жизн", "голоден")) return IntentType.STATUS;
        if (has(t, "инвентар", "рюкзак", "сумк", "что у тебя есть", "что у тебя в", "inventory", "покажи вещи", "что несешь", "что нашел")) return IntentType.INVENTORY;
        if (has(t, "запомни", "забудь", "память", "запомнил", "метки", "remember", "forget", "memory")) return IntentType.MEMORY;
        if (has(t, "настройк", "settings", "config")) return IntentType.SETTINGS;
        if (has(t, "чертеж", "какие дом", "варианты домов", "blueprints", "что можешь построить", "что построишь")) return IntentType.BUILD;
        if (has(t, "ко мне", "подойди", "иди сюда", "сюда иди", "come here", "come to me", "вернись", "возвращайся", "иди ко мне")) return IntentType.COME;
        if (has(t, "следуй", "следов", "иди за", "идем за", "пойдем за", "пошли за", "иди со мной", "идем со мной",
                "пойдем со мной", "за мной", "follow", "сопровожд", "топай за")) return IntentType.FOLLOW;
        if (has(t, "защищ", "охран", "прикро", "оборон", "береги", "guard", "defend", "protect")) return IntentType.GUARD;
        if (has(t, "постро", "строй", "возвед", "сооруд", "build") || (has(t, "сделай", "поставь") && has(t, "дом", "убежищ", "хижин", "house")))
            return IntentType.BUILD;
        if (has(t, "найд", "найти", "поищ", "ищи", "искать", "где ", "locate", "find", "search", "разведай", "исследуй", "разыщи")) {
            if (struct != null) return IntentType.FIND_STRUCTURE;
            if (ore != null || woodId != null) return IntentType.FIND_RESOURCE;
            return IntentType.UNKNOWN;
        }
        if (has(t, "принес", "принеси", "притащ", "достань", "доставь", "bring", "fetch")) return IntentType.FETCH;
        if (has(t, "отдай", "отдать", "выдай", "выложи", "выкинь", "give", "drop", "дай ")) return IntentType.GIVE;
        boolean gatherVerb = has(t, "добуд", "добыв", "добыч", "накопа", "копа", "выкопа", "раскопа", "майни", "mine", "dig",
                "собер", "собир", "gather", "collect", "шахтер", "нарежь", "get ");
        if (has(t, "руби", "рубить", "сруб", "нарубай", "нарубить", "вырубай", "наруби", "chop", "лесоруб", "дров")
                || (woodId != null && ore == null && gatherVerb)) return IntentType.CHOP;
        if (gatherVerb) return IntentType.MINE;
        if (has(t, "иди", "идти", "отправ", "дойди", "пойди", "go to", "goto", "топай")) return IntentType.GOTO;
        // сегмент без глагола: «…и уголь» — продолжение предыдущей команды
        if (prev != null && (ore != null || woodId != null)
                && (prev.type == IntentType.MINE || prev.type == IntentType.CHOP
                || prev.type == IntentType.FIND_RESOURCE || prev.type == IntentType.FETCH)) {
            if (prev.type == IntentType.CHOP && ore != null) return IntentType.MINE;
            if (prev.type == IntentType.MINE && woodId != null && ore == null) return IntentType.CHOP;
            return prev.type;
        }
        return IntentType.UNKNOWN;
    }

    // ================================================================== числа

    static int extractAmount(String t) {
        String[] tok = t.trim().split("\\s+");
        int total = 0;
        boolean inNumber = false;
        for (String raw : tok) {
            String w = raw.replaceAll("^x|x$", "");
            Integer v = null;
            if (w.matches("\\d{1,5}")) v = Integer.parseInt(w);
            else if (NUM.containsKey(w)) v = NUM.get(w);
            else if (w.startsWith("стак")) {
                total = inNumber ? total * 64 : 64;
                inNumber = true;
                continue;
            }
            if (v != null) {
                total = inNumber ? total + v : v;
                inNumber = true;
            } else if (inNumber) {
                break;
            }
        }
        return Math.min(total, 2304);
    }

    // ================================================================== параметры по типам

    private static String followTarget(String t, String rawSeg, ServerPlayerEntity sender) {
        Matcher m = Pattern.compile("(?<![\\p{L}\\p{N}_])(?:за|follow)\\s+(\\S+)").matcher(t.trim());
        if (!m.find()) return null;
        String w = m.group(1);
        if (w.equals("мной") || w.equals("мною") || w.equals("меня") || w.equals("me") || w.equals("нами")) return null;
        if (w.startsWith("эт") || w.startsWith("тем") || w.startsWith("тот") || w.equals("ним") || w.equals("ней")
                || w.equals("ними") || w.equals("him") || w.equals("her") || w.equals("them") || w.equals("игроком")) {
            String looked = lookedAtPlayer(sender);
            return looked == null ? "\u0000none" : looked;
        }
        // имя с исходным регистром
        Matcher rm = Pattern.compile("(?i)(?<![\\p{L}\\p{N}_])(?:за|follow)\\s+(\\S+)").matcher(rawSeg);
        if (rm.find()) return rm.group(1).replaceAll("[^\\p{L}\\p{N}_]", "");
        return w;
    }

    static String lookedAtPlayer(ServerPlayerEntity sender) {
        if (sender == null || sender.getServer() == null) return null;
        Vec3d eye = sender.getEyePos();
        Vec3d look = sender.getRotationVec(1.0f);
        ServerPlayerEntity best = null;
        double bestDot = 0.85;
        ServerPlayerEntity nearest = null;
        double nearestD = 40;
        for (ServerPlayerEntity p : sender.getServer().getPlayerManager().getPlayerList()) {
            if (p == sender || p.getWorld() != sender.getWorld()) continue;
            Vec3d to = p.getEyePos().subtract(eye);
            double len = to.length();
            if (len < 0.5 || len > 40) continue;
            if (len < nearestD) { nearestD = len; nearest = p; }
            double dot = look.dotProduct(to.multiply(1.0 / len));
            if (dot > bestDot) { bestDot = dot; best = p; }
        }
        ServerPlayerEntity pick = best != null ? best : nearest;
        return pick == null ? null : pick.getGameProfile().getName();
    }

    private static void fillGoto(Intent it, String t) {
        Matcher m3 = Pattern.compile("(-?\\d+)[\\s,]+(-?\\d+)[\\s,]+(-?\\d+)").matcher(t);
        if (m3.find()) {
            it.x = Integer.parseInt(m3.group(1));
            it.y = Integer.parseInt(m3.group(2));
            it.z = Integer.parseInt(m3.group(3));
            return;
        }
        Matcher m2 = Pattern.compile("(-?\\d+)[\\s,]+(-?\\d+)").matcher(t);
        if (m2.find()) {
            it.x = Integer.parseInt(m2.group(1));
            it.z = Integer.parseInt(m2.group(2));
            return;
        }
        Catalog.Struct st = Catalog.findStructure(t);
        if (has(t, "домой", "дом ", "дому", "базу", "базе", "базы", "home", "base")) it.subject = "home";
        else if (st != null) it.subject = "struct:" + st.id();
        else if (has(t, "сундук", "chest")) it.subject = "chest";
        else {
            Matcher pm = Pattern.compile("(?<![\\p{L}\\p{N}_])(?:к|на|в|to)\\s+(\\S+)").matcher(t.trim());
            if (pm.find()) { it.subject = "place:" + pm.group(1); it.name = pm.group(1); }
        }
    }

    private static void fillBuild(Intent it, String t, int amount) {
        if (has(t, "чертеж", "какие дом", "варианты домов", "blueprints", "что можешь построить", "что построишь")) {
            it.action = "list";
            return;
        }
        String size = "";
        if (has(t, "маленьк", "небольш", "крошечн", "компактн", "small", "tiny")) size = "S";
        else if (has(t, "средн", "medium")) size = "M";
        else if (has(t, "больш", "просторн", "огромн", "large", "big")) size = "L";
        it.size = size;
        if (has(t, "камен", "булыж", "stone", "cobble", "кирпич")) it.material = "stone";
        else if (has(t, "дерев", "wood", "брев")) it.material = "wood";

        String id;
        if (has(t, "убежищ", "бункер", "shelter")) id = "shelter";
        else if (has(t, "хижин", "сарай", "cabin", "hut")) id = "cabin";
        else if (has(t, "коттедж", "lodge", "особняк")) id = "lodge";
        else id = switch (size) { case "S" -> "cabin"; case "L" -> "lodge"; default -> "house"; };
        it.subject = id;
    }

    private static void fillMemory(Intent it, String t, String rawSeg) {
        Matcher rm = Pattern.compile("(?iu)(?:как|called|as)\\s+(.+)$").matcher(rawSeg.trim());
        if (has(t, "запомни", "remember")) {
            it.action = "remember";
            it.name = rm.find() ? rm.group(1).trim() : "метка";
        } else if (has(t, "забудь", "forget")) {
            it.action = "forget";
            Matcher fm = Pattern.compile("(?iu)(?:забудь|forget)\\s+(.+)$").matcher(rawSeg.trim());
            it.name = fm.find() ? fm.group(1).trim() : "";
        } else {
            it.action = "list";
        }
    }
}
