package com.bocha.amalgam.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

import javax.annotation.Nullable;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.mojang.math.Transformation;

import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.quad.BakedColors;
import net.neoforged.neoforge.client.model.quad.QuadTransforms;

import com.bocha.amalgam.piece.AmalgamPiece;
import com.bocha.amalgam.piece.SpotPlaced;

/**
 * How one kind of piece standing on a spot is drawn (see {@link SpotPlaced} and {@link AmalgamBakedModel}). Each of its
 * models is one piece in the middle of the block, its front facing north; each piece is a copy of its model turned the
 * way it faces and moved to its spot (up too, for a piece that's lifted), and coloured if the kind colours its pieces.
 */
final class SpotModels<P extends SpotPlaced> implements PieceModel {
	private static final float EPSILON = 1.0E-4F;

	private final Class<P> kind;
	/** The model a piece is drawn with. */
	private final Function<P, BlockStateModel> modelOf;
	/** The amalgam's block state, which the models' parts can depend on. */
	private final BlockState state;
	/** The colour (ARGB) a piece's model is tinted, or null for a kind drawn as its textures are. */
	@Nullable
	private final ToIntFunction<P> tint;
	/** Whether mining cracks go only on a piece's outside, not what's inside its model. */
	private final Predicate<P> crackOutsideOnly;
	/** The quads of each look of piece, turned and moved, worked out once. */
	private final Map<Object, List<BakedQuad>> placed = new ConcurrentHashMap<>();

	SpotModels(Class<P> kind, Function<P, BlockStateModel> modelOf, BlockState state, @Nullable ToIntFunction<P> tint, Predicate<P> crackOutsideOnly) {
		this.kind = kind;
		this.modelOf = modelOf;
		this.state = state;
		this.tint = tint;
		this.crackOutsideOnly = crackOutsideOnly;
	}

	// Every quad keeps its own layer, so a model made of parts in different layers (see scribing_tools.json) draws each
	// part in its own.
	private List<BakedQuad> placed(P piece) {
		return placed.computeIfAbsent(piece.look(), look -> place(piece));
	}

	private List<BakedQuad> place(P piece) {
		// The same turn as a blockstate's y rotation: none for north, a quarter clockwise for east.
		float angle = (float) Math.toRadians((piece.facing().toYRot() + 180.0F) % 360.0F);
		Transformation turn = new Transformation(null, new Quaternionf().rotationY(-angle), null, null);
		Vector3f move = new Vector3f((float) piece.middleX() / 16.0F - 0.5F, (float) piece.lift() / 16.0F, (float) piece.middleZ() / 16.0F - 0.5F);
		Transformation turnInBlock = turn.blockCenterToCorner();
		Transformation moveToSpot = new Transformation(move, null, null, null);
		BlockStateModel model = modelOf.apply(piece);
		List<BlockStateModelPart> parts = new ArrayList<>();
		model.collectParts(BlockAndTintGetter.EMPTY, BlockPos.ZERO, state, RandomSource.create(42L), parts);
		List<BakedQuad> quads = new ArrayList<>();
		for (BlockStateModelPart part : parts) {
			quads.addAll(part.getQuads(null));
			for (Direction side : Direction.values())
				quads.addAll(part.getQuads(side));
		}
		List<BakedQuad> all = new ArrayList<>(quads.size());
		for (BakedQuad quad : quads) {
			BakedQuad moved = QuadTransforms.applyTransformation(QuadTransforms.applyTransformation(quad, turnInBlock), moveToSpot);
			all.add(new BakedQuad(moved.position0(), moved.position1(), moved.position2(), moved.position3(), moved.packedUV0(), moved.packedUV1(), moved.packedUV2(),
					moved.packedUV3(), Direction.rotate(turn.getMatrix(), quad.direction()), moved.materialInfo(), moved.bakedNormals(),
					tint != null ? BakedColors.of(tint.applyAsInt(piece)) : moved.bakedColors()));
		}
		return List.copyOf(all);
	}

	// They're moved about, so none of their faces can be culled: all are unsided.
	@Override
	public List<BakedQuad> quads(List<AmalgamPiece> pieces, @Nullable Direction side, RandomSource rand) {
		if (side != null)
			return List.of();
		List<BakedQuad> all = new ArrayList<>();
		for (AmalgamPiece piece : pieces)
			if (kind.isInstance(piece))
				all.addAll(placed(kind.cast(piece)));
		return all;
	}

	// Where only the outside cracks, that's the faces that reach the model's top or bottom.
	@Override
	public List<BakedQuad> crackedFaces(AmalgamPiece piece) {
		if (!kind.isInstance(piece))
			return List.of();
		List<BakedQuad> quads = placed(kind.cast(piece));
		if (!crackOutsideOnly.test(kind.cast(piece)))
			return quads;
		float bottom = Float.MAX_VALUE, top = -Float.MAX_VALUE;
		for (BakedQuad quad : quads) {
			float[] height = heights(quad);
			bottom = Math.min(bottom, height[0]);
			top = Math.max(top, height[1]);
		}
		List<BakedQuad> outside = new ArrayList<>();
		for (BakedQuad quad : quads) {
			float[] height = heights(quad);
			if (height[0] < bottom + EPSILON || height[1] > top - EPSILON)
				outside.add(quad);
		}
		return outside;
	}

	/** A quad's lowest and highest corner. */
	private static float[] heights(BakedQuad quad) {
		float[] heights = {Float.MAX_VALUE, -Float.MAX_VALUE};
		for (int v = 0; v < 4; v++) {
			float y = quad.position(v).y();
			heights[0] = Math.min(heights[0], y);
			heights[1] = Math.max(heights[1], y);
		}
		return heights;
	}

	// A model with no particle texture gives the missing one, which isn't worth breaking into.
	@Nullable
	@Override
	public TextureAtlasSprite particle(AmalgamPiece piece) {
		if (!kind.isInstance(piece))
			return null;
		var material = modelOf.apply(kind.cast(piece)).particleMaterial(BlockAndTintGetter.EMPTY, BlockPos.ZERO, state);
		TextureAtlasSprite sprite = material == null ? null : material.sprite();
		return sprite == null || MissingTextureAtlasSprite.getLocation().equals(sprite.contents().name()) ? null : sprite;
	}

	@Override
	public int particleColor(AmalgamPiece piece) {
		return tint != null && kind.isInstance(piece) ? tint.applyAsInt(kind.cast(piece)) : 0xFFFFFFFF;
	}

	// Its faces are only a few pixels across, so its cracks spread over them like a phial's.
	@Override
	public boolean crackSpreads(AmalgamPiece piece) {
		return true;
	}
}
