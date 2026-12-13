package com.bocha.amalgam.client;

import java.util.ArrayList;
import java.util.List;

import org.joml.Matrix4f;

import com.mojang.math.Transformation;

import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.neoforged.neoforge.client.model.quad.QuadTransforms;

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

	/** Quads turned, each facing the side nearest the way it now faces (see {@link Turning#turn(Direction)}). */
	static List<BakedQuad> turn(List<BakedQuad> quads, Turning turning) {
		if (turning.isNone() || quads.isEmpty())
			return quads;
		Transformation transformation = new Transformation(matrix(turning));
		List<BakedQuad> turned = new ArrayList<>(quads.size());
		for (BakedQuad quad : quads) {
			// NeoForge's transform moves the corners and normals, but not the side a quad faces.
			BakedQuad moved = QuadTransforms.applyTransformation(quad, transformation);
			turned.add(new BakedQuad(moved.position0(), moved.position1(), moved.position2(), moved.position3(), moved.packedUV0(), moved.packedUV1(), moved.packedUV2(),
					moved.packedUV3(), turning.turn(quad.direction()), moved.materialInfo(), moved.bakedNormals(), moved.bakedColors()));
		}
		return turned;
	}
}
