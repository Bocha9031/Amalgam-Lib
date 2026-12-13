package com.bocha.amalgam.client;

import javax.annotation.Nullable;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.Vec3;

import com.bocha.amalgam.piece.AmalgamPiece;
import com.bocha.amalgam.piece.Turning;
import com.bocha.amalgam.AmalgamBlockEntity;

/**
 * Draws what an amalgam's model can't: whatever its pieces have renderers for (see {@link PieceRenderer}), and the
 * cracks on a piece being mined (see {@link PieceCracks}). The pieces themselves are baked into the chunk by the block's
 * model (see {@link AmalgamBakedModel}).
 */
public class AmalgamRenderer implements BlockEntityRenderer<AmalgamBlockEntity, AmalgamRenderer.State> {
	/** What's drawn this frame: the space itself, read while drawing like before. */
	public static class State extends BlockEntityRenderState {
		@Nullable
		AmalgamBlockEntity space;
	}

	public AmalgamRenderer(BlockEntityRendererProvider.Context context) {
		AmalgamClient.makeRenderers(context);
	}

	@Override
	public State createRenderState() {
		return new State();
	}

	@Override
	public void extractRenderState(AmalgamBlockEntity space, State state, float partialTicks, Vec3 cameraPosition, @Nullable ModelFeatureRenderer.CrumblingOverlay breakProgress) {
		BlockEntityRenderer.super.extractRenderState(space, state, partialTicks, cameraPosition, breakProgress);
		state.space = space;
	}

	@Override
	public void submit(State state, PoseStack poseStack, SubmitNodeCollector submitNodeCollector, CameraRenderState camera) {
		AmalgamBlockEntity space = state.space;
		if (space == null)
			return;
		int stage = PieceCracks.stage(space.getBlockPos());
		// Drawn straight into the game's buffers, which are drawn before its cracks are: so the writing and icons go on
		// first and a mined piece's cracks (see PieceCracks) show over them.
		MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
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
			renderer.submit(space.getLevel(), piece, poseStack, submitNodeCollector, buffers, state.lightCoords);
			if (!turning.isNone())
				poseStack.popPose();
		}
		if (stage >= 0)
			PieceCracks.render(space, stage, poseStack, state.lightCoords);
	}
}
