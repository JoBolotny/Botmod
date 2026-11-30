package com.example.companionbot.task;

import com.example.companionbot.entity.CompanionEntity;

/** Базовая задача бота. Выполняется по тикам; результат проверяется самой задачей. */
public abstract class Task {
    public enum Status { RUNNING, SUCCESS, PARTIAL, FAILED }

    protected final CompanionEntity bot;
    public final Priority priority;
    public int planId;
    /** Выполнять, даже если предыдущий шаг плана провалился (например «вернуться к игроку»). */
    public boolean runEvenIfPlanFailed;
    /** Промежуточный шаг плана: не пишет в чат о старте и успехе (ошибки всё равно сообщаются). */
    public boolean quiet;
    protected String result = "";
    private boolean started;

    protected Task(CompanionEntity bot, Priority priority) {
        this.bot = bot;
        this.priority = priority;
    }

    /** Краткое описание для статуса. */
    public abstract String describe();

    /** Сообщение при старте (null — молчим). */
    public String startMessage() { return "Приступаю: " + describe(); }

    protected void onStart() {}

    protected abstract Status run();

    /** Очистка при паузе/отмене/завершении. */
    protected void onStop() {}

    protected void onResume() {}

    public final Status tick() {
        if (!started) { started = true; onStart(); }
        return run();
    }

    public void pause() { onStop(); }

    public void resume() { onResume(); }

    public void cancel() { onStop(); }

    public String result() { return result; }

    /** Служебные задачи (следование, защита, отступление) не отчитываются о завершении. */
    public boolean reportsResult() { return priority.level <= Priority.COMMAND.level && priority != Priority.IDLE; }
}
