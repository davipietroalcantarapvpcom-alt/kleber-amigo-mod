package com.kleber.mod.client;

import com.kleber.mod.KleberEntity;
import net.minecraft.client.render.entity.BipedEntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.client.render.entity.model.EntityModelLayers;
import net.minecraft.client.render.entity.state.BipedEntityRenderState;
import net.minecraft.util.Identifier;

/** Desenha o Kleber com o modelo de jogador (skin 64x64) e troca de skin no modo terror. */
public class KleberRenderer extends BipedEntityRenderer<KleberEntity, KleberRenderer.State, BipedEntityModel<KleberRenderer.State>> {
    public static class State extends BipedEntityRenderState { public boolean horror; }

    private static final Identifier NORMAL = Identifier.of("kleber", "textures/entity/kleber.png");
    private static final Identifier HORROR = Identifier.of("kleber", "textures/entity/kleber_horror.png");

    public KleberRenderer(EntityRendererFactory.Context ctx) {
        super(ctx, new BipedEntityModel<>(ctx.getPart(EntityModelLayers.PLAYER)), 0.5f);
    }

    @Override public State createRenderState() { return new State(); }

    @Override
    public void updateRenderState(KleberEntity e, State s, float tickDelta) {
        super.updateRenderState(e, s, tickDelta);
        s.horror = e.isHorror();
    }

    @Override public Identifier getTexture(State s) { return s.horror ? HORROR : NORMAL; }
}
