package com.example.companionbot.command;

import com.example.companionbot.ModEntities;
import com.example.companionbot.config.BotConfig;
import com.example.companionbot.entity.CompanionEntity;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.command.CommandSource;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;

import java.util.List;

/** Команды /bot ... (дублируют чат и управляют настройками). */
public final class BotCommands {
    private BotCommands() {}

    private static final SuggestionProvider<ServerCommandSource> KEYS =
            (ctx, builder) -> CommandSource.suggestMatching(BotConfig.keys(), builder);

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(CommandManager.literal("bot")
                        .then(CommandManager.literal("spawn").executes(ctx -> spawn(ctx.getSource())))
                        .then(CommandManager.literal("dismiss").executes(ctx -> dismiss(ctx.getSource())))
                        .then(CommandManager.literal("help").executes(ctx -> say(ctx.getSource(), "помощь")))
                        .then(CommandManager.literal("status").executes(ctx -> say(ctx.getSource(), "статус")))
                        .then(CommandManager.literal("stop").executes(ctx -> say(ctx.getSource(), "стоп")))
                        .then(CommandManager.literal("do")
                                .then(CommandManager.argument("text", StringArgumentType.greedyString())
                                        .executes(ctx -> say(ctx.getSource(), StringArgumentType.getString(ctx, "text")))))
                        .then(CommandManager.literal("name")
                                .then(CommandManager.argument("name", StringArgumentType.greedyString())
                                        .executes(ctx -> rename(ctx.getSource(), StringArgumentType.getString(ctx, "name")))))
                        .then(CommandManager.literal("config")
                                .requires(src -> src.hasPermissionLevel(2) || src.getServer().isSingleplayer())
                                .then(CommandManager.literal("list").executes(ctx -> cfgList(ctx.getSource())))
                                .then(CommandManager.literal("reload").executes(ctx -> cfgReload(ctx.getSource())))
                                .then(CommandManager.literal("get")
                                        .then(CommandManager.argument("key", StringArgumentType.word()).suggests(KEYS)
                                                .executes(ctx -> cfgGet(ctx, StringArgumentType.getString(ctx, "key")))))
                                .then(CommandManager.literal("set")
                                        .then(CommandManager.argument("key", StringArgumentType.word()).suggests(KEYS)
                                                .then(CommandManager.argument("value", StringArgumentType.greedyString())
                                                        .executes(ctx -> cfgSet(ctx, StringArgumentType.getString(ctx, "key"),
                                                                StringArgumentType.getString(ctx, "value")))))))));
    }

    private static int spawn(ServerCommandSource src) throws CommandSyntaxException {
        ServerPlayerEntity p = src.getPlayerOrThrow();
        List<CompanionEntity> mine = ChatCommandListener.botsOf(p);
        if (!mine.isEmpty()) {
            mine.get(0).mover().teleportNear(p);
            src.sendFeedback(() -> Text.literal("У тебя уже есть бот — позвал его к себе."), false);
            return 1;
        }
        ServerWorld world = p.getServerWorld();
        CompanionEntity bot = ModEntities.COMPANION.create(world);
        if (bot == null) return 0;
        bot.refreshPositionAndAngles(p.getX() + 1.5, p.getY(), p.getZ() + 1.5, p.getYaw() + 180f, 0f);
        bot.setOwner(p);
        bot.applyConfigName();
        bot.setHome(p.getBlockPos());
        world.spawnEntity(bot);
        bot.say("Привет, " + p.getGameProfile().getName() + "! Я бот-компаньон. Напиши «помощь», чтобы узнать, что я умею.");
        return 1;
    }

    private static int dismiss(ServerCommandSource src) throws CommandSyntaxException {
        ServerPlayerEntity p = src.getPlayerOrThrow();
        List<CompanionEntity> mine = ChatCommandListener.botsOf(p);
        if (mine.isEmpty()) {
            src.sendFeedback(() -> Text.literal("У тебя нет бота."), false);
            return 0;
        }
        for (CompanionEntity b : mine) b.dismiss();
        src.sendFeedback(() -> Text.literal("Бот отпущен, его вещи выпали на землю."), false);
        return 1;
    }

    private static int say(ServerCommandSource src, String text) throws CommandSyntaxException {
        ServerPlayerEntity p = src.getPlayerOrThrow();
        List<CompanionEntity> mine = ChatCommandListener.botsOf(p);
        if (mine.isEmpty()) {
            src.sendFeedback(() -> Text.literal("У тебя нет бота. Призови: /bot spawn или яйцом призыва."), false);
            return 0;
        }
        ChatCommandListener.run(mine.get(0), p, text, true);
        return 1;
    }

    private static int rename(ServerCommandSource src, String name) throws CommandSyntaxException {
        ServerPlayerEntity p = src.getPlayerOrThrow();
        List<CompanionEntity> mine = ChatCommandListener.botsOf(p);
        if (mine.isEmpty()) {
            src.sendFeedback(() -> Text.literal("У тебя нет бота."), false);
            return 0;
        }
        String n = name.trim();
        if (n.isEmpty() || n.length() > 24) {
            src.sendFeedback(() -> Text.literal("Имя должно быть от 1 до 24 символов."), false);
            return 0;
        }
        for (CompanionEntity b : mine) {
            b.setCustomName(Text.literal(n));
            b.setCustomNameVisible(true);
        }
        src.sendFeedback(() -> Text.literal("Теперь бота зовут «" + n + "». Обращайся: «" + n + ", ...»"), false);
        return 1;
    }

    private static int cfgList(ServerCommandSource src) {
        BotConfig c = BotConfig.get();
        StringBuilder sb = new StringBuilder("Настройки Companion Bot:");
        for (String k : BotConfig.keys()) {
            try { sb.append("\n ").append(k).append(" = ").append(c.getValue(k)); } catch (ReflectiveOperationException ignored) { }
        }
        String out = sb.toString();
        src.sendFeedback(() -> Text.literal(out), false);
        return 1;
    }

    private static int cfgReload(ServerCommandSource src) {
        BotConfig.load();
        src.sendFeedback(() -> Text.literal("Настройки перечитаны из config/companionbot.json"), true);
        return 1;
    }

    private static int cfgGet(CommandContext<ServerCommandSource> ctx, String key) {
        try {
            String v = BotConfig.get().getValue(key);
            ctx.getSource().sendFeedback(() -> Text.literal(key + " = " + v), false);
            return 1;
        } catch (ReflectiveOperationException e) {
            ctx.getSource().sendError(Text.literal("Нет такой настройки: " + key));
            return 0;
        }
    }

    private static int cfgSet(CommandContext<ServerCommandSource> ctx, String key, String value) {
        try {
            BotConfig.get().setValue(key, value);
            String v = BotConfig.get().getValue(key);
            ctx.getSource().sendFeedback(() -> Text.literal(key + " = " + v), true);
            return 1;
        } catch (NoSuchFieldException e) {
            ctx.getSource().sendError(Text.literal("Нет такой настройки: " + key + " (список: /bot config list)"));
        } catch (Exception e) {
            ctx.getSource().sendError(Text.literal("Не удалось применить значение: " + e.getMessage()));
        }
        return 0;
    }
}
