package com.kleber.mod;

import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.Identifier;

public class ModEntities {
    public static final RegistryKey<EntityType<?>> KLEBER_KEY =
            RegistryKey.of(RegistryKeys.ENTITY_TYPE, Identifier.of("kleber", "kleber"));

    public static final EntityType<KleberEntity> KLEBER = Registry.register(
            Registries.ENTITY_TYPE, KLEBER_KEY,
            EntityType.Builder.create(KleberEntity::new, SpawnGroup.MISC)
                    .dimensions(0.6f, 1.8f).maxTrackingRange(10).build(KLEBER_KEY));

    public static void register() {
        FabricDefaultAttributeRegistry.register(KLEBER, KleberEntity.createAttributes());
    }
}
