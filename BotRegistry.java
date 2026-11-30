package com.example.companionbot.entity;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Список загруженных ботов (нужен чтобы чат-команды находили своего бота). */
public final class BotRegistry {
    private BotRegistry() {}

    private static final Set<CompanionEntity> BOTS = ConcurrentHashMap.newKeySet();

    public static void add(CompanionEntity bot) { BOTS.add(bot); }

    public static void remove(CompanionEntity bot) { BOTS.remove(bot); }

    public static List<CompanionEntity> ownedBy(UUID owner) {
        List<CompanionEntity> list = new ArrayList<>();
        for (CompanionEntity b : BOTS) {
            if (b.isAlive() && owner.equals(b.getOwnerUuid())) list.add(b);
        }
        return list;
    }

    public static List<CompanionEntity> all() { return new ArrayList<>(BOTS); }
}
