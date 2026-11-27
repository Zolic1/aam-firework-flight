package dev.aam.flight.net;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** 服务端 → 客户端：当前 G 力与过载累积值喵 */
public record OverloadPayload(float g, float load, boolean overloaded) implements CustomPacketPayload {

    public static final Identifier ID = Identifier.fromNamespaceAndPath("aamflight", "overload");
    public static final Type<OverloadPayload> TYPE = new Type<>(ID);

    public static final StreamCodec<RegistryFriendlyByteBuf, OverloadPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.FLOAT, OverloadPayload::g,
            ByteBufCodecs.FLOAT, OverloadPayload::load,
            ByteBufCodecs.BOOL, OverloadPayload::overloaded,
            OverloadPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
