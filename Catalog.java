package com.example.companionbot.util;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Каталог: ресурсы (руды), породы деревьев, структуры — с шаблонами для распознавания речи. Текст нормализован: нижний регистр, ё→е. */
public final class Catalog {
    private Catalog() {}

    private static Pattern p(String regex) { return Pattern.compile("(?<![\\p{L}])(?:" + regex + ")"); }

    // ================================================================== РЕСУРСЫ

    /** tier: -1 без инструмента, 0 любая кирка, 1 каменная, 2 железная, 3 алмазная. */
    public record Res(String id, String ru, Pattern pattern, Item drop, int tier, int bestY, int minY, int maxY,
                      String dim, Set<Block> blocks) {
        public boolean matches(BlockState s) { return blocks.contains(s.getBlock()); }
    }

    public static final List<Res> RESOURCES = List.of(
            new Res("redstone", "редстоун", p("редстоун|красн\\p{L}*\\s+кам(?:ен|н)\\p{L}*|redstone"), Items.REDSTONE, 2, -58, -64, 16, "overworld",
                    Set.of(Blocks.REDSTONE_ORE, Blocks.DEEPSLATE_REDSTONE_ORE)),
            new Res("coal", "уголь", p("угл|угол|coal|charcoal"), Items.COAL, 0, 96, 0, 256, "overworld",
                    Set.of(Blocks.COAL_ORE, Blocks.DEEPSLATE_COAL_ORE)),
            new Res("iron", "железо", p("желез|iron"), Items.RAW_IRON, 1, 16, -64, 72, "overworld",
                    Set.of(Blocks.IRON_ORE, Blocks.DEEPSLATE_IRON_ORE)),
            new Res("copper", "медь", p("медь|меди|медн\\p{L}*|copper"), Items.RAW_COPPER, 1, 48, -16, 112, "overworld",
                    Set.of(Blocks.COPPER_ORE, Blocks.DEEPSLATE_COPPER_ORE)),
            new Res("gold", "золото", p("золот|gold"), Items.RAW_GOLD, 2, -16, -64, 32, "overworld",
                    Set.of(Blocks.GOLD_ORE, Blocks.DEEPSLATE_GOLD_ORE)),
            new Res("lapis", "лазурит", p("лазурит|ляпис|lapis"), Items.LAPIS_LAZULI, 1, 0, -64, 64, "overworld",
                    Set.of(Blocks.LAPIS_ORE, Blocks.DEEPSLATE_LAPIS_ORE)),
            new Res("diamond", "алмазы", p("алмаз|diamond"), Items.DIAMOND, 2, -59, -64, 16, "overworld",
                    Set.of(Blocks.DIAMOND_ORE, Blocks.DEEPSLATE_DIAMOND_ORE)),
            new Res("emerald", "изумруды", p("изумруд|emerald"), Items.EMERALD, 2, 232, -16, 320, "overworld",
                    Set.of(Blocks.EMERALD_ORE, Blocks.DEEPSLATE_EMERALD_ORE)),
            new Res("quartz", "кварц", p("кварц|quartz"), Items.QUARTZ, 0, 15, 10, 117, "nether",
                    Set.of(Blocks.NETHER_QUARTZ_ORE)),
            new Res("debris", "древние обломки", p("незерит|netherite|обломк|debris"), Items.ANCIENT_DEBRIS, 3, 15, 8, 22, "nether",
                    Set.of(Blocks.ANCIENT_DEBRIS)),
            new Res("gravel", "гравий", p("гравий|gravel"), Items.GRAVEL, -1, 64, -64, 320, "any",
                    Set.of(Blocks.GRAVEL)),
            new Res("sand", "песок", p("песок|песк|sand"), Items.SAND, -1, 64, 40, 120, "any",
                    Set.of(Blocks.SAND, Blocks.RED_SAND)),
            new Res("dirt", "земля", p("земл|dirt"), Items.DIRT, -1, 64, -64, 320, "any",
                    Set.of(Blocks.DIRT, Blocks.GRASS_BLOCK, Blocks.COARSE_DIRT)),
            new Res("stone", "камень", p("булыж|камен|камн|cobble|stone"), Items.COBBLESTONE, 0, 40, -64, 320, "any",
                    Set.of(Blocks.STONE))
    );

    public static Res findOre(String text) {
        for (Res r : RESOURCES) if (r.pattern().matcher(text).find()) return r;
        return null;
    }

    public static Res ore(String id) {
        for (Res r : RESOURCES) if (r.id().equals(id)) return r;
        return null;
    }

    // ================================================================== ДЕРЕВЬЯ

    public record Wood(String id, String ru, Pattern pattern, Block log, String saplingId) {}

