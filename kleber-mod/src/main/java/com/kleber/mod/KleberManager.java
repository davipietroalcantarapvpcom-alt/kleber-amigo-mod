package com.kleber.mod;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.s2c.play.GameStateChangeS2CPacket;
import net.minecraft.network.packet.s2c.play.SubtitleS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleFadeS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleS2CPacket;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Cérebro do mod: máquina de estados por jogador.
 *
 * START -> M1 (missões amigáveis) -> Q1 ("quer ser meu amigo?")
 *   Q1 sim -> amizade -> M2 (desafios com tempo) -> FQ (final) -> Final 1 (bom) / Final 2 (ruim)
 *   Q1 não -> cutscene de terror (2 corações) -> HQ (pergunta de novo)
 *       HQ sim -> amizade (segue como acima) ;  HQ não -> Final 3
 */
public class KleberManager {

    public enum Phase { START, M1, Q1, HQ, M2, FQ, BUSY, DONE }

    record Mission(Predicate<ItemStack> test, int count, int seconds, String text, String done) {}

    // ====== EDITE AQUI AS MISSÕES ======
    static final List<Mission> M1 = List.of(
        new Mission(s -> s.isIn(ItemTags.LOGS), 32, 0,
            "Oi! Eu sou o Kleber, seu novo vizinho. Pega 32 madeiras (troncos) pra mim? Quero fazer uma casa!",
            "Isso! Olha só, vou construir agora..."),
        new Mission(s -> s.isOf(Items.COBBLESTONE), 16, 0,
            "Ficou legal, né? Agora preciso de 16 pedregulhos (cobblestone) pra lareira.",
            "Perfeito, você é demais!"),
        new Mission(s -> s.isOf(Items.COAL), 8, 0,
            "Tá meio frio... Me traz 8 carvões?",
            "Que quentinho. Obrigado.")
    );
    static final List<Mission> M2 = List.of(
        new Mission(s -> s.isIn(ItemTags.WOOL), 3, 45,
            "Desafio! Pega 3 lãs em 45 segundos. Se não conseguir... o jogo escurece.",
            "Hehe... você conseguiu. Dessa vez."),
        new Mission(s -> s.isOf(Items.COBBLESTONE), 32, 40,
            "Agora 32 pedregulhos em 40 segundos. Corre.",
            "Rápido. Gosto disso."),
        new Mission(s -> s.isOf(Items.COAL), 12, 50,
            "Último desafio: 12 carvões em 50 segundos.",
            "Você passou em todos os testes...")
    );

    static class St {
        Phase phase = Phase.START, resume = Phase.START;
        int mission; boolean started; int baseline; int ticksLeft; int delay = 100;
        boolean friend, horror, asked;
        UUID kleber;
        int pendingEnding, pendingDelay;
    }

    static class Task { UUID id; int left; Consumer<ServerPlayerEntity> run; }

    private final Map<UUID, St> states = new HashMap<>();
    private final List<Task> tasks = new ArrayList<>();
    private MinecraftServer server;
    private Path file;
    private long now;

    // ---------------------------------------------------------------- helpers
    static ServerWorld W(ServerPlayerEntity p) { return p.getEntityWorld(); }

    boolean owns(UUID id) {
        for (St s : states.values()) if (id.equals(s.kleber)) return true;
        return false;
    }

    void later(ServerPlayerEntity p, int ticks, Consumer<ServerPlayerEntity> run) {
        Task t = new Task(); t.id = p.getUuid(); t.left = ticks; t.run = run; tasks.add(t);
    }

    void setPhase(St st, Phase ph) {
        st.phase = ph; st.asked = false;
        if (ph != Phase.BUSY) { st.resume = ph; save(); }
    }

    static void snd(ServerPlayerEntity p, String id, float vol, float pitch) {
        p.playSoundToPlayer(SoundEvent.of(Identifier.of("minecraft", id)), SoundCategory.MASTER, vol, pitch);
    }

    void say(ServerPlayerEntity p, St st, String msg) {
        Text t = Text.literal("<Kleber> ").formatted(st.horror ? Formatting.DARK_RED : Formatting.YELLOW)
                .append(Text.literal(msg).formatted(st.horror ? Formatting.RED : Formatting.WHITE));
        p.sendMessage(t, false);
        if (st.horror) snd(p, "entity.wither.ambient", 0.5f, 0.5f);
        else snd(p, "entity.villager.yes", 0.8f, 1.4f);
    }

