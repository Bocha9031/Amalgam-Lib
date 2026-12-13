package com.bocha.amalgam.client;

import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.particle.TerrainParticle;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.client.extensions.common.IClientBlockExtensions;

import com.bocha.amalgam.AmalgamBlock;
import com.bocha.amalgam.piece.AmalgamPiece;
import com.bocha.amalgam.piece.Turning;
import com.bocha.amalgam.AmalgamBlockEntity;

/**
 * The bits that fly off an amalgam come off its pieces, each from its own hitbox and in its own texture: hitting a phial
 * chips bits of glass off that phial, not off the whole space with the labels beside it. The game's own spread over the
 * whole block, in one texture.
 */
final class AmalgamParticles implements IClientBlockExtensions {
	/** The space each bit of a breaking piece stands for, as the game's do: 4 pixels each way, 64 to a whole block. */
	private static final double BIT_VOLUME = 0.25 * 0.25 * 0.25;
	/** The fewest bits a piece breaks into, as the game's smallest blocks do. */
	private static final int FEWEST_BITS = 8;

	/** A bit of a block, in the texture and colour of the piece it came off (a crystal's aspect). */
	private static final class PieceParticle extends TerrainParticle {
		private final Layer layer;

		PieceParticle(ClientLevel level, double x, double y, double z, double xSpeed, double ySpeed, double zSpeed, BlockState state, BlockPos pos, AmalgamBakedModel.Bits bits) {
			super(level, x, y, z, xSpeed, ySpeed, zSpeed, state, pos);
			setSprite(bits.sprite());
			// The game goes by the block's own texture, not this one: bits of something see-through are see-through too.
			layer = Layer.bySprite(bits.sprite());
			rCol *= (bits.color() >> 16 & 0xFF) / 255.0F;
			gCol *= (bits.color() >> 8 & 0xFF) / 255.0F;
			bCol *= (bits.color() & 0xFF) / 255.0F;
		}

		@Override
		public Layer getLayer() {
			return layer;
		}
	}

	@Nullable
	private static AmalgamBakedModel.Bits bits(BlockState state, AmalgamPiece piece) {
		BlockStateModel model = Minecraft.getInstance().getModelManager().getBlockStateModelSet().get(state);
		return model instanceof AmalgamBakedModel amalgam ? amalgam.bitsOf(piece) : null;
	}

	/** Somewhere between {@code min} and {@code max}, a little in from each, like the game's own bits. */
	private static double within(RandomSource random, double min, double max) {
		double margin = Math.min(0.1, (max - min) / 4.0);
		return min + margin + random.nextDouble() * (max - min - 2.0 * margin);
	}

	// Hitting a piece chips bits off the face of it that was hit, the same way the game does off a block.
	@Override
	public boolean addHitEffects(BlockState state, Level level, HitResult target, ParticleEngine manager) {
		if (!(target instanceof BlockHitResult hit) || !(level instanceof ClientLevel client) || !(level.getBlockEntity(hit.getBlockPos()) instanceof AmalgamBlockEntity space))
			return false;
		int index = AmalgamBlock.pieceAt(space, hit.getLocation());
		if (index < 0)
			return false;
		AmalgamPiece piece = space.piece(index);
		AmalgamBakedModel.Bits bits = bits(state, piece);
		if (bits == null)
			return false;
		BlockPos pos = hit.getBlockPos();
		AABB box = Turning.of(piece).bounds(piece.shape()).move(pos);
		RandomSource random = level.getRandom();
		double x = within(random, box.minX, box.maxX), y = within(random, box.minY, box.maxY), z = within(random, box.minZ, box.maxZ);
		switch (hit.getDirection()) {
			case DOWN -> y = box.minY - 0.1;
			case UP -> y = box.maxY + 0.1;
			case NORTH -> z = box.minZ - 0.1;
			case SOUTH -> z = box.maxZ + 0.1;
			case WEST -> x = box.minX - 0.1;
			case EAST -> x = box.maxX + 0.1;
		}
		manager.add(new PieceParticle(client, x, y, z, 0.0, 0.0, 0.0, state, pos, bits).setPower(0.2F).scale(0.6F));
		return true;
	}

	// Breaking the block bursts every piece left in it.
	@Override
	public boolean addDestroyEffects(BlockState state, Level level, BlockPos pos, ParticleEngine manager) {
		if (!(level instanceof ClientLevel client) || !(level.getBlockEntity(pos) instanceof AmalgamBlockEntity space) || space.size() == 0)
			return false;
		for (AmalgamPiece piece : space.pieces())
			burst(client, pos, state, piece, manager);
		return true;
	}

	/**
	 * One piece breaking: its bits, in its own texture, fly out from its middle. It gets as many as the game gives a
	 * breaking block of its size, and at least as many as its smallest blocks (a flower pot's), spread over its boxes by
	 * how big each is. They're laid out over it unturned, then turned with it.
	 */
	static void burst(ClientLevel level, BlockPos pos, BlockState state, AmalgamPiece piece, ParticleEngine manager) {
		AmalgamBakedModel.Bits bits = bits(state, piece);
		VoxelShape shape = piece.shape();
		if (bits == null || shape.isEmpty())
			return;
		List<AABB> boxes = shape.toAabbs();
		double volume = 0.0;
		for (AABB box : boxes)
			volume += volume(box);
		AABB bounds = shape.bounds();
		Turning turning = Turning.of(piece);
		Vec3 corner = Vec3.atLowerCornerOf(pos);
		RandomSource random = level.getRandom();
		int count = Math.max(FEWEST_BITS, (int) Math.round(volume / BIT_VOLUME));
		for (int n = 0; n < count; n++) {
			// Somewhere in a box picked by how big it is.
			double pick = random.nextDouble() * volume;
			AABB box = boxes.getLast();
			for (AABB each : boxes) {
				pick -= volume(each);
				if (pick < 0.0) {
					box = each;
					break;
				}
			}
			Vec3 at = new Vec3(Mth.lerp(random.nextDouble(), box.minX, box.maxX), Mth.lerp(random.nextDouble(), box.minY, box.maxY),
					Mth.lerp(random.nextDouble(), box.minZ, box.maxZ));
			// Out from the piece's middle, each way by how far across it it is, as the game's go out across a block.
			Vec3 out = new Vec3(across(at.x, bounds.minX, bounds.maxX), across(at.y, bounds.minY, bounds.maxY), across(at.z, bounds.minZ, bounds.maxZ));
			Vec3 from = turning.turn(at), speed = turning.turn(at.add(out)).subtract(from);
			Vec3 world = from.add(corner);
			manager.add(new PieceParticle(level, world.x, world.y, world.z, speed.x, speed.y, speed.z, state, pos, bits));
		}
	}

	private static double volume(AABB box) {
		return box.getXsize() * box.getYsize() * box.getZsize();
	}

	/** How far across from {@code min} to {@code max} a point is, from -0.5 to 0.5: none for no width. */
	private static double across(double at, double min, double max) {
		return max > min ? (at - min) / (max - min) - 0.5 : 0.0;
	}
}
