package com.bocha.amalgam.client;

import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;

import com.bocha.amalgam.piece.AmalgamPiece;

/**
 * How one kind of amalgam piece is drawn (see {@link AmalgamBakedModel}). Each is handed all the pieces in a space and
 * draws the ones of its own kind, leaving the rest to the others.
 * <p>
 * Each quad says which layer it's drawn in itself (its material's layer, from its model), so a model made of parts in
 * different layers just gives all of them.
 */
public interface PieceModel {
	/**
	 * The quads of the pieces of its kind among these, facing {@code side} (null for those facing no particular side), each
	 * piece as it is before its turn (see {@link AmalgamPiece#turn}): a turned piece is handed over alone, and its quads
	 * turned for it.
	 */
	List<BakedQuad> quads(List<AmalgamPiece> pieces, @Nullable Direction side, RandomSource rand);

	/**
	 * The faces the cracks of mining go on, for a piece of its kind: the piece's own outside, not anything seen inside it
	 * (a phial's essentia). Empty for a piece of another kind.
	 */
	List<BakedQuad> crackedFaces(AmalgamPiece piece);

	/**
	 * Whether the cracks of mining a piece spread over its faces a whole pixel at a time, from the middle of each, rather
	 * than every face being cracked all over from the first stage. For pieces so small that the middle of the crack
	 * texture, which is all their faces would show, is cracked nearly all over at once (see PieceCracks).
	 */
	default boolean crackSpreads(AmalgamPiece piece) {
		return false;
	}

	/**
	 * The texture the bits of a piece of its kind break into, if its model says so (the "particle" texture in its json),
	 * or null to take the texture on its biggest face instead. Also null for a piece of another kind.
	 */
	@Nullable
	default TextureAtlasSprite particle(AmalgamPiece piece) {
		return null;
	}

	/** The colour (ARGB) the bits from {@link #particle} are tinted. */
	default int particleColor(AmalgamPiece piece) {
		return 0xFFFFFFFF;
	}
}
