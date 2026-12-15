package com.bocha.amalgam.piece;

import net.minecraft.resources.ResourceLocation;
import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import com.bocha.amalgam.AmalgamBlock;
import com.bocha.amalgam.AmalgamBlockEntity;

/**
 * Something an amalgam holds (see {@link AmalgamBlock}): a label, a glass phial. Each kind is placed on its own grid,
 * with its own hitbox, and goes in as long as that hitbox doesn't overlap anything already in the space.
 * <p>
 * Pieces never change: writing on a label or piling another on top puts a new piece in its place.
 */
public interface AmalgamPiece {
	/** Where a piece being placed goes: the space, and the piece. */
	record Placement(BlockPos pos, AmalgamPiece piece) {
	}

	/** Which kind of piece this is: what it's saved as, by the codec registered for it (see {@link AmalgamPieces#register}). */
	ResourceLocation kind();

	/** Its hitbox in its space, as it is before its {@link #turn}: the library turns it. */
	VoxelShape shape();

	/** What of it is solid, before its {@link #turn}. Nothing, unless it says otherwise. */
	default VoxelShape collisionShape() {
		return Shapes.empty();
	}

	/**
	 * How far it's turned, in degrees clockwise looking down, about a vertical line through its pivot ({@link #pivotX},
	 * {@link #pivotZ}). The library turns its hitbox and everything drawn of it by this (its model's quads, its
	 * renderer, the cracks of mining it and the bits it breaks into), so the piece says all of those as they'd be
	 * unturned. None by default. A piece placed facing whoever places it works its turn out with
	 * {@link Turning#towardPlacer}, in 1, 4, 8 or 16 directions.
	 */
	default float turn() {
		return 0.0F;
	}

	/** Where the line it turns about is across x, in pixels: by default, through the middle of its hitbox. */
	default double pivotX() {
		return shape().bounds().getCenter().x * 16.0;
	}

	/** Where the line it turns about is across z, in pixels: by default, through the middle of its hitbox. */
	default double pivotZ() {
		return shape().bounds().getCenter().z * 16.0;
	}

	/**
	 * Whether it has something to hold on to, or stand on, in the space at {@code pos}. For a piece standing on the floor,
	 * {@link #standsOnBlockBelow} is all it takes.
	 */
	boolean isSupported(LevelReader level, BlockPos pos);

	/**
	 * Whether the top of the block below is under some of this part of it, as it's turned: {@code base} is in its own
	 * space, before its turn (its bottom boxes, say). Only its outline seen from above counts, not how high it is: any of
	 * its boxes over the top of the block below holds it up, and a gap between them doesn't. What a piece standing on the
	 * floor needs for {@link #isSupported}, like a torch or a flower pot.
	 */
	default boolean standsOnBlockBelow(LevelReader level, BlockPos pos, VoxelShape base) {
		if (base.isEmpty())
			return false;
		BlockPos below = pos.below();
		VoxelShape top = level.getBlockState(below).getBlockSupportShape(level, below).getFaceShape(Direction.UP);
		VoxelShape outline = Shapes.empty();
		for (AABB box : base.toAabbs())
			outline = Shapes.or(outline, Shapes.create(box.setMinY(0.0).setMaxY(1.0)));
		return Shapes.joinIsNotEmpty(top, Turning.of(this).turn(outline), BooleanOp.AND);
	}

	/** The side of its space it holds on to or stands on, where a change can make it fall off. */
	Direction supportSide();

	SoundType sound();

	/** How long it takes to mine, like a block's hardness. */
	float hardness();

	/**
	 * How big the cracks of mining it are: how many blocks across the game's crack texture is laid. 1, the default, is
	 * the game's own size, a crack pixel to a block pixel; 0.5 is half that. They start in the middle of each face, with
	 * their pixels lined up with the face's edges.
	 */
	default float crackSize() {
		return 1.0F;
	}

	/** Whether a held item is one of this kind: crouching with one takes a piece of this kind off. */
	boolean isKindOf(ItemStack stack);

	/** The item it's taken off as, or picked as (the top one, of a pile). */
	ItemStack item(LevelReader level);

	/**
	 * Client: what else goes on its {@link #item} when it's Ctrl-picked in creative, which picks a block with its data:
	 * {@code tag} is added to the item's own. Only the picked piece's own data goes on it, never the rest of the space.
	 * Nothing by default.
	 */
	default void addPickedData(CompoundTag tag) {
	}

	/**
	 * The light level it gives off, from 0 to 15: its space gives off its brightest piece's, as a lit block would. None by
	 * default.
	 */
	default int lightEmission() {
		return 0;
	}

	/** How many items it's made of: 2 for a pile of labels. */
	default int count() {
		return 1;
	}

	/**
	 * The items it's made of, dropped when it breaks. What it holds is said apart, by {@link #contents}. By default, every
	 * item of a pile, the same ones taking them off one at a time gives: its {@link #item}, then each of what
	 * {@link #withoutTop} leaves in turn, at most {@link #count} of them.
	 */
	default List<ItemStack> drops(LevelReader level) {
		List<ItemStack> drops = new ArrayList<>();
		AmalgamPiece piece = this;
		for (int i = 0; i < Math.max(1, count()) && piece != null; i++) {
			drops.add(piece.item(level));
			piece = piece.withoutTop();
		}
		return drops;
	}

	/**
	 * The items held inside it, like the books on a shelf. They come out however it goes: taken off (into the inventory of
	 * whoever took it), mined (in creative too, like a chest's), fallen, blown up or replaced. Nothing by default. A piece
	 * that keeps its contents inside its own {@link #item}, like a shulker box, says nothing here. Putting another piece in
	 * its place (see AmalgamBlockEntity#set) drops nothing, nor does {@link #withoutTop} leaving something behind.
	 */
	default List<ItemStack> contents() {
		return List.of();
	}

	/** What's left of it once its top item is taken off (the label under a pile's top one), or null for nothing. */
	@Nullable
	default AmalgamPiece withoutTop() {
		return null;
	}

	/**
	 * What its model needs to draw it: two pieces drawn the same, and turned the same way about the same pivot, have equal
	 * looks, so the chunk is only drawn again when a look changes. The piece itself, unless it holds more than it shows (a
	 * label's writing).
	 */
	default Object look() {
		return this;
	}

	/**
	 * Right-clicking it with an item. It's {@code index} in {@code space}. {@code hit} is where it was clicked, for a piece
	 * whose parts do different things (which book on a shelf): turned back, so the point is on its boxes as {@link #shape}
	 * gives them, and the side is the side of it, whichever way it's turned (see {@link Turning#turnBack(BlockHitResult, VoxelShape)}).
	 * Passing lets {@link #useWithoutItem}, then the item's own use, have their turn; failing skips straight to the item's.
	 */
	default InteractionResult useItemOn(AmalgamBlockEntity space, int index, ItemStack stack, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		return InteractionResult.PASS;
	}

	/**
	 * Right-clicking it with the main hand when the item in it didn't do anything to it (passed), {@code hit} turned back
	 * as for {@link #useItemOn}.
	 */
	default InteractionResult useWithoutItem(AmalgamBlockEntity space, int index, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		return InteractionResult.PASS;
	}
}
