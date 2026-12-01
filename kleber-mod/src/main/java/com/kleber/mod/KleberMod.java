package com.kleber.mod;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.command.CommandManager;
import net.minecraft.text.Text;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class KleberMod implements ModInitializer {
    public static final String ID = "kleber";
    public static KleberManager MANAGER;
    public static final Logger LOG = LoggerFactory.getLogger("kleber");

    @Override
    public void onInitialize() {
        LOG.info("[Kleber.jar] carregando...");
        ModEntities.register();
        PayloadTypeRegistry.playS2C().register(JumpscarePayload.ID, JumpscarePayload.CODEC);

        MANAGER = new KleberManager();
        ServerLifecycleEvents.SERVER_STARTED.register(MANAGER::onServerStart);
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> MANAGER.save());
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> MANAGER.onJoin(handler.getPlayer()));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> MANAGER.onLeave(handler.getPlayer()));
        ServerTickEvents.END_SERVER_TICK.register(MANAGER::tick);
        ServerPlayerEvents.AFTER_RESPAWN.register((oldP, newP, alive) -> MANAGER.onRespawn(newP));

        // Toda resposta do jogador passa por aqui. O Simple Voice Chat (próxima etapa)
        // vai chamar o mesmo MANAGER.onAnswer(...) com o texto transcrito.
        ServerMessageEvents.ALLOW_CHAT_MESSAGE.register((msg, sender, params) -> {
            MANAGER.onAnswer(sender, msg.getSignedContent());
            return true;
        });

        // Comandos de teste: /kleber reset | q1 | m2 | fq
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, env) ->
            dispatcher.register(CommandManager.literal("kleber")
                .then(CommandManager.argument("modo", StringArgumentType.word()).executes(ctx -> {
                    var p = ctx.getSource().getPlayerOrThrow();
                    String modo = StringArgumentType.getString(ctx, "modo");
                    boolean ok = MANAGER.debug(p, modo);
                    ctx.getSource().sendFeedback(() -> Text.literal(ok ? "Kleber: " + modo
                            : "Use: reset | q1 | m2 | fq | status"), false);
                    return ok ? 1 : 0;
                }))));
    }
}
