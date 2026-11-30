package com.example.companionbot.task;

import com.example.companionbot.CompanionBotMod;
import com.example.companionbot.config.BotConfig;
import com.example.companionbot.entity.CompanionEntity;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Единая очередь задач бота.
 * current — выполняемая задача; suspended — вытесненные защитой; queue — ожидающие команды (FIFO);
 * standing — «постоянный приказ» (следовать/охранять), который работает, когда делать больше нечего.
 */
public class TaskManager {
    private final CompanionEntity bot;
    private Task current;
    private boolean currentIsStanding;
    private final ArrayDeque<Task> suspended = new ArrayDeque<>();
    private final List<Task> queue = new ArrayList<>();
    private Task standing;
    private int planCounter;

    public TaskManager(CompanionEntity bot) { this.bot = bot; }

    public void tick() {
        if (bot.isEating()) return;
        if (current != null && currentIsStanding && !queue.isEmpty()) {
            current.pause();
            current = null;
            currentIsStanding = false;
        }
        if (current == null) pickNext();
        if (current == null) return;

        Task.Status st;
        try {
            st = current.tick();
        } catch (Exception e) {
            CompanionBotMod.LOGGER.error("Ошибка в задаче " + current.describe(), e);
            st = Task.Status.FAILED;
        }
        if (st == Task.Status.RUNNING) return;

        Task done = current;
        boolean wasStanding = currentIsStanding;
        done.cancel();
        current = null;
        currentIsStanding = false;
        if (wasStanding) {
            if (standing == done) standing = null;
            if (st == Task.Status.FAILED) {
                String r = done.result();
                bot.say("✖ " + (r.isEmpty() ? "Режим «" + done.describe() + "» остановлен." : r));
            }
        } else {
            report(done, st);
        }
        if (st == Task.Status.FAILED) dropFollowers(done);
    }

    private void report(Task t, Task.Status st) {
        if (!t.reportsResult()) return;
        String r = t.result();
        switch (st) {
            case SUCCESS -> { if (!t.quiet) bot.say("✔ " + (r.isEmpty() ? "Готово: " + t.describe() : r)); }
            case PARTIAL -> bot.say("◐ Выполнено частично. " + r);
            case FAILED -> bot.say("✖ Не получилось: " + (r.isEmpty() ? t.describe() : r));
            default -> { }
        }
    }

    private void dropFollowers(Task failed) {
        if (failed.planId == 0) return;
        Iterator<Task> it = queue.iterator();
        while (it.hasNext()) {
            Task t = it.next();
            if (t.planId == failed.planId && !t.runEvenIfPlanFailed) it.remove();
        }
    }

    private void pickNext() {
        if (!suspended.isEmpty()) {
            current = suspended.pop();
            currentIsStanding = false;
            current.resume();
            return;
        }
        if (!queue.isEmpty()) {
            current = queue.remove(0);
            currentIsStanding = false;
            String m = current.quiet ? null : current.startMessage();
            if (m != null && BotConfig.get().verbose) bot.say(m);
            return;
        }
        if (standing != null) {
            current = standing;
            currentIsStanding = true;
            standing.resume();
        }
    }

    /** Добавить план (цепочку шагов). immediate — сбросить текущее и очередь. */
    public void submitPlan(List<Task> plan, boolean immediate) {
        if (plan.isEmpty()) return;
        int pid = ++planCounter;
        for (Task t : plan) t.planId = pid;
        BotConfig cfg = BotConfig.get();
        boolean busy = current != null && !currentIsStanding;
        if (immediate || !cfg.queueCommandsByDefault) {
            clearAll();
        } else if (busy || !queue.isEmpty()) {
            if (queue.size() + plan.size() > cfg.maxQueueSize) {
                bot.say("Очередь переполнена (макс. " + cfg.maxQueueSize + "). Команда отклонена.");
                return;
            }
            bot.say("Принял. Поставил в очередь (позиция " + (queue.size() + 1) + ").");
        }
        queue.addAll(plan);
    }

    /** Поставить задачу первой в очередь без сообщения (продолжение текущей цепочки). */
    public void enqueueNext(Task t) {
        queue.add(0, t);
    }

    /** Вытеснить текущую задачу срочной (защита). */
    public void interrupt(Task reflex) {
        if (current != null) {
            if (current.priority.level >= reflex.priority.level && !currentIsStanding) return;
            current.pause();
            if (!currentIsStanding) suspended.push(current);
        }
        current = reflex;
        currentIsStanding = false;
    }

    public boolean isDefending() { return current != null && current.priority == Priority.DEFENSE; }

    /** Остановить всё: текущую задачу, очередь, отложенные. Постоянный приказ остаётся. */
    public void clearAll() {
        if (current != null) current.cancel();
        current = null;
        currentIsStanding = false;
        for (Task t : suspended) t.cancel();
        suspended.clear();
        queue.clear();
        bot.mover().stop();
        bot.actions().cancelBreak();
    }

    public void setStanding(Task t) {
        if (standing != null && standing != t) standing.cancel();
        if (currentIsStanding && current != null) {
            current.cancel();
            current = null;
            currentIsStanding = false;
        }
        standing = t;
    }

    public Task standing() { return standing; }

    public Task current() { return current; }

    public int queueSize() { return queue.size(); }

    public String describe() {
        StringBuilder sb = new StringBuilder();
        if (current != null) sb.append(currentIsStanding ? "режим: " : "сейчас: ").append(current.describe());
        else sb.append("свободен");
        if (!queue.isEmpty()) {
            sb.append("; в очереди: ");
            for (int i = 0; i < queue.size() && i < 4; i++) {
                if (i > 0) sb.append(" → ");
                sb.append(queue.get(i).describe());
            }
            if (queue.size() > 4) sb.append(" (+").append(queue.size() - 4).append(")");
        }
        return sb.toString();
    }
}
