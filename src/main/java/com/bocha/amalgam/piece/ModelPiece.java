package com.bocha.amalgam.piece;

import net.minecraft.resources.ResourceLocation;

/**
 * A piece drawn as one model of it, made in the middle of the block with its front facing north, moved across to its
 * spot and up by its {@link #lift} (see SpotModels), and turned there by its {@link #turn} about the middle of its spot.
 * Most stand on the floor. A piece drawn any other way is an {@link AmalgamPiece} that draws itself.
 * <p>
 * Its {@link #shape} is its hitbox standing on its spot, facing north.
 */
public interface ModelPiece extends AmalgamPiece {
	/**
	 * The model it's drawn with. For a kind written in code, one of the models it names in AmalgamClient#spotModels; for
	 * one defined in data, its definition's.
	 */
	ResourceLocation model();

	/** Where the middle of its spot is across x, in pixels. */
	double middleX();

	/** Where the middle of its spot is across z, in pixels. */
	double middleZ();

	/**
	 * How far up its model is moved, in pixels: none for what stands on the floor. Its {@link #look} has to differ with
	 * this, as with the spot and the turn. Its {@link #shape} isn't moved by this; that says where it is itself.
	 */
	default double lift() {
		return 0;
	}

	/** It turns about the middle of its spot, as its model does about the middle of the block. */
	@Override
	default double pivotX() {
		return middleX();
	}

	@Override
	default double pivotZ() {
		return middleZ();
	}
}
