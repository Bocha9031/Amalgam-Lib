package com.bocha.amalgam.piece;

import net.minecraft.resources.ResourceLocation;
import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.phys.BlockHitResult;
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

	/** Which kind of piece this is, as saved (see {@link AmalgamPieces}). */
	ResourceLocation kind();

	/** Its hitbox in its space. */
	VoxelShape shape();

	/** What of it is solid. Nothing, unless it says otherwise. */
	default VoxelShape collisionShape() {
		return Shapes.empty();
	}

	/** Whether it has something to hold on to, or stand on, in the space at {@code pos}. */
	boolean isSupported(LevelReader level, BlockPos pos);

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
	 * Client: what else goes on its {@link #item} when it's Ctrl-picked in creative, which picks a block with its data.
	 * Only the picked piece's own data goes on it, never the rest of the space. Nothing by default.
	 */
	default void addPickedData(DataComponentMap.Builder components) {
	}

	/**
	 * How much light it adds to what its space gives off, in light levels, which can be part of one: the space's together
	 * is rounded up, and capped at 15. None by default.
	 */
	default float lightEmission() {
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
	 * What its model needs to draw it: two pieces drawn the same have equal looks, so the chunk is only drawn again when
	 * a look changes. The piece itself, unless it holds more than it shows (a label's writing).
	 */
	default Object look() {
		return this;
	}

	/**
	 * Right-clicking it with an item. It's {@code index} in {@code space}. Passing lets the block's own use, then the item's,
	 * have their turn.
	 */
	default ItemInteractionResult useItemOn(AmalgamBlockEntity space, int index, ItemStack stack, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
	}

	/**
	 * Right-clicking it when the item in hand didn't do anything to it. {@code hit} is where it was clicked, in the world, for
	 * a piece whose parts do different things (which book on a shelf).
	 */
	default InteractionResult useWithoutItem(AmalgamBlockEntity space, int index, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		return InteractionResult.PASS;
	}

	/** Saves what it is into the tag (its kind is saved alongside, see {@link AmalgamPieces}). */
	void save(CompoundTag tag, HolderLookup.Provider registries);
}
