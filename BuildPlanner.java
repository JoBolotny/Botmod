package com.example.companionbot.build;

import com.example.companionbot.command.Intent;
import com.example.companionbot.entity.CompanionEntity;
import com.example.companionbot.task.Task;
import net.minecraft.server.network.ServerPlayerEntity;

import java.util.ArrayList;
import java.util.List;

/**
 * Превращает «построй дом» в цепочку простых шагов:
 * проверка материалов → поиск площадки → подготовка (расчистка/подсыпка) → фундамент и пол → стены → крыша → обстановка.
 */
public final class BuildPlanner {
    private BuildPlanner() {}

    public static List<Task> plan(CompanionEntity bot, ServerPlayerEntity sender, Intent it) {
        Blueprint bp = Blueprints.byId(it.subject.isEmpty() ? "house" : it.subject);
        boolean userMat = !it.material.isEmpty();
        BuildSession.Mat mat = "stone".equals(it.material) ? BuildSession.Mat.STONE : BuildSession.Mat.WOOD;
        BuildSession s = new BuildSession(bp, mat, userMat);

        List<Task> plan = new ArrayList<>();
        plan.add(new CheckMaterialsTask(bot, s, false));
        plan.add(new FindSiteTask(bot, s));
        plan.add(new BuildWorkTask(bot, s, "Подготовка площадки", BuildWorkTask.Mode.PREPARE, false));
        plan.add(new BuildWorkTask(bot, s, "Фундамент и пол", BuildWorkTask.Mode.PLACE, false, Blueprint.Role.FLOOR));
        plan.add(new BuildWorkTask(bot, s, "Стены", BuildWorkTask.Mode.PLACE, false, Blueprint.Role.WALL));
        plan.add(new BuildWorkTask(bot, s, "Крыша", BuildWorkTask.Mode.PLACE, false, Blueprint.Role.ROOF));
        plan.add(new BuildWorkTask(bot, s, "Дверь, окна и обстановка", BuildWorkTask.Mode.PLACE, true,
                Blueprint.Role.DOOR, Blueprint.Role.WINDOW, Blueprint.Role.TORCH, Blueprint.Role.BED, Blueprint.Role.CHEST));
        return plan;
    }

    public static void listBlueprints(CompanionEntity bot) {
        bot.say("Умею строить по чертежам (материал — дерево или камень):");
        for (Blueprint b : Blueprints.all()) {
            StringBuilder sb = new StringBuilder("• ").append(b.ru).append(" — ≈").append(b.structCount()).append(" блоков; дверь");
            int win = b.count(Blueprint.Role.WINDOW);
            if (win > 0) sb.append(", окна ×").append(win);
            if (b.count(Blueprint.Role.BED) > 0) sb.append(", кровать ×").append(b.count(Blueprint.Role.BED));
            if (b.count(Blueprint.Role.CHEST) > 0) sb.append(", сундук ×").append(b.count(Blueprint.Role.CHEST));
            if (b.count(Blueprint.Role.TORCH) > 0) sb.append(", факелы ×").append(b.count(Blueprint.Role.TORCH));
            bot.say(sb.toString());
        }
        bot.say("Примеры: «построй убежище», «построй небольшой деревянный дом», «построй большой каменный дом». "
                + "Доски из брёвен, дверь, сундук и факелы я скрафчу сам; кровать и стекло нужно дать мне.");
    }
}
