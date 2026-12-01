package com.kleber.mod.client;

import com.kleber.mod.JumpscarePayload;
import com.kleber.mod.ModEntities;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;

public class KleberClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        EntityRendererRegistry.register(ModEntities.KLEBER, KleberRenderer::new);
        ClientPlayNetworking.registerGlobalReceiver(JumpscarePayload.ID,
                (payload, ctx) -> ctx.client().setScreen(new JumpscareScreen(payload.ticks())));
    }
}
