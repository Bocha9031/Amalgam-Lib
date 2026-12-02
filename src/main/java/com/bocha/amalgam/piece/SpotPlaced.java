package com.bocha.amalgam.piece;

import net.minecraft.core.Direction;

/**
 * A piece on a spot, drawn as a model of the middle of the block turned the way it faces, moved across to its spot and
 * up by its {@link #lift} (see SpotModels). Most stand on the floor.
 */
public interface SpotPlaced extends AmalgamPiece {
	/** Where the middle of its spot is across x, in pixels. */
	double middleX();

	/** Where the middle of its spot is across z, in pixels. */
	double middleZ();

	/**
	 * How far up its model is moved, in pixels: none for what stands on the floor. Its {@link #look} has to differ with
	 * this, as with the spot and the facing. Its {@link #shape} isn't moved by this; that says where it is itself.
	 */
	default double lift() {
		return 0;
	}

	/** Which way its front faces, like a block's facing. */
	Direction facing();
}
