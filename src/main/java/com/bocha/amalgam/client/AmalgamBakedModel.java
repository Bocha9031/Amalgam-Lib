package com.bocha.amalgam.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nullable;

import org.joml.Vector3f;

import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.SimpleModelWrapper;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.geometry.QuadCollection;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.model.DynamicBlockStateModel;
import net.neoforged.neoforge.model.data.ModelData;

import com.bocha.amalgam.AmalgamBlock;
import com.bocha.amalgam.piece.AmalgamPiece;
import com.bocha.amalgam.piece.Turning;
import com.bocha.amalgam.AmalgamBlockEntity;

/**
 * An amalgam's model, which draws the pieces in its space, each kind with its own model (see {@link PieceModel}). They're
 * baked into the chunk like any block instead of being drawn again every frame. The block entity hands over the pieces
 * as model data; what a model can't show is drawn by {@link AmalgamRenderer}. The amalgam's own model has nothing in it.
 * <p>
 * The game draws the cracks of mining over a block's model without saying where it is, so the model has no pieces to
 * give then and the game's cracks over the whole block are left off. They're drawn over just the piece being mined
 * instead (see PieceCracks).
 */
final class AmalgamBakedModel implements DynamicBlockStateModel {
	private final BlockStateModel original;
	private final List<PieceModel> kinds;
	/** The quads of each look of turned piece, by kind, worked out once (see turned). */
	private final Map<List<Object>, List<BakedQuad>> turnedQuads = new ConcurrentHashMap<>();
	/** Each look's bits (see bitsOf), empty for a look nothing draws. */
	private final Map<Object, Optional<Bits>> particles = new ConcurrentHashMap<>();

	AmalgamBakedModel(BlockStateModel original, List<PieceModel> kinds) {
		this.original = original;
		this.kinds = List.copyOf(kinds);
	}

	private static List<AmalgamPiece> pieces(ModelData data) {
		List<AmalgamPiece> pieces = data.get(AmalgamBlockEntity.PIECES);
		return pieces == null ? List.of() : pieces;
	}

	/** The piece someone is mining, or looking at, among these in the space at {@code pos} (see {@link MinedPart}). */
	@Nullable
	private static AmalgamPiece mined(List<AmalgamPiece> pieces, BlockPos pos) {
		Vec3 point = pieces.isEmpty() ? null : MinedPart.point(pos);
		int index = point == null ? -1 : AmalgamBlock.nearest(pieces, point.subtract(Vec3.atLowerCornerOf(pos)));
		return index < 0 ? null : pieces.get(index);
	}

	// Every side starts from the same seed, so a model that picks between looks picks the same one for all of them.
	private QuadCollection quads(List<AmalgamPiece> pieces, long seed) {
		List<AmalgamPiece> still = new ArrayList<>(pieces.size()), turned = new ArrayList<>();
		for (AmalgamPiece piece : pieces)
			(Turning.of(piece).isNone() ? still : turned).add(piece);
		QuadCollection.Builder all = new QuadCollection.Builder();
		if (!still.isEmpty()) {
			RandomSource rand = RandomSource.create(seed);
			for (Direction side : Direction.values()) {
				rand.setSeed(seed);
				for (PieceModel kind : kinds)
					for (BakedQuad quad : kind.quads(still, side, rand))
						all.addCulledFace(side, quad);
			}
			rand.setSeed(seed);
			for (PieceModel kind : kinds)
				for (BakedQuad quad : kind.quads(still, null, rand))
					all.addUnculledFace(quad);
		}
		// A turned piece could face any way, so none of its faces are culled.
		for (int kind = 0; kind < kinds.size(); kind++)
			for (AmalgamPiece piece : turned)
				for (BakedQuad quad : turned(kind, piece))
					all.addUnculledFace(quad);
		return all.build();
	}

