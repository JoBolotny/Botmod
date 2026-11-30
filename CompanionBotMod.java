package com.example.companionbot;

import com.example.companionbot.command.BotCommands;
import com.example.companionbot.command.ChatCommandListener;
import com.example.companionbot.config.BotConfig;
import com.example.companionbot.entity.BotRegistry;
import com.example.companionbot.entity.CompanionEntity;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Точка входа мода (общая часть: клиент + сервер). */
public class CompanionBotMod implements ModInitializer {
    public static final String MOD_ID = "companionbot";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        BotConfig.load();
        ModEntities.register();
        BotCommands.register();
        ChatCommandListener.register();

        ServerEntityEvents.ENTITY_LOAD.register((entity, world) -> {
            if (entity instanceof CompanionEntity bot) {
                BotRegistry.add(bot);
                bot.onLoadedIntoWorld();
            }
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, world) -> {
            if (entity instanceof CompanionEntity bot) {
                BotRegistry.remove(bot);
            }
        });
        LOGGER.info("Companion Bot загружен. Команды: пишите в чат «Бот, ...» или «!...», либо /bot help");
    }
}
