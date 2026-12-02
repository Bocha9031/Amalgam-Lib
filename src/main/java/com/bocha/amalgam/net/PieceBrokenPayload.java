package com.bocha.amalgam.net;

import com.bocha.amalgam.Amalgam;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;


/**
 * Server to client: one piece of an amalgam broke off (mined, or fell) while the rest stays, so its bits fly off it, the
 * same as when the whole block breaks. Sent before the piece is taken out, so the client still has it, by its number
 * among the pieces there.
 */
public record PieceBrokenPayload(BlockPos pos, int index) implements CustomPacketPayload {
	public static final Type<PieceBrokenPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Amalgam.NAMESPACE, "piece_broken"));
	public static final StreamCodec<FriendlyByteBuf, PieceBrokenPayload> STREAM_CODEC = StreamCodec.composite(
			BlockPos.STREAM_CODEC, PieceBrokenPayload::pos,
			ByteBufCodecs.VAR_INT, PieceBrokenPayload::index,
			PieceBrokenPayload::new);

	@Override
	public Type<PieceBrokenPayload> type() {
		return TYPE;
	}
}
