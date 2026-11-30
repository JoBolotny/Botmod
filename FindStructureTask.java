package com.example.companionbot.task;

import com.example.companionbot.config.BotConfig;
import com.example.companionbot.entity.CompanionEntity;
import com.example.companionbot.memory.BotMemory;
import com.example.companionbot.util.Catalog;
import com.example.companionbot.util.Txt;
import com.mojang.datafixers.util.Pair;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.entry.RegistryEntryList;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;
import net.minecraft.world.gen.structure.Structure;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Поиск структур (деревня, шахта, крепость, храм, аванпост, портал...). Поиск идёт ступенями по радиусу,
 * по одной ступени за тик, чтобы не вешать сервер. Координаты запоминаются в памяти бота.
 */
public class FindStructureTask extends Task {
    private final String structId;
    private final boolean goThere;
    private int step;

    public FindStructureTask(CompanionEntity bot, String structId, boolean goThere) {
        super(bot, Priority.COMMAND);
        this.structId = structId;
        this.goThere = goThere;
    }

    private String ruName() {
        Catalog.Struct st = Catalog.structure(structId);
        return st == null ? structId : st.ru();
    }

    @Override public String describe() { return "ищу «" + ruName() + "»"; }

    @Override
    protected Status run() {
        Catalog.Struct st = Catalog.structure(structId);
        if (st == null) { result = "Не знаю такой структуры: " + structId + "."; return Status.FAILED; }
        if (!(bot.getWorld() instanceof ServerWorld world)) return Status.FAILED;
        BotConfig cfg = BotConfig.get();
        BlockPos here = bot.getBlockPos();

        String dim = world.getRegistryKey() == World.NETHER ? "nether" : world.getRegistryKey() == World.OVERWORLD ? "overworld" : "end";
        if (!st.dim().equals("any") && !st.dim().equals(dim)) {
            result = "«" + st.ru() + "» встречается в " + (st.dim().equals("nether") ? "Незере" : "Верхнем мире") + ", а я сейчас в другом измерении.";
            return Status.FAILED;
        }
        if (step == 0) {
            BotMemory.Entry known = bot.memory().nearest(BotMemory.Kind.STRUCTURE, structId, here, world);
            if (known != null) {
                result = "Я уже знаю: «" + st.ru() + "» " + Txt.where(here, known.pos) + ".";
                return finish(known.pos, world);
            }
            bot.say("Ищу «" + st.ru() + "»…");
        }
        int[] radii = {16, 48, Math.max(64, cfg.structureSearchRadiusChunks)};
        if (step >= radii.length) {
            result = "«" + st.ru() + "» в радиусе " + (radii[radii.length - 1] * 16) + " блоков не нашёл. Попробуй переместиться и спросить снова.";
            return Status.FAILED;
        }
        int radius = radii[step++];
        if (step == radii.length) bot.say("Расширяю поиск до ~" + (radius * 16) + " блоков, это займёт пару секунд…");

        Pair<BlockPos, RegistryEntry<Structure>> found = locate(world, st, radius);
        if (found == null) return Status.RUNNING;
        BlockPos p = found.getFirst();
        int y = world.isChunkLoaded(p.getX() >> 4, p.getZ() >> 4)
                ? world.getTopY(Heightmap.Type.WORLD_SURFACE, p.getX(), p.getZ()) : here.getY();
        BlockPos pos = new BlockPos(p.getX(), y, p.getZ());
        bot.memory().remember(BotMemory.Kind.STRUCTURE, structId, pos, world);
        result = "Нашёл «" + st.ru() + "»: " + Txt.where(here, pos) + ". Координаты запомнил — скажи «иди к " + st.ru() + "».";
        return finish(pos, world);
    }

    private Status finish(BlockPos pos, ServerWorld world) {
        if (goThere) {
            int d = Txt.dist(bot.getBlockPos(), pos);
            if (d > BotConfig.get().structureMaxDistance) {
                result += " Слишком далеко, чтобы идти пешком (" + d + " бл.).";
            } else {
                bot.tasks().enqueueNext(GotoTask.toPos(bot, "к объекту «" + ruName() + "»", pos));
            }
        }
        return Status.SUCCESS;
    }

    private Pair<BlockPos, RegistryEntry<Structure>> locate(ServerWorld world, Catalog.Struct st, int chunkRadius) {
        Registry<Structure> reg = world.getRegistryManager().get(RegistryKeys.STRUCTURE);
        List<RegistryEntry<Structure>> entries = new ArrayList<>();
        for (String rid : st.registryIds()) {
            Optional<RegistryEntry.Reference<Structure>> e = reg.getEntry(RegistryKey.of(RegistryKeys.STRUCTURE, new Identifier("minecraft", rid)));
            e.ifPresent(entries::add);
        }
        if (entries.isEmpty()) return null;
        RegistryEntryList<Structure> list = RegistryEntryList.of(entries);
        return world.getChunkManager().getChunkGenerator().locateStructure(world, list, bot.getBlockPos(), chunkRadius, false);
    }
}
