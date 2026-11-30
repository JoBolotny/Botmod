package com.example.companionbot.command;

import com.example.companionbot.config.BotConfig;
import com.example.companionbot.entity.BotRegistry;
import com.example.companionbot.entity.CompanionEntity;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.minecraft.server.network.ServerPlayerEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Слушает обычный чат: если пишет владелец бота — разбирает фразу и отдаёт Planner'у. */
public final class ChatCommandListener {
    private ChatCommandListener() {}

    public static void register() {
        ServerMessageEvents.CHAT_MESSAGE.register((message, sender, params) -> {
            String text = message.getSignedContent();
            if (text == null || text.isBlank() || sender.getServer() == null) return;
            sender.getServer().execute(() -> handle(sender, text));
        });
    }

    private static String norm(String s) { return s.toLowerCase(Locale.ROOT).replace('ё', 'е'); }

    private static boolean startsWithWord(String low, String word) {
        if (word.isEmpty() || !low.startsWith(word)) return false;
        return low.length() == word.length() || !Character.isLetterOrDigit(low.charAt(word.length()));
    }

    public static List<CompanionEntity> botsOf(ServerPlayerEntity p) {
        List<CompanionEntity> bots = new ArrayList<>();
        for (CompanionEntity b : BotRegistry.all()) if (b.isAlive() && b.isOwnedBy(p)) bots.add(b);
        return bots;
    }

    /** Обработка сообщения из чата (определяет адресата по имени/префиксу). */
    public static void handle(ServerPlayerEntity sender, String text) {
        BotConfig cfg = BotConfig.get();
        List<CompanionEntity> bots = botsOf(sender);
        if (bots.isEmpty()) return;

        String trimmed = text.trim();
        String low = norm(trimmed);
        CompanionEntity target = null;
        String body = trimmed;
        boolean prefixed = false;

        for (CompanionEntity b : bots) {
            String n = norm(b.getBotName());
            if (startsWithWord(low, n)) { target = b; body = trimmed.substring(n.length()); prefixed = true; break; }
        }
        if (!prefixed) {
            for (String pre : cfg.extraPrefixes) {
                String pl = norm(pre);
                boolean ok = pl.equals("!") ? low.startsWith("!") : startsWithWord(low, pl);
                if (ok) { target = bots.get(0); body = trimmed.substring(pl.length()); prefixed = true; break; }
            }
        }
        if (!prefixed) {
            if (cfg.requirePrefix) return;
            target = bots.get(0);
        }
        run(target, sender, body, prefixed);
    }

    /** Выполнить текст команды для конкретного бота. prefixed — обращались ли к боту явно (тогда отвечаем и на непонятное). */
    public static void run(CompanionEntity bot, ServerPlayerEntity sender, String body, boolean prefixed) {
        body = body.replaceFirst("^[\\s,:;!\\-—]+", "");
        if (body.isBlank()) {
            if (prefixed) bot.say("Слушаю! Напиши «помощь», чтобы увидеть, что я умею.");
            return;
        }
        IntentParser.Result r;
        try {
            r = IntentParser.parse(body, sender);
        } catch (RuntimeException e) {
            com.example.companionbot.CompanionBotMod.LOGGER.error("Ошибка разбора команды: " + body, e);
            if (prefixed) bot.say("Не смог разобрать команду (ошибка записана в лог).");
            return;
        }
        if (r.intents.isEmpty()) {
            if (prefixed) bot.say("Не понял команду. Напиши «помощь».");
            return;
        }
        if (!r.unknown.isEmpty() && prefixed) {
            bot.say("Часть фразы я не понял: «" + String.join("», «", r.unknown) + "». Выполняю остальное.");
        }
        try {
            Planner.execute(bot, sender, r.intents);
        } catch (RuntimeException e) {
            com.example.companionbot.CompanionBotMod.LOGGER.error("Ошибка выполнения команды: " + body, e);
            bot.say("Не смог выполнить команду: внутренняя ошибка (подробности в логе).");
        }
    }
}
