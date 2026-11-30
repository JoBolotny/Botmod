package com.example.companionbot.util;

import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

import java.util.Map;

/** Помощники для текста. Названия предметов отправляются как translatable — клиент покажет их на своём языке. */
public final class Txt {
    private Txt() {}

    public static Text item(Item i) { return Text.translatable(i.getTranslationKey()); }

    public static Text block(Block b) { return Text.translatable(b.getTranslationKey()); }

    public static MutableText items(Map<Item, Integer> m) {
        MutableText out = Text.empty();
        boolean first = true;
        for (Map.Entry<Item, Integer> e : m.entrySet()) {
            if (!first) out.append(", ");
            first = false;
            out.append("×" + e.getValue() + " ").append(item(e.getKey()));
        }
        return out;
    }

    public static String pos(BlockPos p) { return p.getX() + " " + p.getY() + " " + p.getZ(); }

    /** Направление от from к to словами (+X восток, +Z юг). */
    public static String dir(BlockPos from, BlockPos to) {
        double ang = Math.toDegrees(Math.atan2(to.getZ() - from.getZ(), to.getX() - from.getX()));
        String[] n = {"восток", "юго-восток", "юг", "юго-запад", "запад", "северо-запад", "север", "северо-восток"};
        int idx = (int) Math.round(((ang + 360.0) % 360.0) / 45.0) % 8;
        return n[idx];
    }

    public static int dist(BlockPos a, BlockPos b) {
        double dx = a.getX() - b.getX(), dz = a.getZ() - b.getZ();
        return (int) Math.round(Math.sqrt(dx * dx + dz * dz));
    }

    public static String where(BlockPos from, BlockPos to) {
        return "(" + pos(to) + "), " + dist(from, to) + " бл. на " + dir(from, to);
    }
}