	/**
	 * One turned piece's quads from one kind's model (none if it's another kind), every side of them, turned about its
	 * pivot: drawn by itself, then turned, so any kind's model can be.
	 */
	private List<BakedQuad> turned(int kind, AmalgamPiece piece) {
		return turnedQuads.computeIfAbsent(List.of(kind, piece.look()), key -> {
			PieceModel model = kinds.get(kind);
			List<AmalgamPiece> one = List.of(piece);
			RandomSource rand = RandomSource.create(42L);
			List<BakedQuad> quads = new ArrayList<>(model.quads(one, null, rand));
			for (Direction side : Direction.values())
				quads.addAll(model.quads(one, side, rand));
			return quads.isEmpty() ? List.of() : List.copyOf(TurnedQuads.turn(quads, Turning.of(piece)));
		});
	}

	@Override
	public void collectParts(BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random, List<BlockStateModelPart> parts) {
		List<AmalgamPiece> pieces = pieces(level.getModelData(pos));
		if (pieces.isEmpty())
			return;
		// Chunks are built away from the main thread, where who's looking at what can't be asked, so this part's own texture
		// for bits is the plain one. The game asks the model for that instead (see particleMaterial).
		parts.add(new SimpleModelWrapper(quads(pieces, state.getSeed(pos)), true, original.particleMaterial()));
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
				return new Cracked(TurnedQuads.turn(faces, Turning.of(piece)), kind.crackSpreads(piece), seeThrough(kind, piece));
		}
		return null;
	}

	private static boolean seeThrough(PieceModel kind, AmalgamPiece piece) {
		RandomSource rand = RandomSource.create(42L);
		List<AmalgamPiece> one = List.of(piece);
		for (BakedQuad quad : kind.quads(one, null, rand))
			if (quad.materialInfo().layer().translucent())
				return true;
		for (Direction side : Direction.values())
			for (BakedQuad quad : kind.quads(one, side, rand))
				if (quad.materialInfo().layer().translucent())
					return true;
		return false;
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
			if (quad.materialInfo().isTinted())
				continue;
			double area = area(quad);
			if (biggest == null || area > biggestArea) {
				biggest = quad;
				biggestArea = area;
			}
		}
		if (biggest == null)
			return Optional.empty();
		// Quads keep their colour as ARGB.
		return Optional.of(new Bits(biggest.materialInfo().sprite(), biggest.bakedColors().color(0)));
	}

	/** A quad's area, in blocks squared: its corners are a parallelogram, so it's the cross product of two sides. */
	private static double area(BakedQuad quad) {
		Vector3f[] corners = new Vector3f[3];
		for (int v = 0; v < 3; v++)
			corners[v] = new Vector3f(quad.position(v == 2 ? 3 : v));
		return new Vector3f(corners[1]).sub(corners[0]).cross(new Vector3f(corners[2]).sub(corners[0])).length();
	}

	// Which layers it's drawn in, and whether anything moves, come from its pieces' quads.
	@Override
	public int materialFlags(BlockAndTintGetter level, BlockPos pos, BlockState state) {
		List<AmalgamPiece> pieces = pieces(level.getModelData(pos));
		int flags = 0;
		for (BakedQuad quad : quads(pieces, state.getSeed(pos)).getAll())
			flags |= quad.materialInfo().flags();
		return flags;
	}

	// The bits that fly off are drawn per piece (see AmalgamParticles); anything else that wants the block's texture (bits
	// kicked up running over it) gets the piece being mined, or the first.
	@Override
	public Material.Baked particleMaterial(BlockAndTintGetter level, BlockPos pos, BlockState state) {
		List<AmalgamPiece> pieces = pieces(level.getModelData(pos));
		AmalgamPiece piece = mined(pieces, pos);
		if (piece == null && !pieces.isEmpty())
			piece = pieces.getFirst();
		TextureAtlasSprite sprite = piece == null ? null : particleOf(piece);
		return sprite != null ? new Material.Baked(sprite, false) : original.particleMaterial(level, pos, state);
	}

	// Without a place to look at, there are no pieces: only the amalgam's own (empty) model.
	@Override
	@Deprecated
	public Material.Baked particleMaterial() {
		return original.particleMaterial();
	}

	@Override
	@Deprecated
	public int materialFlags() {
		return original.materialFlags();
	}
}
