package com.watcher;

import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/** Network messages between the server (one shared Watcher) and every player's client. */
public final class Net {
    private Net() {}

    /** Server -> everyone: where the single shared Watcher is. */
    public record State(boolean present, int mode, double x, double y, double z, double yaw, float alpha, int pose,
                        int event, int eventKind, int glitch, boolean still, String dim, UUID focus) implements CustomPayload {
        public static final CustomPayload.Id<State> ID = new CustomPayload.Id<>(Identifier.of("thewatcher", "state"));
        public static final PacketCodec<RegistryByteBuf, State> CODEC = PacketCodec.of(State::write, State::read);

        private static void write(State s, RegistryByteBuf b) {
            b.writeBoolean(s.present);
            b.writeVarInt(s.mode);
            b.writeDouble(s.x);
            b.writeDouble(s.y);
            b.writeDouble(s.z);
            b.writeDouble(s.yaw);
            b.writeFloat(s.alpha);
            b.writeVarInt(s.pose);
            b.writeVarInt(s.event);
            b.writeVarInt(s.eventKind);
            b.writeVarInt(s.glitch);
            b.writeBoolean(s.still);
            b.writeString(s.dim == null ? "" : s.dim);
            b.writeBoolean(s.focus != null);
            if (s.focus != null) b.writeUuid(s.focus);
        }

        private static State read(RegistryByteBuf b) {
            boolean present = b.readBoolean();
            int mode = b.readVarInt();
            double x = b.readDouble(), y = b.readDouble(), z = b.readDouble(), yaw = b.readDouble();
            float alpha = b.readFloat();
            int pose = b.readVarInt(), event = b.readVarInt(), kind = b.readVarInt(), glitch = b.readVarInt();
            boolean still = b.readBoolean();
            String dim = b.readString();
            UUID focus = b.readBoolean() ? b.readUuid() : null;
            return new State(present, mode, x, y, z, yaw, alpha, pose, event, kind, glitch, still, dim, focus);
        }

        @Override
        public CustomPayload.Id<? extends CustomPayload> getId() { return ID; }
    }

    /** Server -> client: is the shared-Watcher server logic running? (If not, the client simulates its own.) */
    public record Mode(boolean active) implements CustomPayload {
        public static final CustomPayload.Id<Mode> ID = new CustomPayload.Id<>(Identifier.of("thewatcher", "mode"));
        public static final PacketCodec<RegistryByteBuf, Mode> CODEC = PacketCodec.of(Mode::write, Mode::read);

        private static void write(Mode m, RegistryByteBuf b) { b.writeBoolean(m.active); }
        private static Mode read(RegistryByteBuf b) { return new Mode(b.readBoolean()); }

        @Override
        public CustomPayload.Id<? extends CustomPayload> getId() { return ID; }
    }

    /** Server -> one client: "give this player a scare now". */
    public record Scare(int kind) implements CustomPayload {
        public static final CustomPayload.Id<Scare> ID = new CustomPayload.Id<>(Identifier.of("thewatcher", "scare"));
        public static final PacketCodec<RegistryByteBuf, Scare> CODEC = PacketCodec.of(Scare::write, Scare::read);

        private static void write(Scare s, RegistryByteBuf b) { b.writeVarInt(s.kind); }
        private static Scare read(RegistryByteBuf b) { return new Scare(b.readVarInt()); }

        @Override
        public CustomPayload.Id<? extends CustomPayload> getId() { return ID; }
    }

    /** Client -> server: my trauma and Breaking Point state. */
    public record Report(float trauma, int bp) implements CustomPayload {
        public static final CustomPayload.Id<Report> ID = new CustomPayload.Id<>(Identifier.of("thewatcher", "report"));
        public static final PacketCodec<RegistryByteBuf, Report> CODEC = PacketCodec.of(Report::write, Report::read);

        private static void write(Report r, RegistryByteBuf b) { b.writeFloat(r.trauma); b.writeVarInt(r.bp); }
        private static Report read(RegistryByteBuf b) { return new Report(b.readFloat(), b.readVarInt()); }

        @Override
        public CustomPayload.Id<? extends CustomPayload> getId() { return ID; }
    }

    /** Server -> everyone: an offering was made at a shrine. */
    public record Cleanse(float amount, boolean banish) implements CustomPayload {
        public static final CustomPayload.Id<Cleanse> ID = new CustomPayload.Id<>(Identifier.of("thewatcher", "cleanse"));
        public static final PacketCodec<RegistryByteBuf, Cleanse> CODEC = PacketCodec.of(Cleanse::write, Cleanse::read);

        private static void write(Cleanse c, RegistryByteBuf b) { b.writeFloat(c.amount); b.writeBoolean(c.banish); }
        private static Cleanse read(RegistryByteBuf b) { return new Cleanse(b.readFloat(), b.readBoolean()); }

        @Override
        public CustomPayload.Id<? extends CustomPayload> getId() { return ID; }
    }

    public static void register() {
        PayloadTypeRegistry.playS2C().register(State.ID, State.CODEC);
        PayloadTypeRegistry.playS2C().register(Mode.ID, Mode.CODEC);
        PayloadTypeRegistry.playS2C().register(Scare.ID, Scare.CODEC);
        PayloadTypeRegistry.playS2C().register(Cleanse.ID, Cleanse.CODEC);
        PayloadTypeRegistry.playC2S().register(Report.ID, Report.CODEC);
    }
}
