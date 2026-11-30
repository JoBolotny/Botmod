package com.example.companionbot.command;

/** Распознанное намерение игрока. subject: id ресурса (coal, iron...), «log_oak»/«log_any», «struct:village», «home», «place:имя»... */
public class Intent {
    public final IntentType type;
    public String subject = "";
    public int amount;
    public boolean byTrees;
    public String player;            // имя игрока для FOLLOW / GIVE (null — владелец)
    public Integer x, y, z;          // координаты для GOTO
    public String size = "";         // S / M / L
    public String material = "";     // wood / stone
    public String action = "";       // MEMORY: list|remember|forget; BUILD: list
    public String name = "";         // имя метки
    public boolean immediate;        // «срочно», «сначала» — сбросить очередь
    public boolean goThere;          // «найди и отведи меня»
    public String raw = "";

    public Intent(IntentType type) { this.type = type; }

    @Override
    public String toString() { return type + (subject.isEmpty() ? "" : "(" + subject + ")") + (amount > 0 ? "×" + amount : ""); }
}
