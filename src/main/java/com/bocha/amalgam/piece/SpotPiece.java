package com.bocha.amalgam.piece;

/** A piece standing on a spot whose kind is written in code, with its own list of models. */
public interface SpotPiece extends SpotPlaced {
	/** Which of its kind's models it's drawn with. */
	int model();
}
