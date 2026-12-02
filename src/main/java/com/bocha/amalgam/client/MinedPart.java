package com.bocha.amalgam.client;

import javax.annotation.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * For an amalgam, whose pieces are mined one at a time: which piece is being mined, so the cracks of mining (see
 * {@link PieceCracks}) go on just that piece. It's the one where the miner is looking.
 */
final class MinedPart {
	private MinedPart() {
	}

	/**
	 * Where in this space someone mining it is looking: this player's cursor while they mine it, or else another player
	 * whose line of sight meets it (the game doesn't say who's mining a block, only how far along). Null if nobody is
	 * looking at it.
	 */
	@Nullable
	static Vec3 point(BlockPos pos) {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.level == null)
			return null;
		if (minecraft.gameMode != null && minecraft.gameMode.isDestroying() && minecraft.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
				&& hit.getBlockPos().equals(pos))
			return hit.getLocation();
		VoxelShape shape = minecraft.level.getBlockState(pos).getShape(minecraft.level, pos);
		for (Player player : minecraft.level.players()) {
			if (player == minecraft.player)
				continue;
			Vec3 eye = player.getEyePosition();
			BlockHitResult hit = shape.clip(eye, eye.add(player.getViewVector(1.0F).scale(player.blockInteractionRange() + 1.0)), pos);
			if (hit != null)
				return hit.getLocation();
		}
		return null;
	}
}
