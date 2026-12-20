package net.synchro.mod.network;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

public record SoulStatePayload(float health, int hunger) implements CustomPayload {
    public static final Id<SoulStatePayload> ID = new Id<>(Identifier.of("synchro", "soul_state"));
    public static final PacketCodec<RegistryByteBuf, SoulStatePayload> CODEC =
            CustomPayload.codecOf(SoulStatePayload::write, SoulStatePayload::new);

    public SoulStatePayload(RegistryByteBuf buf) {
        this(buf.readFloat(), buf.readVarInt());
    }

    private void write(RegistryByteBuf buf) {
        buf.writeFloat(health);
        buf.writeVarInt(hunger);
    }

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
