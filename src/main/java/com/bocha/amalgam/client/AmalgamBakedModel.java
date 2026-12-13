package com.bocha.amalgam.client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nullable;

import org.joml.Vector3f;

import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.IQuadTransformer;
import net.neoforged.neoforge.client.model.data.ModelData;

import com.bocha.amalgam.AmalgamBlock;
import com.bocha.amalgam.piece.AmalgamPiece;
import com.bocha.amalgam.piece.Turning;
import com.bocha.amalgam.AmalgamBlockEntity;

/**
 * An amalgam's model, which draws the pieces in its space, each kind with its own model (see {@link PieceModel}). They're
 * baked into the chunk like any block instead of being drawn again every frame. The block entity hands over the pieces
 * as model data; what a model can't show is drawn by {@link AmalgamRenderer}. The amalgam's own model has nothing in it.
 */
final class AmalgamBakedModel extends BakedModelWrapper<BakedModel> {
	private final List<PieceModel> kinds;
	/** The quads of each look of turned piece, by kind and layer (null for every layer), worked out once (see turned). */
	private final Map<List<Object>, List<BakedQuad>> turnedQuads = new ConcurrentHashMap<>();
	/** Each look's bits (see bitsOf), empty for a look nothing draws. */
	private final Map<Object, Optional<Bits>> particles = new ConcurrentHashMap<>();

	AmalgamBakedModel(BakedModel original, List<PieceModel> kinds) {
		super(original);
		this.kinds = List.copyOf(kinds);
	}

	private static List<AmalgamPiece> pieces(ModelData data) {
		List<AmalgamPiece> pieces = data.get(AmalgamBlockEntity.PIECES);
		return pieces == null ? List.of() : pieces;
	}

	/** The piece someone is mining, or looking at, among these in the space the data is for (see {@link MinedPart}). */
	@Nullable
	private static AmalgamPiece mined(List<AmalgamPiece> pieces, ModelData data) {
		BlockPos pos = data.get(AmalgamBlockEntity.POS);
		Vec3 point = pos == null || pieces.isEmpty() ? null : MinedPart.point(pos);
		int index = point == null ? -1 : AmalgamBlock.nearest(pieces, point.subtract(Vec3.atLowerCornerOf(pos)));
		return index < 0 ? null : pieces.get(index);
	}