    public static final List<Wood> WOODS = List.of(
            new Wood("dark_oak", "тёмный дуб", p("темн\\p{L}*\\s+дуб|dark\\s*oak"), Blocks.DARK_OAK_LOG, "dark_oak_sapling"),
            new Wood("oak", "дуб", p("дуб|oak"), Blocks.OAK_LOG, "oak_sapling"),
            new Wood("birch", "берёза", p("берез|birch"), Blocks.BIRCH_LOG, "birch_sapling"),
            new Wood("spruce", "ель", p("ель|ели|елей|елк|елов|сосн|spruce|pine"), Blocks.SPRUCE_LOG, "spruce_sapling"),
            new Wood("jungle", "тропическое дерево", p("джунгл|jungle"), Blocks.JUNGLE_LOG, "jungle_sapling"),
            new Wood("acacia", "акация", p("акаци|acacia"), Blocks.ACACIA_LOG, "acacia_sapling"),
            new Wood("mangrove", "мангровое дерево", p("мангр|mangrove"), Blocks.MANGROVE_LOG, "mangrove_propagule"),
            new Wood("cherry", "вишня", p("вишн|cherry|сакур"), Blocks.CHERRY_LOG, "cherry_sapling")
    );

    private static final Pattern ANY_WOOD = p("дерев(?!н)|дров|древес|брев|бревн|ствол|log|wood");

    /** null — порода не названа и это не «дерево вообще». Возвращает id: oak, birch... либо "any". */
    public static String findWoodId(String text) {
        for (Wood w : WOODS) if (w.pattern().matcher(text).find()) return w.id();
        if (ANY_WOOD.matcher(text).find()) return "any";
        return null;
    }

    public static Wood wood(String id) {
        for (Wood w : WOODS) if (w.id().equals(id)) return w;
        return null;
    }

    // ================================================================== СТРУКТУРЫ

    public record Struct(String id, String ru, Pattern pattern, String dim, List<String> registryIds) {}

    private static Struct s(String id, String ru, String regex, String dim, String... reg) {
        return new Struct(id, ru, p(regex), dim, List.of(reg));
    }

    public static final List<Struct> STRUCTURES = List.of(
            s("fortress", "адская крепость", "(?:незер|адск)\\p{L}*\\s+крепост|nether\\s*fortress|fortress", "nether", "fortress"),
            s("bastion", "бастион", "бастион|bastion", "nether", "bastion_remnant"),
            s("village", "деревня", "деревн|village", "overworld",
                    "village_plains", "village_desert", "village_savanna", "village_snowy", "village_taiga"),
            s("mineshaft", "заброшенная шахта", "шахт|mineshaft", "overworld", "mineshaft", "mineshaft_mesa"),
            s("ancient_city", "древний город", "древн\\p{L}*\\s+город|ancient\\s*city", "overworld", "ancient_city"),
            s("stronghold", "крепость", "крепост|stronghold", "overworld", "stronghold"),
            s("temple", "храм", "храм|пирамид|temple|pyramid", "overworld", "desert_pyramid", "jungle_pyramid"),
            s("outpost", "аванпост разбойников", "аванпост|форпост|outpost", "overworld", "pillager_outpost"),
            s("ruined_portal", "разрушенный портал", "портал|portal", "any",
                    "ruined_portal", "ruined_portal_desert", "ruined_portal_jungle", "ruined_portal_swamp",
                    "ruined_portal_mountain", "ruined_portal_ocean", "ruined_portal_nether"),
            s("mansion", "лесной особняк", "особняк|mansion", "overworld", "mansion"),
            s("monument", "океанский монумент", "монумент|monument", "overworld", "monument"),
            s("swamp_hut", "хижина ведьмы", "ведьм|swamp\\s*hut|witch", "overworld", "swamp_hut"),
            s("igloo", "иглу", "иглу|igloo", "overworld", "igloo"),
            s("ocean_ruin", "подводные руины", "подводн\\p{L}*\\s+руин|ocean\\s*ruin", "overworld", "ocean_ruin_cold", "ocean_ruin_warm"),
            s("shipwreck", "затонувший корабль", "кораблекруш|затонувш|корабл|shipwreck", "overworld", "shipwreck", "shipwreck_beached"),
            s("buried_treasure", "зарытый клад", "клад|treasure", "overworld", "buried_treasure"),
            s("trail_ruins", "руины троп", "руины\\s+троп|trail\\s*ruins", "overworld", "trail_ruins")
    );

    public static Struct findStructure(String text) {
        for (Struct st : STRUCTURES) if (st.pattern().matcher(text).find()) return st;
        return null;
    }

    public static Struct structure(String id) {
        for (Struct st : STRUCTURES) if (st.id().equals(id)) return st;
        return null;
    }

    public static List<String> allResourceNames() {
        List<String> out = new ArrayList<>();
        for (Res r : RESOURCES) out.add(r.ru());
        return out;
    }
}
