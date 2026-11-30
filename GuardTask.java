package com.example.companionbot.task;

import com.example.companionbot.entity.CompanionEntity;

/** Охрана: следует за владельцем, а модуль безопасности реагирует на угрозы вокруг владельца активнее (радиус 16, бой до последнего разумного предела). */
public class GuardTask extends FollowTask {
    public GuardTask(CompanionEntity bot) { super(bot, null); }

    @Override public String describe() { return "охраняю " + label(); }

    @Override public String startMessage() { return "Охраняю " + label() + ". Иду рядом и атакую всех, кто приблизится."; }
}
