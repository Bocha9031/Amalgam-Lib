package com.bocha.amalgam.client;

import javax.annotation.Nullable;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;

import com.bocha.amalgam.piece.AmalgamPiece;

/**
 * Draws what a piece's model can't, every frame: writing, say. Most pieces need none (see {@link PieceModel}). Added
 * with {@link AmalgamClient#pieceRenderer}.
 */
public interface PieceRenderer<P extends AmalgamPiece> {
	/**
	 * Draws it straight into buffers (text, plain quads), as it is before its turn (see {@link AmalgamPiece#turn}): the pose
	 * is at the corner of its space, turned with it.
	 */
	default void render(@Nullable Level level, P piece, PoseStack poseStack, MultiBufferSource buffers, int packedLight) {
	}

	/**
	 * Draws it, with the game's submit collector too, for what can only be drawn through that (items, entity models).
	 * The pose is the same as {@link #render}'s. By default it just draws with that.
	 */
	default void submit(@Nullable Level level, P piece, PoseStack poseStack, SubmitNodeCollector collector, MultiBufferSource buffers, int packedLight) {
		render(level, piece, poseStack, buffers, packedLight);
	}

	/**
	 * The side of the piece this draws in front of, before its turn, if any, so the cracks of mining it are drawn over that
	 * too, as far out as {@link #drawnDepth}.
	 */
	@Nullable
	default Direction drawnOn(P piece) {
		return null;
	}

	/** How far out in front of that side, in blocks. */
	default float drawnDepth() {
		return 0;
	}
}
