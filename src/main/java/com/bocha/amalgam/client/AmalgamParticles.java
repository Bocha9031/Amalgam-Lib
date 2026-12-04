package com.bocha.amalgam.client;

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
import net.neoforged.neoforge.client.extensions.common.IClientBlockExtensions;

import com.bocha.amalgam.AmalgamBlock;
import com.bocha.amalgam.piece.AmalgamPiece;
import com.bocha.amalgam.AmalgamBlockEntity;

/**
 * The bits that fly off an amalgam come off its pieces, each from its own hitbox and in its own texture: hitting a phial
 * chips bits of glass off that phial, not off the whole space with the labels beside it. The game's own spread over the
 * whole block, in one texture.
 */
final class AmalgamParticles implements IClientBlockExtensions {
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
		AABB box = piece.shape().bounds().move(pos);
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
	 * One piece breaking: its bits, in its own texture, fill its own hitbox the way the game's fill a breaking block's, and
	 * fly out from its middle.
	 */
	static void burst(ClientLevel level, BlockPos pos, BlockState state, AmalgamPiece piece, ParticleEngine manager) {
		AmalgamBakedModel.Bits bits = bits(state, piece);
		if (bits == null)
			return;
		piece.shape().forAllBoxes((x1, y1, z1, x2, y2, z2) -> {
			double width = Math.min(1.0, x2 - x1), height = Math.min(1.0, y2 - y1), depth = Math.min(1.0, z2 - z1);
			int across = Math.max(2, Mth.ceil(width / 0.25)), up = Math.max(2, Mth.ceil(height / 0.25)), along = Math.max(2, Mth.ceil(depth / 0.25));
			for (int i = 0; i < across; i++) {
				for (int j = 0; j < up; j++) {
					for (int k = 0; k < along; k++) {
						double fx = (i + 0.5) / across, fy = (j + 0.5) / up, fz = (k + 0.5) / along;
						manager.add(new PieceParticle(level, pos.getX() + x1 + fx * width, pos.getY() + y1 + fy * height, pos.getZ() + z1 + fz * depth, fx - 0.5, fy - 0.5,
								fz - 0.5, state, pos, bits));
					}
				}
			}
		});
	}
}
