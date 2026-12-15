package com.bocha.amalgam.client;

import java.util.ArrayList;
import java.util.List;

import org.joml.Matrix4f;
import org.joml.Quaternionf;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Transformation;

import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraftforge.client.model.IQuadTransformer;
import net.minecraftforge.client.model.QuadTransformers;

import com.bocha.amalgam.piece.Turning;

/** What's drawn of a piece, turned by its {@link Turning} (see AmalgamPiece#turn). */
final class TurnedQuads {
	private TurnedQuads() {
	}

	/** The turn as a matrix on the space's corner: about the pivot, clockwise looking down. */
	static Matrix4f matrix(Turning turning) {
		float x = (float) turning.pivotX(), z = (float) turning.pivotZ();
		return new Matrix4f().translation(x, 0.0F, z).rotateY((float) -Math.toRadians(turning.degrees())).translate(-x, 0.0F, -z);
	}

	/** Turns what's drawn next on the space's corner, its normals with it (see {@link #matrix}). */
	static void turn(PoseStack poseStack, Turning turning) {
		poseStack.rotateAround(new Quaternionf().rotationY((float) -Math.toRadians(turning.degrees())), (float) turning.pivotX(), 0.0F, (float) turning.pivotZ());
	}

	/** Quads turned, each facing the side nearest the way it now faces (see {@link Turning#turn(Direction)}). */
	static List<BakedQuad> turn(List<BakedQuad> quads, Turning turning) {
		if (turning.isNone() || quads.isEmpty())
			return quads;
		IQuadTransformer transformer = QuadTransformers.applying(new Transformation(matrix(turning)));
		List<BakedQuad> turned = new ArrayList<>(quads.size());
		for (BakedQuad quad : quads) {
			BakedQuad moved = transformer.process(quad);
			turned.add(new BakedQuad(moved.getVertices(), quad.getTintIndex(), turning.turn(quad.getDirection()), quad.getSprite(), quad.isShade(), quad.hasAmbientOcclusion()));
		}
		return turned;
	}
}