	@Override
	public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand, ModelData data, @Nullable RenderType renderType) {
		List<AmalgamPiece> pieces = pieces(data);
		if (pieces.isEmpty())
			return List.of();
		// No layer while the space is being mined: this is the game drawing its cracks over the whole block. They're drawn
		// over just the piece being mined instead (see PieceCracks).
		if (renderType == null) {
			BlockPos pos = data.get(AmalgamBlockEntity.POS);
			if (pos != null && PieceCracks.stage(pos) >= 0)
				return List.of();
		}
		List<AmalgamPiece> still = new ArrayList<>(pieces.size()), turned = new ArrayList<>();
		for (AmalgamPiece piece : pieces)
			(Turning.of(piece).isNone() ? still : turned).add(piece);
		List<BakedQuad> all = new ArrayList<>();
		for (int kind = 0; kind < kinds.size(); kind++) {
			if (!still.isEmpty())
				all.addAll(kinds.get(kind).quads(still, side, rand, renderType));
			// A turned piece could face any way, so none of its faces are culled: they're all unsided.
			if (side == null)
				for (AmalgamPiece piece : turned)
					all.addAll(turned(kind, piece, renderType));
		}
		return all;
	}

	/**
	 * One turned piece's quads from one kind's model (none if it's another kind), every side of them, in one layer (or
	 * every layer for a null one), turned about its pivot: drawn by itself, then turned, so any kind's model can be.
	 */
	private List<BakedQuad> turned(int kind, AmalgamPiece piece, @Nullable RenderType renderType) {
		return turnedQuads.computeIfAbsent(Arrays.asList(kind, piece.look(), renderType), key -> {
			PieceModel model = kinds.get(kind);
			List<AmalgamPiece> one = List.of(piece);
			RandomSource rand = RandomSource.create(42L);
			List<BakedQuad> quads = new ArrayList<>(model.quads(one, null, rand, renderType));
			for (Direction side : Direction.values())
				quads.addAll(model.quads(one, side, rand, renderType));
			return quads.isEmpty() ? List.of() : List.copyOf(TurnedQuads.turn(quads, Turning.of(piece)));
		});
	}

	/**
	 * The faces of a piece that the cracks of mining go on, whether they spread over them (see {@link PieceModel}), and
	 * whether any of the piece is drawn see-through.
	 */
	record Cracked(List<BakedQuad> faces, boolean spreads, boolean seeThrough) {
	}

	/** Where the cracks of mining a piece go, turned with it, or null if no model draws it. */
	@Nullable
	Cracked cracked(AmalgamPiece piece) {
		for (PieceModel kind : kinds) {
			List<BakedQuad> faces = kind.crackedFaces(piece);
			if (!faces.isEmpty())
				return new Cracked(TurnedQuads.turn(faces, Turning.of(piece)), kind.crackSpreads(piece),
						kind.renderTypes(List.of(piece), RandomSource.create(42L)).contains(RenderType.translucent()));
		}
		return null;
	}

	/** What the bits a piece breaks into look like: a texture, and the colour it's tinted (ARGB). */
	record Bits(TextureAtlasSprite sprite, int color) {
	}

	/**
	 * What the bits a piece breaks into look like: its model's particle texture if it has one, otherwise the texture on its model's biggest face, in that face's colour, so
	 * they're whatever the model is actually drawn with: the glass of a phial (its essentia is inside it, so smaller),
	 * the paper of a label, a crystal in its aspect's colour. Null if no model draws it. Worked out once for each look.
	 */
	@Nullable
	Bits bitsOf(AmalgamPiece piece) {
		return particles.computeIfAbsent(piece.look(), look -> {
			// What its model says (its "particle" texture) comes before what's on its faces.
			for (PieceModel kind : kinds) {
				TextureAtlasSprite sprite = kind.particle(piece);
				if (sprite != null)
					return Optional.of(new Bits(sprite, kind.particleColor(piece)));
			}
			Cracked cracked = cracked(piece);
			return cracked == null ? Optional.empty() : biggestFace(cracked.faces());
		}).orElse(null);
	}

	/** The texture of the bits a piece breaks into (see {@link #bitsOf}), or null if no model draws it. */
	@Nullable
	TextureAtlasSprite particleOf(AmalgamPiece piece) {
		Bits bits = bitsOf(piece);
		return bits == null ? null : bits.sprite();
	}

	private static Optional<Bits> biggestFace(List<BakedQuad> quads) {
		BakedQuad biggest = null;
		double biggestArea = 0.0;
		for (BakedQuad quad : quads) {
			if (quad.isTinted())
				continue;
			double area = area(quad);
			if (biggest == null || area > biggestArea) {
				biggest = quad;
				biggestArea = area;
			}
		}
		if (biggest == null)
			return Optional.empty();
		// Quads keep their colour the other way round (ABGR).
		int abgr = biggest.getVertices()[IQuadTransformer.COLOR];
		int argb = abgr & 0xFF000000 | (abgr & 0xFF) << 16 | abgr & 0xFF00 | abgr >> 16 & 0xFF;
		return Optional.of(new Bits(biggest.getSprite(), argb));
	}

	/** A quad's area, in blocks squared: its corners are a parallelogram, so it's the cross product of two sides. */
	private static double area(BakedQuad quad) {
		int[] vertices = quad.getVertices();
		Vector3f[] corners = new Vector3f[3];
		for (int v = 0; v < 3; v++) {
			int at = (v == 2 ? 3 : v) * IQuadTransformer.STRIDE + IQuadTransformer.POSITION;
			corners[v] = new Vector3f(Float.intBitsToFloat(vertices[at]), Float.intBitsToFloat(vertices[at + 1]), Float.intBitsToFloat(vertices[at + 2]));
		}
		return new Vector3f(corners[1]).sub(corners[0]).cross(new Vector3f(corners[2]).sub(corners[0])).length();
	}

	@Override
	public ChunkRenderTypeSet getRenderTypes(BlockState state, RandomSource rand, ModelData data) {
		List<AmalgamPiece> pieces = pieces(data);
		if (pieces.isEmpty())
			return ChunkRenderTypeSet.none();
		List<ChunkRenderTypeSet> all = new ArrayList<>(kinds.size());
		for (PieceModel kind : kinds)
			all.add(kind.renderTypes(pieces, rand));
		return ChunkRenderTypeSet.union(all);
	}

	// The bits that fly off are drawn per piece (see AmalgamParticles); anything else that wants the block's texture (bits
	// kicked up running over it) gets the piece being mined, or the first.
	@Override
	public TextureAtlasSprite getParticleIcon(ModelData data) {
		List<AmalgamPiece> pieces = pieces(data);
		AmalgamPiece piece = mined(pieces, data);
		if (piece == null && !pieces.isEmpty())
			piece = pieces.getFirst();
		TextureAtlasSprite sprite = piece == null ? null : particleOf(piece);
		return sprite != null ? sprite : super.getParticleIcon(data);
	}
}
