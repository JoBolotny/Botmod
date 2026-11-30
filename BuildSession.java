package com.example.companionbot.build;

import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Общее состояние одной стройки: чертёж, материал, выбранная площадка и список клеток в мире. */
public final class BuildSession {
    public enum Mat { WOOD("деревянный"), STONE("каменный");
        public final String ru;
        Mat(String ru) { this.ru = ru; }
    }

    public record Placed(BlockPos pos, Blueprint.Role role, Direction facing) {}

    public final Blueprint bp;
    public Mat mat;
    public final boolean matChosenByUser;

    /** Мировая позиция угла с минимальными x,z на уровне слоя пола (y — высота слоя пола). */
    public BlockPos origin;
    public int rot;
    public BlockPos center;
    public final List<Placed> placements = new ArrayList<>();
    public final List<BlockPos> fill = new ArrayList<>();
    public final List<BlockPos> clear = new ArrayList<>();
    public int placedCount, skippedCount;
    public boolean noBed, noWindows, noTorches, noChest, noDoor;

    public BuildSession(Blueprint bp, Mat mat, boolean matChosenByUser) {
        this.bp = bp;
        this.mat = mat;
        this.matChosenByUser = matChosenByUser;
    }

    public int footW() { return rot % 2 == 0 ? bp.w : bp.d; }

    public int footD() { return rot % 2 == 0 ? bp.d : bp.w; }

    public BlockPos toWorld(int lx, int ly, int lz) {
        int x, z;
        switch (rot) {
            case 1 -> { x = bp.d - 1 - lz; z = lx; }
            case 2 -> { x = bp.w - 1 - lx; z = bp.d - 1 - lz; }
            case 3 -> { x = lz; z = bp.w - 1 - lx; }
            default -> { x = lx; z = lz; }
        }
        return origin.add(x, ly, z);
    }

    public Direction rotate(Direction f) {
        Direction r = f;
        for (int i = 0; i < rot; i++) r = r.rotateYClockwise();
        return r;
    }

    /** Составляет итоговый список клеток в мире (после выбора площадки). */
    public void computePlacements() {
        placements.clear();
        for (Blueprint.Cell c : bp.cells) {
            placements.add(new Placed(toWorld(c.x(), c.y(), c.z()), c.role(), rotate(c.facing())));
        }
        placements.sort(Comparator.<Placed>comparingInt(p -> p.pos().getY())
                .thenComparingInt(p -> p.pos().getZ()).thenComparingInt(p -> p.pos().getX()));
        center = origin.add(footW() / 2, 1, footD() / 2);
    }

    public List<Placed> byRole(Blueprint.Role... roles) {
        List<Placed> out = new ArrayList<>();
        for (Placed p : placements) for (Blueprint.Role r : roles) if (p.role() == r) out.add(p);
        return out;
    }
}
