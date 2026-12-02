package com.bocha.amalgam.piece;

import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

/** Working out where a piece being placed goes. */
public final class Spots {
	private Spots() {
	}

	/**
	 * A pixel past where the cursor hit, out of the face it hit. That's inside the space a piece would go in, and on the
	 * spot nearest the cursor: clicking the side of a piece aims at the spot beside it, clicking the floor aims at the
	 * spot it's on.
	 */
	public static Vec3 aimPoint(Vec3 hit, Direction face) {
		return hit.add(face.getStepX() / 16.0, face.getStepY() / 16.0, face.getStepZ() / 16.0);
	}
}
