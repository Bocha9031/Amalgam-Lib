package com.bocha.amalgam.client;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;

import com.bocha.amalgam.piece.AmalgamPiece;
import com.bocha.amalgam.piece.Turning;
import com.bocha.amalgam.AmalgamBlockEntity;

/**
 * Draws what an amalgam's model can't: whatever its pieces have renderers for (see {@link PieceRenderer}), and the
 * cracks on a piece being mined (see {@link PieceCracks}). The pieces themselves are baked into the chunk by the block's
 * model (see {@link AmalgamBakedModel}).
 */
public class AmalgamRenderer implements BlockEntityRenderer<AmalgamBlockEntity> {
	public AmalgamRenderer(BlockEntityRendererProvider.Context context) {
		AmalgamClient.makeRenderers(context);
	}

	@Override
	public void render(AmalgamBlockEntity space, float partialTick, PoseStack poseStack, MultiBufferSource buffers, int packedLight, int packedOverlay) {
		int stage = PieceCracks.stage(space.getBlockPos());
		// While the space is being mined, the game lays its own cracks over whatever is drawn here. The
		// cracks go on just the piece being mined instead, so this draws without them.
		MultiBufferSource.BufferSource plain = stage >= 0 ? Minecraft.getInstance().renderBuffers().bufferSource() : null;
		for (AmalgamPiece piece : space.pieces()) {
			PieceRenderer<AmalgamPiece> renderer = AmalgamClient.renderer(piece);
			if (renderer == null)
				continue;
			// What it draws is turned with it, about its pivot.
			Turning turning = Turning.of(piece);
			if (!turning.isNone()) {
				poseStack.pushPose();
				poseStack.mulPose(TurnedQuads.matrix(turning));
			}
			renderer.render(space.getLevel(), piece, poseStack, plain != null ? plain : buffers, packedLight);
			if (!turning.isNone())
				poseStack.popPose();
		}
		if (plain != null) {
			// The cracks don't hide what's behind them, so whatever is drawn after them covers them: the writing and icons
			// are drawn now, before the cracks, so a mined piece's cracks show over them.
			plain.endLastBatch();
			PieceCracks.render(space, stage, poseStack, packedLight);
		}
	}
}
