package com.kleber.mod;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/** Servidor -> cliente: mostra a tela de jumpscare por X ticks. */
public record JumpscarePayload(int ticks) implements CustomPayload {
    public static final CustomPayload.Id<JumpscarePayload> ID =
            new CustomPayload.Id<>(Identifier.of("kleber", "jumpscare"));
    public static final PacketCodec<RegistryByteBuf, JumpscarePayload> CODEC =
            PacketCodec.tuple(PacketCodecs.VAR_INT, JumpscarePayload::ticks, JumpscarePayload::new);

    @Override
    public CustomPayload.Id<? extends CustomPayload> getId() { return ID; }
}
