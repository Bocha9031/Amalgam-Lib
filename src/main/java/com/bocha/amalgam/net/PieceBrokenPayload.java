package com.bocha.amalgam.net;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;


/**
 * Server to client: one piece of an amalgam broke off (mined, or fell) while the rest stays, so its bits fly off it, the
 * same as when the whole block breaks. Sent before the piece is taken out, so the client still has it, by its number
 * among the pieces there.
 */
public record PieceBrokenPayload(BlockPos pos, int index) {
	public void encode(FriendlyByteBuf buffer) {
		buffer.writeBlockPos(pos);
		buffer.writeVarInt(index);
	}

	public static PieceBrokenPayload decode(FriendlyByteBuf buffer) {
		return new PieceBrokenPayload(buffer.readBlockPos(), buffer.readVarInt());
	}
}
