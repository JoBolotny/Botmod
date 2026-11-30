package com.example.companionbot.build;

import net.minecraft.util.math.Direction;

import java.util.ArrayList;
import java.util.List;

/**
 * Чертёж в локальных координатах: x — ширина, z — глубина, y — высота (y=0 — слой пола/фундамента).
 * Вход всегда на «южной» стороне (z = d-1); при постройке чертёж поворачивается к игроку.
 */
public final class Blueprint {
    public enum Role { FLOOR, WALL, ROOF, DOOR, WINDOW, TORCH, BED, CHEST }

    /** facing: для двери — наружу; для кровати — клетка «ноги», голова стоит в pos.offset(facing); для сундука — куда он «смотрит». */
    public record Cell(int x, int y, int z, Role role, Direction facing) {}

    public final String id;
    public final String ru;
    public final int w, d, wallH;
    public final List<Cell> cells = new ArrayList<>();

    public Blueprint(String id, String ru, int w, int d, int wallH) {
        this.id = id;
        this.ru = ru;
        this.w = w;
        this.d = d;
        this.wallH = wallH;
    }

    void add(int x, int y, int z, Role r) { cells.add(new Cell(x, y, z, r, Direction.SOUTH)); }

    void add(int x, int y, int z, Role r, Direction f) { cells.add(new Cell(x, y, z, r, f)); }

    void remove(int x, int y, int z) { cells.removeIf(c -> c.x() == x && c.y() == y && c.z() == z); }

    public int count(Role... roles) {
        int n = 0;
        for (Cell c : cells) for (Role r : roles) if (c.role() == r) n++;
        return n;
    }

    /** Блоков основного материала (пол + стены + крыша). */
    public int structCount() { return count(Role.FLOOR, Role.WALL, Role.ROOF); }

    public int topY() {
        int t = 0;
        for (Cell c : cells) t = Math.max(t, c.y());
        return t;
    }
}
