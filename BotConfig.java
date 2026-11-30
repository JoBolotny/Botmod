package com.example.companionbot.config;

import com.example.companionbot.CompanionBotMod;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Настройки бота. Файл: config/companionbot.json
 * Перечитать без перезапуска: /bot config reload
 */
public class BotConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static BotConfig instance = new BotConfig();

    public static BotConfig get() { return instance; }

    // ---- Идентичность ----
    /** Имя бота по умолчанию (над головой и префикс в чате). */
    public String botName = "Бот";
    /** Ник владельца. Пусто = владелец тот, кто призвал бота. */
    public String ownerName = "";

    // ---- Чат ----
    /** true: команда должна начинаться с имени бота или одного из префиксов. */
    public boolean requirePrefix = false;
    public List<String> extraPrefixes = new ArrayList<>(List.of("!", "бот", "bot"));
    /** Бот пишет всем игрокам (true) или только владельцу (false). */
    public boolean broadcastChat = false;
    /** Сообщать о начале и ходе задач. */
    public boolean verbose = true;

    // ---- Разрешённые команды (имена намерений) ----
    public List<String> allowedCommands = new ArrayList<>(List.of(
            "CHOP", "FOLLOW", "COME", "GOTO", "MINE", "FIND_RESOURCE", "FIND_STRUCTURE",
            "BUILD", "FETCH", "GIVE", "GUARD", "STOP", "STATUS", "INVENTORY", "MEMORY",
            "SETTINGS", "HELP"));

    // ---- Следование ----
    public double followDistance = 3.0;
    public double teleportDistance = 48.0;
    public boolean teleportWhenFar = true;

    // ---- Самостоятельность: 0 пассивный, 1 низкая, 2 обычная, 3 высокая ----
    public int autonomy = 2;
    /** true: новая команда во время работы встаёт в очередь; false: заменяет текущую. */
    public boolean queueCommandsByDefault = true;
    public int maxQueueSize = 12;

    // ---- Добыча ----
    public List<String> allowedResources = new ArrayList<>(List.of(
            "coal", "iron", "copper", "gold", "redstone", "lapis", "diamond", "emerald",
            "quartz", "debris", "stone"));
    public int scanRadius = 24;
    /** true: бот "видит" руду в загруженных блоках; false: только руду, открытую воздуху. */
    public boolean oreXray = true;
    public int maxTunnelSearchBlocks = 160;
    public boolean placeTorches = true;
    public boolean breakNonNaturalBlocks = false;
    public double breakSpeedMultiplier = 1.0;
    public int defaultAmount = 16;
    public int defaultChopAmount = 8;
    public int minFreeSlots = 1;
    public boolean craftAnywhere = true;

    // ---- Структуры ----
    public int structureSearchRadiusChunks = 64;

    // ---- Движение / мир ----
    /** Множитель скорости бота. */
    public double moveSpeed = 1.0;
    /** Радиус «тикета» чанков вокруг бота (2..5); иначе вдали от игрока бот «замирает». */
    public int chunkLoadRadius = 3;
    public boolean returnAfterTask = true;
    public boolean replantSaplings = true;
    public int structureMaxDistance = 1500;

    // ---- Выживание ----
    public int lowHealthPercent = 40;
    public int eatBelowFood = 14;
    public int hungerIntervalTicks = 1200;

    // ---------------------------------------------------------------

    public boolean isCommandAllowed(String intentName) {
        for (String s : allowedCommands) if (s.equalsIgnoreCase(intentName)) return true;
        return false;
    }

    public boolean isResourceAllowed(String id) {
        for (String s : allowedResources) if (s.equalsIgnoreCase(id)) return true;
        return false;
    }

    public void clamp() {
        autonomy = Math.max(0, Math.min(3, autonomy));
        followDistance = Math.max(1.5, Math.min(16.0, followDistance));
        scanRadius = Math.max(8, Math.min(48, scanRadius));
        maxQueueSize = Math.max(1, Math.min(50, maxQueueSize));
        lowHealthPercent = Math.max(10, Math.min(90, lowHealthPercent));
        chunkLoadRadius = Math.max(2, Math.min(5, chunkLoadRadius));
        moveSpeed = Math.max(0.5, Math.min(2.0, moveSpeed));
        if (botName == null || botName.isBlank()) botName = "Бот";
        if (ownerName == null) ownerName = "";
        ownerName = ownerName.trim().toLowerCase(Locale.ROOT).isEmpty() ? "" : ownerName.trim();
    }

    // ---- Настройка командой /bot config ----

    public static java.util.List<String> keys() {
        java.util.List<String> out = new ArrayList<>();
        for (java.lang.reflect.Field f : BotConfig.class.getFields()) {
            if (!java.lang.reflect.Modifier.isStatic(f.getModifiers())) out.add(f.getName());
        }
        return out;
    }

    public String getValue(String key) throws ReflectiveOperationException {
        return String.valueOf(BotConfig.class.getField(key).get(this));
    }

    /** Меняет поле по имени (int/double/boolean/String/список через запятую), сохраняет файл. */
    public void setValue(String key, String value) throws ReflectiveOperationException {
        java.lang.reflect.Field f = BotConfig.class.getField(key);
        Class<?> t = f.getType();
        String v = value.trim();
        if (t == int.class) f.setInt(this, Integer.parseInt(v));
        else if (t == double.class) f.setDouble(this, Double.parseDouble(v.replace(',', '.')));
        else if (t == boolean.class) f.setBoolean(this, v.equalsIgnoreCase("true") || v.equals("1") || v.equalsIgnoreCase("да") || v.equalsIgnoreCase("on"));
        else if (t == String.class) f.set(this, v);
        else if (List.class.isAssignableFrom(t)) {
            List<String> l = new ArrayList<>();
            for (String s : v.split("[,;]")) if (!s.isBlank()) l.add(s.trim());
            f.set(this, l);
        } else throw new IllegalArgumentException("Тип не поддерживается: " + t.getSimpleName());
        clamp();
        save();
    }

    private static Path path() {
        return FabricLoader.getInstance().getConfigDir().resolve("companionbot.json");
    }

    public static void load() {
        Path p = path();
        try {
            if (Files.exists(p)) {
                String json = Files.readString(p, StandardCharsets.UTF_8);
                BotConfig loaded = GSON.fromJson(json, BotConfig.class);
                if (loaded != null) instance = loaded;
            }
        } catch (Exception e) {
            CompanionBotMod.LOGGER.error("Не удалось прочитать companionbot.json, используются значения по умолчанию", e);
            instance = new BotConfig();
        }
        instance.clamp();
        save();
    }

    public static void save() {
        try {
            Files.createDirectories(path().getParent());
            Files.writeString(path(), GSON.toJson(instance), StandardCharsets.UTF_8);
        } catch (IOException e) {
            CompanionBotMod.LOGGER.error("Не удалось сохранить companionbot.json", e);
        }
    }
}
