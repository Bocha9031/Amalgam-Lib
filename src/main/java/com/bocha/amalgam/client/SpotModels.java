package com.bocha.amalgam.client;

import java.util.ArrayList;
import java.util.Arrays;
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

import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.model.IQuadTransformer;
import net.neoforged.neoforge.client.model.QuadTransformers;
import net.neoforged.neoforge.client.model.data.ModelData;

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
	private final Function<P, BakedModel> modelOf;
	/** The amalgam's block state, which the models' render types can depend on. */
	private final BlockState state;
	/** The colour (ARGB) a piece's model is tinted, or null for a kind drawn as its textures are. */
	@Nullable
	private final ToIntFunction<P> tint;
	/** Whether mining cracks go only on a piece's outside, not what's inside its model. */
	private final Predicate<P> crackOutsideOnly;
	/** The quads of each look of piece in each render type (null for all of them), turned and moved, worked out once. */
	private final Map<List<Object>, List<BakedQuad>> placed = new ConcurrentHashMap<>();

	SpotModels(Class<P> kind, Function<P, BakedModel> modelOf, BlockState state, @Nullable ToIntFunction<P> tint, Predicate<P> crackOutsideOnly) {
		this.kind = kind;
		this.modelOf = modelOf;
		this.state = state;
		this.tint = tint;
		this.crackOutsideOnly = crackOutsideOnly;
	}

	// A model made of parts in different render types (see scribing_tools.json) gives only that type's part.
	private List<BakedQuad> placed(P piece, @Nullable RenderType renderType) {
		return placed.computeIfAbsent(Arrays.asList(piece.look(), renderType), key -> place(piece, renderType));
	}

	private List<BakedQuad> place(P piece, @Nullable RenderType renderType) {
		// The same turn as a blockstate's y rotation: none for north, a quarter clockwise for east.
		float angle = (float) Math.toRadians((piece.facing().toYRot() + 180.0F) % 360.0F);
		Transformation turn = new Transformation(null, new Quaternionf().rotationY(-angle), null, null);
		Vector3f move = new Vector3f((float) piece.middleX() / 16.0F - 0.5F, (float) piece.lift() / 16.0F, (float) piece.middleZ() / 16.0F - 0.5F);
		IQuadTransformer transformer = QuadTransformers.applying(turn.blockCenterToCorner()).andThen(QuadTransformers.applying(new Transformation(move, null, null, null)));
		if (tint != null)
			transformer = transformer.andThen(QuadTransformers.applyingColor(tint.applyAsInt(piece)));
		BakedModel model = modelOf.apply(piece);
		RandomSource rand = RandomSource.create(42L);
		List<BakedQuad> quads = new ArrayList<>(model.getQuads(state, null, rand, ModelData.EMPTY, renderType));
		for (Direction side : Direction.values())
			quads.addAll(model.getQuads(state, side, rand, ModelData.EMPTY, renderType));
		List<BakedQuad> all = new ArrayList<>(quads.size());
		for (BakedQuad quad : quads) {
			BakedQuad moved = transformer.process(quad);
			all.add(new BakedQuad(moved.getVertices(), quad.getTintIndex(), Direction.rotate(turn.getMatrix(), quad.getDirection()), quad.getSprite(), quad.isShade(), quad.hasAmbientOcclusion()));
		}
		return List.copyOf(all);
	}

	private ChunkRenderTypeSet renderTypes(P piece, RandomSource rand) {
		return modelOf.apply(piece).getRenderTypes(state, rand, ModelData.EMPTY);
	}

	// The pieces of one kind can have models in different render types.
	@Override
	public ChunkRenderTypeSet renderTypes(List<AmalgamPiece> pieces, RandomSource rand) {
		List<ChunkRenderTypeSet> types = new ArrayList<>();
		for (AmalgamPiece piece : pieces)
			if (kind.isInstance(piece))
				types.add(renderTypes(kind.cast(piece), rand));
		return ChunkRenderTypeSet.union(types);
	}

	// They're moved about, so none of their faces can be culled: all are unsided.
	@Override
	public List<BakedQuad> quads(List<AmalgamPiece> pieces, @Nullable Direction side, RandomSource rand, @Nullable RenderType renderType) {
		if (side != null)
			return List.of();
		List<BakedQuad> all = new ArrayList<>();
		for (AmalgamPiece piece : pieces)
			if (kind.isInstance(piece) && (renderType == null || renderTypes(kind.cast(piece), rand).contains(renderType)))
				all.addAll(placed(kind.cast(piece), renderType));
		return all;
	}

	// Where only the outside cracks, that's the faces that reach the model's top or bottom.
	@Override
	public List<BakedQuad> crackedFaces(AmalgamPiece piece) {
		if (!kind.isInstance(piece))
			return List.of();
		List<BakedQuad> quads = placed(kind.cast(piece), null);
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
			float y = Float.intBitsToFloat(quad.getVertices()[v * IQuadTransformer.STRIDE + IQuadTransformer.POSITION + 1]);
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
		TextureAtlasSprite sprite = modelOf.apply(kind.cast(piece)).getParticleIcon(ModelData.EMPTY);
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
