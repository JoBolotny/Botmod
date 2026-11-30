package com.example.companionbot.build;

import net.minecraft.util.math.Direction;

import java.util.List;

/** Готовые варианты построек: убежище, хижина (S), дом (M), большой дом (L). */
public final class Blueprints {
    private Blueprints() {}

    private static Blueprint make(String id, String ru, int w, int d, int wallH, boolean pyramid,
                                  int doorX, int[][] windows, int windowY) {
        Blueprint b = new Blueprint(id, ru, w, d, wallH);
        for (int x = 0; x < w; x++) for (int z = 0; z < d; z++) b.add(x, 0, z, Blueprint.Role.FLOOR);
        for (int y = 1; y <= wallH; y++) {
            for (int x = 0; x < w; x++) {
                for (int z = 0; z < d; z++) {
                    if (x == 0 || x == w - 1 || z == 0 || z == d - 1) b.add(x, y, z, Blueprint.Role.WALL);
                }
            }
        }
        int ry = wallH + 1;
        for (int x = 0; x < w; x++) for (int z = 0; z < d; z++) b.add(x, ry, z, Blueprint.Role.ROOF);
        if (pyramid) {
            for (int k = 1; w - 2 * k >= 1 && d - 2 * k >= 1; k++) {
                for (int x = k; x <= w - 1 - k; x++) {
                    for (int z = k; z <= d - 1 - k; z++) {
                        if (x == k || x == w - 1 - k || z == k || z == d - 1 - k) b.add(x, ry + k, z, Blueprint.Role.ROOF);
                    }
                }
            }
        }
        // дверь (2 клетки высотой) в южной стене
        b.remove(doorX, 1, d - 1);
        b.remove(doorX, 2, d - 1);
        b.add(doorX, 1, d - 1, Blueprint.Role.DOOR, Direction.SOUTH);
        for (int[] wnd : windows) {
            b.remove(wnd[0], windowY, wnd[1]);
            b.add(wnd[0], windowY, wnd[1], Blueprint.Role.WINDOW);
        }
        return b;
    }

    public static Blueprint shelter() {
        Blueprint b = make("shelter", "убежище 4×4", 4, 4, 2, false, 1, new int[][]{}, 2);
        b.add(2, 1, 1, Blueprint.Role.TORCH);
        return b;
    }

    public static Blueprint cabin() {
        Blueprint b = make("cabin", "хижина 5×5", 5, 5, 3, false, 2, new int[][]{{0, 2}, {4, 2}, {2, 0}}, 2);
        b.add(1, 1, 2, Blueprint.Role.BED, Direction.NORTH);      // ноги (1,1,2), голова (1,1,1)
        b.add(3, 1, 1, Blueprint.Role.CHEST, Direction.SOUTH);
        b.add(1, 1, 3, Blueprint.Role.TORCH);
        b.add(3, 1, 3, Blueprint.Role.TORCH);
        return b;
    }

    public static Blueprint house() {
        Blueprint b = make("house", "дом 7×7", 7, 7, 3, true, 3,
                new int[][]{{0, 2}, {0, 4}, {6, 2}, {6, 4}, {3, 0}, {1, 6}, {5, 6}}, 2);
        b.add(1, 1, 2, Blueprint.Role.BED, Direction.NORTH);
        b.add(5, 1, 1, Blueprint.Role.CHEST, Direction.SOUTH);
        b.add(1, 1, 5, Blueprint.Role.TORCH);
        b.add(5, 1, 5, Blueprint.Role.TORCH);
        b.add(3, 1, 1, Blueprint.Role.TORCH);
        return b;
    }

    public static Blueprint lodge() {
        Blueprint b = make("lodge", "большой дом 9×7", 9, 7, 4, true, 4,
                new int[][]{{0, 2}, {0, 4}, {8, 2}, {8, 4}, {2, 0}, {4, 0}, {6, 0}, {2, 6}, {6, 6}}, 2);
        b.add(1, 1, 2, Blueprint.Role.BED, Direction.NORTH);
        b.add(2, 1, 2, Blueprint.Role.BED, Direction.NORTH);
        b.add(7, 1, 1, Blueprint.Role.CHEST, Direction.SOUTH);
        b.add(6, 1, 1, Blueprint.Role.CHEST, Direction.SOUTH);
        b.add(1, 1, 5, Blueprint.Role.TORCH);
        b.add(7, 1, 5, Blueprint.Role.TORCH);
        b.add(4, 1, 1, Blueprint.Role.TORCH);
        b.add(4, 1, 3, Blueprint.Role.TORCH);
        return b;
    }

    public static List<Blueprint> all() { return List.of(shelter(), cabin(), house(), lodge()); }

    public static Blueprint byId(String id) {
        return switch (id) {
            case "shelter" -> shelter();
            case "cabin" -> cabin();
            case "lodge" -> lodge();
            default -> house();
        };
    }
}
