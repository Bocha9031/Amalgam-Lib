package com.bocha.amalgam.placing;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.function.Predicate;

import javax.annotation.Nullable;

import com.google.common.collect.Lists;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.pattern.BlockInWorld;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.player.UseItemOnBlockEvent;

import com.bocha.amalgam.Amalgam;
import com.bocha.amalgam.piece.AmalgamPiece;
import com.bocha.amalgam.piece.DataPiece;
import com.bocha.amalgam.piece.PieceDefinition;

/**
 * Putting things down by right-clicking with an item that isn't their own block item, usually another mod's. Mods say
 * what each item places here, during setup; items named by a data definition (see {@link PieceDefinition}) need nothing said.
 * <p>
 * This runs where the item's own right-click on a block would: the clicked block already had its turn (a jar taking a
 * brace, a workbench opening), so it places like a vanilla block item, and clicking the air still uses the item as
 * normal.
 */
public final class AmalgamPlacing {
	/** Puts down what an item places, using it up. */
	@FunctionalInterface
	public interface Placer {
		InteractionResult place(BlockPlaceContext context);
	}

	private record Placed(Placer placer, boolean crouchOnly, Predicate<ItemStack> alsoAccepts) {
	}

	private static final Map<Item, Placed> ITEMS = new ConcurrentHashMap<>();
	private static final List<Predicate<UseOnContext>> LEAVE_TO_ITEM = new CopyOnWriteArrayList<>();
	private static final List<Predicate<UseOnContext>> UNHEARD = new CopyOnWriteArrayList<>();

	private AmalgamPlacing() {
	}

	/**
	 * Has an item place something.
	 *
	 * @param crouchOnly  only while crouching, for an item with a use of its own on blocks
	 * @param alsoAccepts which stacks with data of their own (damage, a name, contents) can be placed as well as plain
	 *                    ones: only say so for what gives that data back
	 */
	public static void register(Item item, Placer placer, boolean crouchOnly, Predicate<ItemStack> alsoAccepts) {
		ITEMS.put(item, new Placed(placer, crouchOnly, alsoAccepts));
	}

	/**
	 * Has an item put a piece in an amalgam. Where it goes is worked out by {@code placement} before placing, which uses
	 * the item up: the last one in a stack has nothing left to read. A null placement places nothing.
	 *
	 * @param alsoAccepts as for {@link #register}
	 */
	public static void registerPiece(Item item, Predicate<ItemStack> alsoAccepts, Function<BlockPlaceContext, AmalgamPiece.Placement> placement) {
		register(item, context -> Amalgam.BLOCK.get().placePiece(context, placement.apply(context)), false, alsoAccepts);
	}

	/** Has a plain stack of an item put a piece in an amalgam. */
	public static void registerPiece(Item item, Function<BlockPlaceContext, AmalgamPiece.Placement> placement) {
		registerPiece(item, stack -> false, placement);
	}

	/** Uses of registered items to leave alone, so the item does what it does itself (a phial filling from a jar). */
	public static void leaveToItem(Predicate<UseOnContext> use) {
		LEAVE_TO_ITEM.add(use);
	}

	/**
	 * Uses where the client doesn't expect a placement, because the server alone decides it (see {@link #leaveToItem}
	 * answering differently on each side): the server then plays the place sound to the player too.
	 */
	public static void unheard(Predicate<UseOnContext> use) {
		UNHEARD.add(use);
	}

	public static void onUseItemOnBlock(UseItemOnBlockEvent event) {
		if (event.getUsePhase() != UseItemOnBlockEvent.UsePhase.ITEM_AFTER_BLOCK)
			return;
		UseOnContext context = event.getUseOnContext();
		ItemStack stack = context.getItemInHand();
		Level level = context.getLevel();
		Placed placed = ITEMS.get(stack.getItem());
		// Then the pieces defined in data, which are only known once a world is loaded.
		PieceDefinition defined = null;
		if (placed == null) {
			Optional<Holder.Reference<PieceDefinition>> definition = PieceDefinition.forItem(level.registryAccess(), stack.getItem());
			if (definition.isEmpty())
				return;
			defined = definition.get().value();
			// One that keeps data gives any stack back as it was put down.
			boolean keepsData = defined.keepsData();
			placed = new Placed(placeContext -> Amalgam.BLOCK.get().placePiece(placeContext, DataPiece.placement(placeContext, definition.get())), defined.crouchOnly(), any -> keepsData);
		}
		if (placed.crouchOnly() && (context.getPlayer() == null || !context.getPlayer().isSecondaryUseActive()))
			return;
		for (Predicate<UseOnContext> leave : LEAVE_TO_ITEM)
			if (leave.test(context))
				return;
		// Asked before placing, which can change what the answer is about.
		boolean unheard = UNHEARD.stream().anyMatch(use -> use.test(context));
		InteractionResult result = place(context, placed);
		if (unheard && !level.isClientSide && result.consumesAction() && context.getPlayer() != null) {
			BlockPos at = new BlockPlaceContext(context).getClickedPos();
			SoundType sound = defined != null ? defined.soundType() : level.getBlockState(at).getSoundType(level, at, context.getPlayer());
			context.getPlayer().playNotifySound(sound.getPlaceSound(), SoundSource.BLOCKS, (sound.getVolume() + 1.0F) / 2.0F, sound.getPitch() * 0.8F);
		}
		// A failed placement returns FAIL, like a vanilla block item, so clicking a block never falls through to the
		// item's use-in-air (reading a book). Crouching with an item that only places while crouching never uses it on a
		// block, whatever came of placing it.
		if (placed.crouchOnly() && result == InteractionResult.PASS)
			result = InteractionResult.FAIL;
		if (result != InteractionResult.PASS)
			event.cancelWithResult(toItemResult(result));
	}

