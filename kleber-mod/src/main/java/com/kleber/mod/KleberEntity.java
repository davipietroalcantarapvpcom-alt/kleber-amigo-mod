package com.kleber.mod;

import net.minecraft.entity.EntityType;
import net.minecraft.entity.ai.goal.LookAroundGoal;
import net.minecraft.entity.ai.goal.LookAtEntityGoal;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.mob.PathAwareEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.world.World;

/** O Kleber. Invulnerável, fica olhando pro jogador. Quem controla ele é o KleberManager. */
public class KleberEntity extends PathAwareEntity {
    private static final TrackedData<Boolean> HORROR =
            DataTracker.registerData(KleberEntity.class, TrackedDataHandlerRegistry.BOOLEAN);

    public KleberEntity(EntityType<? extends KleberEntity> type, World world) {
        super(type, world);
        setInvulnerable(true);
        setPersistent();
        setCustomName(Text.literal("Kleber"));
        setCustomNameVisible(true);
    }

    @Override
    protected void initDataTracker(DataTracker.Builder builder) {
        super.initDataTracker(builder);
        builder.add(HORROR, false);
    }

    public boolean isHorror() { return dataTracker.get(HORROR); }
    public void setHorror(boolean h) { dataTracker.set(HORROR, h); }

    @Override
    protected void initGoals() {
        goalSelector.add(1, new LookAtEntityGoal(this, PlayerEntity.class, 24f));
        goalSelector.add(2, new LookAroundGoal(this));
    }

    public static DefaultAttributeContainer.Builder createAttributes() {
        return PathAwareEntity.createMobAttributes()
                .add(EntityAttributes.MAX_HEALTH, 20.0)
                .add(EntityAttributes.MOVEMENT_SPEED, 0.25);
    }

    @Override
    public void tick() {
        super.tick();
        // Kleber "órfão" (sobrou de outra sessão) some sozinho; o manager cria um novo quando precisa.
        if (age > 40 && getEntityWorld() instanceof ServerWorld
                && KleberMod.MANAGER != null && !KleberMod.MANAGER.owns(getUuid())) {
            discard();
        }
    }
}