    static void title(ServerPlayerEntity p, String t, String sub, int in, int stay, int out) {
        p.networkHandler.sendPacket(new TitleFadeS2CPacket(in, stay, out));
        p.networkHandler.sendPacket(new SubtitleS2CPacket(Text.literal(sub)));
        p.networkHandler.sendPacket(new TitleS2CPacket(Text.literal(t)));
    }

    void jumpscare(ServerPlayerEntity p, int ticks) {
        ServerPlayNetworking.send(p, new JumpscarePayload(ticks));
        snd(p, "entity.enderman.scream", 1f, 0.6f);
        snd(p, "entity.warden.roar", 1f, 0.8f);
        snd(p, "entity.ghast.scream", 1f, 0.5f);
    }

    static void darkness(ServerPlayerEntity p, int ticks) {
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.DARKNESS, ticks, 0, false, false));
    }

    static Boolean parse(String raw) {
        String s = Normalizer.normalize(raw, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
        if (s.equals("sim") || s.equals("s")) return true;
        if (s.equals("nao") || s.equals("n")) return false;
        return null;
    }

    // ---------------------------------------------------------------- Kleber (entidade)
    KleberEntity place(ServerPlayerEntity p, St st, boolean force) {
        ServerWorld w = W(p);
        KleberEntity k = null;
        if (st.kleber != null && w.getEntity(st.kleber) instanceof KleberEntity e && e.isAlive()) k = e;
        if (k != null && !force && k.squaredDistanceTo(p) < 24 * 24) { k.setHorror(st.horror); return k; }
        if (k != null) k.discard();
        Vec3d l = p.getRotationVector();
        double fx = l.x, fz = l.z, len = Math.sqrt(fx * fx + fz * fz);
        if (len < 1e-4) { fx = 0; fz = 1; len = 1; }
        double d = force ? 2.5 : 4.0;
        KleberEntity n = new KleberEntity(ModEntities.KLEBER, w);
        n.setPosition(p.getX() + fx / len * d, p.getY(), p.getZ() + fz / len * d);
        n.setHorror(st.horror);
        st.kleber = n.getUuid();
        w.spawnEntity(n);
        n.lookAtEntity(p, 360f, 360f);
        return n;
    }

    void removeKleber(ServerPlayerEntity p, St st) {
        if (st.kleber != null) {
            Entity e = W(p).getEntity(st.kleber);
            if (e != null) e.discard();
            st.kleber = null;
        }
    }

    // ---------------------------------------------------------------- eventos
    public void onServerStart(MinecraftServer s) {
        server = s;
        file = s.getSavePath(WorldSavePath.ROOT).resolve("kleber_mod.properties");
        try (var in = Files.newInputStream(file)) {
            Properties pr = new Properties(); pr.load(in);
            for (String k : pr.stringPropertyNames()) {
                String[] v = pr.getProperty(k).split(",");
                St st = new St();
                st.phase = st.resume = Phase.valueOf(v[0]);
                st.mission = Integer.parseInt(v[1]);
                st.friend = Boolean.parseBoolean(v[2]);
                st.horror = Boolean.parseBoolean(v[3]);
                states.put(UUID.fromString(k), st);
            }
        } catch (NoSuchFileException ignored) {
        } catch (Exception e) { e.printStackTrace(); }
    }

    public void save() {
        if (file == null) return;
        Properties pr = new Properties();
        states.forEach((id, st) -> pr.setProperty(id.toString(),
                st.resume + "," + st.mission + "," + st.friend + "," + st.horror));
        try (OutputStream out = Files.newOutputStream(file)) { pr.store(out, "Kleber.jar"); }
        catch (IOException e) { e.printStackTrace(); }
    }

    public void onJoin(ServerPlayerEntity p) {
        St st = states.computeIfAbsent(p.getUuid(), k -> new St());
        if (st.phase == Phase.BUSY) st.phase = st.resume;
        st.kleber = null;
        if (st.friend) nameFriend(p);
        KleberMod.LOG.info("[Kleber.jar] jogador {} entrou, fase={}", p.getName().getString(), st.phase);
        p.sendMessage(Text.literal("[Kleber.jar] carregado. Fase: " + st.phase
                + (st.phase == Phase.START ? " (Kleber aparece em ~7s)" : "")).formatted(Formatting.GRAY), false);
    }

    public void onLeave(ServerPlayerEntity p) {
        St st = states.get(p.getUuid());
        if (st != null) { removeKleber(p, st); }
        save();
    }

    public void onRespawn(ServerPlayerEntity p) {
        St st = states.get(p.getUuid());
        if (st != null && st.pendingEnding > 0) st.pendingDelay = 40;
    }

    void nameFriend(ServerPlayerEntity p) {
        p.setCustomName(Text.literal("kleber (amigo)"));
        p.setCustomNameVisible(true);
    }

    // ---------------------------------------------------------------- tick
    public void tick(MinecraftServer s) {
        now++;
        if (!tasks.isEmpty()) {
            List<Task> due = new ArrayList<>();
            for (Iterator<Task> it = tasks.iterator(); it.hasNext(); ) {
                Task t = it.next();
                if (--t.left <= 0) { it.remove(); due.add(t); }
            }
            for (Task t : due) {
                ServerPlayerEntity pl = s.getPlayerManager().getPlayer(t.id);
                if (pl != null) t.run.accept(pl);
            }
        }
        for (ServerPlayerEntity p : s.getPlayerManager().getPlayerList()) {
            St st = states.get(p.getUuid());
            if (st == null || !p.isAlive()) continue;
            if (st.pendingEnding > 0) {
                if (st.pendingDelay > 0 && --st.pendingDelay == 0) {
                    int e = st.pendingEnding; st.pendingEnding = 0; showEnding(p, st, e);
                }
                continue;
            }
            if (now % 100 == 0 && st.phase != Phase.BUSY && st.phase != Phase.DONE && st.phase != Phase.START) {
                place(p, st, false);
            }
            switch (st.phase) {
                case START -> {
                    if (--st.delay <= 0) {
                        place(p, st, false);
                        st.mission = 0; st.started = false; st.delay = 40;
                        setPhase(st, Phase.M1);
                    }
                }
                case M1, M2 -> missions(p, st);
                case Q1, HQ, FQ -> {
                    if (!st.asked) {
                        if (st.delay > 0) st.delay--;
                        else { st.asked = true; ask(p, st); }
                    }
                }
                default -> {}
            }
        }
    }

    // ---------------------------------------------------------------- missões
    int count(ServerPlayerEntity p, Mission m) {
        int n = 0; PlayerInventory inv = p.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (!s.isEmpty() && m.test().test(s)) n += s.getCount();
        }
        return n;
    }

    void take(ServerPlayerEntity p, Mission m) {
        int need = m.count(); PlayerInventory inv = p.getInventory();
        for (int i = 0; i < inv.size() && need > 0; i++) {
            ItemStack s = inv.getStack(i);
            if (!s.isEmpty() && m.test().test(s)) {
                int n = Math.min(need, s.getCount()); s.decrement(n); need -= n;
            }
        }
    }

    void missions(ServerPlayerEntity p, St st) {
        List<Mission> L = st.phase == Phase.M1 ? M1 : M2;
        if (st.delay > 0) { st.delay--; return; }
        if (st.mission >= L.size()) { finishMissions(p, st); return; }
        Mission m = L.get(st.mission);
        if (!st.started) {
            st.started = true;
            st.baseline = count(p, m);
            st.ticksLeft = m.seconds() * 20;
            say(p, st, m.text());
            return;
        }
        int have = count(p, m) - st.baseline;
        if (have >= m.count()) { complete(p, st, m, L); return; }
        if (m.seconds() > 0) {
            st.ticksLeft--;
            if (st.ticksLeft % 10 == 0) {
                p.sendMessage(Text.literal("Tempo: " + (st.ticksLeft / 20) + "s   |   " + Math.max(0, have) + "/" + m.count())
                        .formatted(st.horror ? Formatting.RED : Formatting.YELLOW), true);
            }
            if (st.ticksLeft <= 0) fail(p, st);
        } else if (now % 10 == 0) {
            p.sendMessage(Text.literal("Kleber pediu: " + Math.max(0, have) + "/" + m.count())
                    .formatted(Formatting.YELLOW), true);
        }
    }

    void complete(ServerPlayerEntity p, St st, Mission m, List<Mission> L) {
        take(p, m);
        say(p, st, m.done());
        if (st.phase == Phase.M1 && st.mission == 0) buildHouse(p);
        st.mission++; st.started = false; st.delay = 80;
        save();
        if (st.mission >= L.size()) finishMissions(p, st);
    }

    void finishMissions(ServerPlayerEntity p, St st) {
        st.mission = 0; st.started = false; st.delay = 60;
        setPhase(st, st.phase == Phase.M1 ? Phase.Q1 : Phase.FQ);
    }

    void ask(ServerPlayerEntity p, St st) {
        switch (st.phase) {
            case Q1 -> say(p, st, "Cara... a gente fez tanta coisa juntos. Você quer ser meu amigo? (responda sim ou não)");
            case HQ -> say(p, st, "...você quer ser meu amigo? (sim ou não)");
            case FQ -> say(p, st, "Passou em tudo... Eu não sou o que pareço. Estou preso assim. Você me liberta? (sim ou não)");
            default -> {}
        }
    }

    void fail(ServerPlayerEntity p, St st) {
        setPhase(st, Phase.BUSY);
        say(p, st, "Tempo esgotado.");
        darkness(p, 300);
        for (int i = 0; i < 4; i++) later(p, 10 + i * 12, pp -> snd(pp, "entity.warden.heartbeat", 1f, 1f));
        later(p, 55, pp -> jumpscare(pp, 45));
        later(p, 100, pp -> {
            st.started = false; st.delay = 140;
            setPhase(st, Phase.M2);
            pp.kill(W(pp));
        });
    }

    // ---------------------------------------------------------------- respostas
    public void onAnswer(ServerPlayerEntity p, String text) {
        St st = states.get(p.getUuid());
        if (st == null) return;
        if (st.phase != Phase.Q1 && st.phase != Phase.HQ && st.phase != Phase.FQ) return;
        Boolean yes = parse(text);
        if (yes == null) {
            later(p, 10, pp -> say(pp, st, "Responda com apenas sim ou não."));
            return;
        }
        Phase was = st.phase;
        setPhase(st, Phase.BUSY);
        later(p, 15, pp -> {
            switch (was) {
                case Q1 -> { if (yes) becomeFriend(pp, st); else horrorCutscene(pp, st); }
                case HQ -> { if (yes) becomeFriend(pp, st); else ending3(pp, st); }
                case FQ -> { if (yes) goodEnding(pp, st); else badEnding(pp, st); }
                default -> {}
            }
        });
    }

    // ---------------------------------------------------------------- amizade
    void becomeFriend(ServerPlayerEntity p, St st) {
        say(p, st, "Sério?! Você aceitou!");
        later(p, 40, pp -> {
            st.friend = true;
            nameFriend(pp);
            var entry = server.getAdvancementLoader().get(Identifier.of("kleber", "friend"));
            if (entry != null) pp.getAdvancementTracker().grantCriterion(entry, "friend");
            pp.sendMessage(Text.literal("Seu nick agora é kleber (amigo).").formatted(Formatting.GREEN), false);
            save();
        });
        later(p, 140, pp -> say(pp, st, "Agora que somos amigos... vou testar a nossa amizade."));
        later(p, 240, pp -> {
            st.horror = true;
            darkness(pp, 100);
            snd(pp, "ambient.cave", 1f, 0.5f);
            place(pp, st, false);
            st.mission = 0; st.started = false; st.delay = 40;
            setPhase(st, Phase.M2);
        });
    }

    // ---------------------------------------------------------------- Final 3 (disse "não")
    void horrorCutscene(ServerPlayerEntity p, St st) {
        st.horror = true;
        // Jumpscare + 2 corações + música macabra + Kleber corrompido na frente do jogador
        place(p, st, true);
        p.setHealth(4.0f);
        darkness(p, 600);
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 160, 4, false, false));
        jumpscare(p, 50);
        snd(p, "music_disc.11", 1f, 1f);
        title(p, "§4Você não devia ter dito isso", "", 5, 40, 20);
        for (int i = 0; i < 6; i++) later(p, 40 + i * 20, pp -> snd(pp, "entity.warden.heartbeat", 1f, 1f));
        later(p, 140, pp -> { st.delay = 10; setPhase(st, Phase.HQ); });
    }

    void ending3(ServerPlayerEntity p, St st) {
        say(p, st, "Então fique aqui. Para sempre.");
        for (int i = 0; i < 5; i++) later(p, 5 + i * 10, pp -> snd(pp, "entity.warden.heartbeat", 1f, 0.8f));
        later(p, 60, pp -> jumpscare(pp, 50));
        later(p, 110, pp -> killForEnding(pp, st, 3));
    }

    void badEnding(ServerPlayerEntity p, St st) {
        say(p, st, "Então você me deixa aqui... Eu não esqueço.");
        darkness(p, 300);
        later(p, 50, pp -> jumpscare(pp, 50));
        later(p, 100, pp -> killForEnding(pp, st, 2));
    }

    void goodEnding(ServerPlayerEntity p, St st) {
        st.horror = false;
        p.clearStatusEffects();
        place(p, st, true);
        snd(p, "entity.player.levelup", 1f, 1f);
        later(p, 40, pp -> say(pp, st, "Eu... eu voltei ao normal. Obrigado, amigo."));
        later(p, 140, pp -> say(pp, st, "Nunca vou esquecer o que você fez."));
        later(p, 240, pp -> showEnding(pp, st, 1));
    }

    void killForEnding(ServerPlayerEntity p, St st, int n) {
        st.pendingEnding = n; st.pendingDelay = 0;   // o delay só começa após o respawn (onRespawn)
        p.kill(W(p));
    }

    void showEnding(ServerPlayerEntity p, St st, int n) {
        p.clearStatusEffects();
        if (n != 1) removeKleber(p, st);
        String[] sub = { "", "Você libertou o Kleber (final bom)", "Você abandonou o Kleber (final ruim)",
                "Você não quis ser amigo de Kleber" };
        title(p, "FINAL " + n, sub[n], 20, 80, 20);
        setPhase(st, Phase.DONE);
        later(p, 120, pp -> {
            pp.notInAnyWorld = true; // mesmo mecanismo do fim do jogo: ao fechar os créditos, o jogador renasce
            pp.networkHandler.sendPacket(new GameStateChangeS2CPacket(GameStateChangeS2CPacket.GAME_WON, 1.0F));
        });
    }

    // ---------------------------------------------------------------- casa
    void buildHouse(ServerPlayerEntity p) {
        ServerWorld w = W(p);
        Direction d = p.getHorizontalFacing();
        BlockPos c = p.getBlockPos().offset(d, 8);
        BlockPos top = w.getTopPosition(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, c);
        int by = top.getY(), cx = c.getX(), cz = c.getZ();
        for (int layer = 0; layer <= 5; layer++) {
            final int L = layer;
            later(p, 20 + 15 * layer, pp -> {
                ServerWorld ww = W(pp);
                for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) {
                    boolean edge = Math.abs(dx) == 3 || Math.abs(dz) == 3;
                    boolean corner = Math.abs(dx) == 3 && Math.abs(dz) == 3;
                    BlockPos pos;
                    net.minecraft.block.BlockState bs;
                    if (L == 0) { pos = new BlockPos(cx + dx, by - 1, cz + dz); bs = Blocks.OAK_PLANKS.getDefaultState(); }
                    else if (L <= 3) {
                        pos = new BlockPos(cx + dx, by + L - 1, cz + dz);
                        if (!edge) bs = Blocks.AIR.getDefaultState();
                        else if (corner) bs = Blocks.OAK_LOG.getDefaultState();
                        else if (dx == 0 && dz == -3 && L <= 2) bs = Blocks.AIR.getDefaultState(); // porta
                        else if (L == 2 && dz == 0 && Math.abs(dx) == 3) bs = Blocks.GLASS_PANE.getDefaultState();
                        else bs = Blocks.OAK_PLANKS.getDefaultState();
                    }
                    else if (L == 4) { pos = new BlockPos(cx + dx, by + 3, cz + dz); bs = Blocks.OAK_PLANKS.getDefaultState(); }
                    else {
                        if (dx == 2 && dz == 2) { pos = new BlockPos(cx + dx, by, cz + dz); bs = Blocks.TORCH.getDefaultState(); }
                        else if (dx == -2 && dz == 2) { pos = new BlockPos(cx + dx, by, cz + dz); bs = Blocks.CRAFTING_TABLE.getDefaultState(); }
                        else continue;
                    }
                    ww.setBlockState(pos, bs, Block.NOTIFY_ALL);
                }
                snd(pp, "block.wood.place", 1f, 1f);
            });
        }
    }

    // ---------------------------------------------------------------- debug
    public boolean debug(ServerPlayerEntity p, String modo) {
        St st = states.computeIfAbsent(p.getUuid(), k -> new St());
        switch (modo) {
            case "reset" -> {
                removeKleber(p, st);
                St n = new St(); n.delay = 40;
                states.put(p.getUuid(), n);
                p.setCustomName(null);
                p.clearStatusEffects();
                save();
            }
            case "q1" -> { place(p, st, false); st.delay = 0; setPhase(st, Phase.Q1); }
            case "m2" -> { st.friend = true; st.horror = true; place(p, st, false); st.mission = 0; st.started = false; st.delay = 20; setPhase(st, Phase.M2); }
            case "fq" -> { st.friend = true; st.horror = true; place(p, st, false); st.delay = 0; setPhase(st, Phase.FQ); }
            case "status" -> p.sendMessage(Text.literal("[Kleber] fase=" + st.phase + " missao=" + st.mission
                    + " delay=" + st.delay + " amigo=" + st.friend + " terror=" + st.horror), false);
            default -> { return false; }
        }
        return true;
    }
}