	/**
	 * Places using the held item. On the server this mirrors CommonHooks.onPlaceItemIntoWorld (which normally wraps
	 * Item#useOn), so it respects adventure mode and fires NeoForge's block place event for claim/protection mods.
	 */
	private static InteractionResult place(UseOnContext context, Placed placed) {
		ItemStack stack = context.getItemInHand();
		Level level = context.getLevel();
		Player player = context.getPlayer();
		if (player != null && !player.getAbilities().mayBuild && !stack.canPlaceOnBlockInAdventureMode(new BlockInWorld(level, context.getClickedPos(), false)))
			return InteractionResult.PASS;
		// What's placed gives back a plain item, so only plain items can be placed, unless they said otherwise.
		if (!stack.isComponentsPatchEmpty() && !placed.alsoAccepts().test(stack))
			return InteractionResult.FAIL;
		if (level.isClientSide)
			return placed.placer().place(new BlockPlaceContext(context));

		Item item = stack.getItem();
		int size = stack.getCount();
		ItemStack before = stack.copy();
		InteractionResult result;
		level.captureBlockSnapshots = true;
		try {
			result = placed.placer().place(new BlockPlaceContext(context));
		} finally {
			level.captureBlockSnapshots = false;
		}
		List<BlockSnapshot> snapshots = new ArrayList<>(level.capturedBlockSnapshots);
		level.capturedBlockSnapshots.clear();
		if (!result.consumesAction())
			return result;
		// Added to an amalgam that was already there: no block was placed, so there's no place event.
		if (snapshots.isEmpty()) {
			if (player != null)
				player.awardStat(Stats.ITEM_USED.get(item));
			return result;
		}

		// The place event sees the stack as it was before placing.
		int newSize = stack.getCount();
		stack.setCount(size);
		Direction side = context.getClickedFace();
		boolean cancelled = snapshots.size() > 1 ? EventHooks.onMultiBlockPlace(player, snapshots, side) : EventHooks.onBlockPlace(player, snapshots.get(0), side);
		if (cancelled) {
			for (BlockSnapshot snapshot : Lists.reverse(snapshots)) {
				level.restoringBlockSnapshots = true;
				snapshot.restore(snapshot.getFlags() | Block.UPDATE_CLIENTS);
				level.restoringBlockSnapshots = false;
			}
			return InteractionResult.FAIL;
		}

		stack.setCount(newSize);
		if (player != null && stack.isEmpty())
			EventHooks.onPlayerDestroyItem(player, before, context.getHand());
		for (BlockSnapshot snapshot : snapshots) {
			BlockState oldState = snapshot.getState();
			BlockState newState = level.getBlockState(snapshot.getPos());
			newState.onPlace(level, snapshot.getPos(), oldState, false);
			level.markAndNotifyBlock(snapshot.getPos(), level.getChunkAt(snapshot.getPos()), oldState, newState, snapshot.getFlags(), 512);
		}
		if (player != null)
			player.awardStat(Stats.ITEM_USED.get(item));
		return result;
	}

	@Nullable
	private static ItemInteractionResult toItemResult(InteractionResult result) {
		return switch (result) {
			case SUCCESS, SUCCESS_NO_ITEM_USED -> ItemInteractionResult.SUCCESS;
			case CONSUME -> ItemInteractionResult.CONSUME;
			case CONSUME_PARTIAL -> ItemInteractionResult.CONSUME_PARTIAL;
			case PASS -> ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
			case FAIL -> ItemInteractionResult.FAIL;
		};
	}
}
