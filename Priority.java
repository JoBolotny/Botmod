package com.example.companionbot.task;

/** Приоритеты: защита > следование > текущая команда > добыча > исследование. */
public enum Priority {
    IDLE(0), EXPLORE(20), RESOURCE(40), COMMAND(60), FOLLOW(80), DEFENSE(100);

    public final int level;

    Priority(int level) { this.level = level; }
}
