package com.example.companionbot;

import com.example.companionbot.entity.CompanionEntity;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroups;
import net.minecraft.item.SpawnEggItem;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;

public final class ModEntities {
    private ModEntities() {}

    public static final EntityType<CompanionEntity> COMPANION = Registry.register(
            Registries.ENTITY_TYPE,
            new Identifier(CompanionBotMod.MOD_ID, "companion"),
            EntityType.Builder.create(CompanionEntity::new, SpawnGroup.CREATURE)
                    .setDimensions(0.6f, 1.8f)
                    .build("companion"));

    public static final Item COMPANION_SPAWN_EGG = Registry.register(
            Registries.ITEM,
            new Identifier(CompanionBotMod.MOD_ID, "companion_spawn_egg"),
            new SpawnEggItem(COMPANION, 0x2F6FBF, 0xF0BE3C, new Item.Settings()));

    public static void register() {
        FabricDefaultAttributeRegistry.register(COMPANION, CompanionEntity.createCompanionAttributes());
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.SPAWN_EGGS).register(entries -> entries.add(COMPANION_SPAWN_EGG));
    }
}
