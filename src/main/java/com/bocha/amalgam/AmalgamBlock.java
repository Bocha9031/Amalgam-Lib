package com.bocha.amalgam;

import com.bocha.amalgam.piece.Spots;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

import javax.annotation.Nullable;

import net.minecraft.advancements.CriteriaTriggers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.client.extensions.common.IClientBlockExtensions;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.network.PacketDistributor;

import com.bocha.amalgam.client.AmalgamClient;
import com.bocha.amalgam.piece.AmalgamPiece;
import com.bocha.amalgam.piece.Turning;
import com.bocha.amalgam.net.PieceBrokenPayload;

/**
 * A space that holds pieces of different kinds side by side: labels on its floor, walls and ceiling, glass phials on its
 * floor (see {@link AmalgamPiece}). The block itself is nothing: how it looks, what its hitbox is, what it sounds like,
 * how quickly it's mined and what it drops all come from the pieces in it, kept in its block entity. It's only ever
 * there while something is in it.
 * <p>
 * Its block state only says how much light it gives off, that of its brightest piece ({@link #LIGHT}, see
 * {@link AmalgamPiece#lightEmission()}). That has to be in the block state rather than worked out from the block entity:
 * the server works out light away from the main thread, where it can't see block entities.
 * <p>
 * Pieces are put in by items (see {@link com.bocha.amalgam.placing.AmalgamPlacing}), each kind on its own
 * grid, as long as it doesn't overlap anything already there. Each piece needs its own support; anything that loses it
 * falls off, while the rest stays. With more than one piece in the space, mining or crouch right-clicking takes off just
 * the one being looked at.
 */
public class AmalgamBlock extends Block implements EntityBlock {
	/**
	 * How long the block takes to mine as a block; each piece is mined in its own time instead (see
	 * {@link AmalgamPiece#hardness()}).
	 */
	private static final float HARDNESS = 1.0F;
	/** The light the space gives off, its brightest piece's, kept up to date by its block entity. */
	public static final IntegerProperty LIGHT = IntegerProperty.create("light", 0, 15);

	// What's solid depends on the block entity, so the shape is marked dynamic, or the game would work the collision box
	// out once, without one, and keep using that. Drops are the pieces themselves (see getDrops), so it has no loot table.
	public AmalgamBlock() {
		super(BlockBehaviour.Properties.of().sound(SoundType.GLASS).strength(HARDNESS, 10f).dynamicShape().noOcclusion().noLootTable()
				.isRedstoneConductor((bs, br, bp) -> false).lightLevel(state -> state.getValue(LIGHT)));
		registerDefaultState(stateDefinition.any().setValue(LIGHT, 0));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(LIGHT);
	}

	/** The state for a space giving off this much light (capped at full). */
	public BlockState withLight(BlockState state, int light) {
		return state.setValue(LIGHT, Mth.clamp(light, 0, 15));
	}

	@Override
	public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new AmalgamBlockEntity(pos, state);
	}

	// The bits that fly off it come off its pieces (see AmalgamParticles). Only ever called on the client, so the client
	// class it calls is never loaded on a dedicated server.
	@Override
	public void initializeClient(Consumer<IClientBlockExtensions> consumer) {
		consumer.accept(AmalgamClient.blockExtensions());
	}

	@Nullable
	private static AmalgamBlockEntity space(BlockGetter level, BlockPos pos) {
		return level.getBlockEntity(pos) instanceof AmalgamBlockEntity space ? space : null;
	}

	// Pieces

	/**
	 * Which of these pieces a point is on ({@code local}, relative to their space): the one whose hitbox is nearest it,
	 * each as it's turned, or -1 for no pieces.
	 */
	public static int nearest(List<AmalgamPiece> pieces, Vec3 local) {
		int nearest = -1;
		double nearestDistance = Double.MAX_VALUE;
		for (int i = 0; i < pieces.size(); i++) {
			AmalgamPiece piece = pieces.get(i);
			// Turning the point back onto the piece as it is unturned measures to its turned hitbox exactly.
			double distance = piece.shape().bounds().distanceToSqr(Turning.of(piece).turnBack(local));
			if (distance < nearestDistance) {
				nearest = i;
				nearestDistance = distance;
			}
		}
		return nearest;
	}

	/** Which piece of the space a point (in the world) is on, or -1 for an empty space. */
	public static int pieceAt(AmalgamBlockEntity space, Vec3 point) {
		return nearest(space.pieces(), point.subtract(Vec3.atLowerCornerOf(space.getBlockPos())));
	}

	/**
	 * Where a player's line of sight meets this shape (in the space at {@code pos}), or failing that the point along it
	 * closest to the middle of the space: the server's idea of where they look can be a little behind their screen.
	 */
	private static Vec3 aimedPoint(VoxelShape shape, BlockPos pos, Player player) {
		Vec3 eye = player.getEyePosition();
		Vec3 look = player.getViewVector(1.0F);
		BlockHitResult hit = shape.clip(eye, eye.add(look.scale(player.getBlockReach() + 1.0)), pos);
		if (hit != null)
			return hit.getLocation();
		return eye.add(look.scale(Math.max(0.0, Vec3.atCenterOf(pos).subtract(eye).dot(look))));
	}

	/** Which piece a player is looking at, or -1 for an empty space. */
	private static int targetedPiece(AmalgamBlockEntity space, BlockPos pos, Player player) {
		return pieceAt(space, aimedPoint(space.shape(), pos, player));
	}

	/**
	 * Where a piece on a grid of spots far apart goes, {@code at} giving the placement for a point aimed at: normally a
	 * pixel past where the cursor hit (see {@link Spots#aimPoint}). On the side of a piece that's often still on
	 * that piece's own spot, or one overlapping it, so if it doesn't fit there, it goes on the first spot further out from
	 * the face that it does fit on, up to half a block off.
	 */
	public static AmalgamPiece.Placement aimOrBeside(BlockPlaceContext context, Function<Vec3, AmalgamPiece.Placement> at) {
		Direction face = context.getClickedFace();
		Vec3 hit = context.getClickLocation();
		Vec3 out = Vec3.atLowerCornerOf(face.getNormal());
		AmalgamPiece.Placement aimed = at.apply(Spots.aimPoint(hit, face));
		Level level = context.getLevel();
		// Just inside what was clicked.
		BlockPos clicked = BlockPos.containing(hit.subtract(out.scale(0.001)));
		if (face.getAxis() == Direction.Axis.Y || !(level.getBlockState(clicked).getBlock() instanceof AmalgamBlock) || fitsAt(aimed, level))
			return aimed;
		for (int pixels = 2; pixels <= 8; pixels++) {
			AmalgamPiece.Placement next = at.apply(hit.add(out.scale(pixels / 16.0)));
			if (fitsAt(next, level))
				return next;
		}
		return aimed;
	}

	private static boolean fitsAt(AmalgamPiece.Placement placement, Level level) {
		return fits(placement.piece(), level, placement.pos(), level.getBlockEntity(placement.pos()) instanceof AmalgamBlockEntity space ? space : null);
	}

	/**
	 * Whether a new piece fits in the space at {@code pos} ({@code space} is what's there, or null for a new space): it
	 * has its support, nothing in the space is in its way, and what of it is solid isn't inside anyone, the same as any
	 * block being placed.
	 */
	public static boolean fits(AmalgamPiece piece, Level level, BlockPos pos, @Nullable AmalgamBlockEntity space) {
		VoxelShape solid = Turning.of(piece).turn(piece.collisionShape());
		return piece.isSupported(level, pos) && (space == null || !space.overlaps(piece, -1))
				&& (solid.isEmpty() || level.isUnobstructed(null, solid.move(pos.getX(), pos.getY(), pos.getZ())));
	}

	/**
	 * Puts a piece in, from the item used as {@code context} describes ({@code placement} is where it goes, worked out by
	 * its kind; null if it can't go anywhere): into the amalgam already in that space, or a new one there if the space can
	 * be built in. Either way only if it fits (see {@link #fits}). Like placing any block: the sound, the item used up.
	 * Into an amalgam that's already there, the server puts it in and the client only checks it would.
	 */
	public InteractionResult placePiece(BlockPlaceContext context, @Nullable AmalgamPiece.Placement placement) {
		if (placement == null)
			return InteractionResult.FAIL;
		Level level = context.getLevel();
		Player player = context.getPlayer();
		ItemStack stack = context.getItemInHand();
		BlockPos pos = placement.pos();
		AmalgamPiece piece = placement.piece();
		BlockState here = level.getBlockState(pos);
		if (here.is(this)) {
			AmalgamBlockEntity space = space(level, pos);
			if (space == null || !fits(piece, level, pos, space))
				return InteractionResult.FAIL;
			if (!level.isClientSide)
				space.add(piece);
		} else {
			if (!here.canBeReplaced(BlockPlaceContext.at(context, pos, context.getClickedFace())) || !fits(piece, level, pos, null))
				return InteractionResult.FAIL;
			if (!level.setBlock(pos, withLight(defaultBlockState(), piece.lightEmission()), Block.UPDATE_ALL_IMMEDIATE))
				return InteractionResult.FAIL;
			AmalgamBlockEntity space = space(level, pos);
			if (space != null)
				space.add(piece);
			if (player instanceof ServerPlayer serverPlayer)
				CriteriaTriggers.PLACED_BLOCK.trigger(serverPlayer, pos, stack);
		}
		SoundType sound = piece.sound();
		level.playSound(player, pos, sound.getPlaceSound(), SoundSource.BLOCKS, (sound.getVolume() + 1.0F) / 2.0F, sound.getPitch() * 0.8F);
		level.gameEvent(GameEvent.BLOCK_PLACE, pos, GameEvent.Context.of(player, level.getBlockState(pos)));
		consume(stack, player);
		return InteractionResult.sidedSuccess(level.isClientSide);
	}

	/** Server: the sound, stat and used-up item for a piece someone added to a space by using it on what's there. */
	public static void pieceAdded(Level level, BlockPos pos, SoundType sound, @Nullable Player player, ItemStack stack) {
		level.playSound(null, pos, sound.getPlaceSound(), SoundSource.BLOCKS, (sound.getVolume() + 1.0F) / 2.0F, sound.getPitch() * 0.8F);
		level.gameEvent(player, GameEvent.BLOCK_CHANGE, pos);
		if (player != null)
			player.awardStat(Stats.ITEM_USED.get(stack.getItem()));
		consume(stack, player);
	}

	// One of the stack used up, as placing a block does, unless whoever used it is in creative.
	private static void consume(ItemStack stack, @Nullable Player player) {
		if (player == null || !player.getAbilities().instabuild)
			stack.shrink(1);
	}

	/**
	 * Server: one piece (by number) breaking off a space that keeps its other pieces, before it's taken out: its bits fly
	 * from its own hitbox in its own texture (each client bursts it, see PieceBrokenPayload), with its sound.
	 */
	private static void pieceBreakEffects(ServerLevel level, BlockPos pos, AmalgamBlockEntity space, int index, @Nullable Player player) {
		AmalgamPiece piece = space.piece(index);
		Amalgam.CHANNEL.send(PacketDistributor.TRACKING_CHUNK.with(() -> level.getChunkAt(pos)), new PieceBrokenPayload(pos, index));
		SoundType sound = piece.sound();
		level.playSound(null, pos, sound.getBreakSound(), SoundSource.BLOCKS, (sound.getVolume() + 1.0F) / 2.0F, sound.getPitch() * 0.8F);
		level.gameEvent(player, GameEvent.BLOCK_CHANGE, pos);
	}

	/** What taking a piece off gives: the item it was, and what it held, if all of it went. */
	private record Taken(ItemStack item, List<ItemStack> contents) {
	}

	/**
	 * Server: takes a piece (the top item, off a pile) out of its space. The last item in the space takes the block with it.
	 */
	private static Taken takeOff(Level level, BlockPos pos, AmalgamBlockEntity space, int index) {
		AmalgamPiece piece = space.piece(index);
		ItemStack item = piece.item(level);
		boolean last = space.itemCount() <= 1;
		AmalgamPiece rest = last ? null : piece.withoutTop();
		if (rest != null) {
			space.set(index, rest);
			return new Taken(item, List.of());
		}
		Taken taken = new Taken(item, contentsOf(piece));
		// Out of the space before the block goes, so what it held isn't dropped again (see onRemove).
		space.remove(index);
		if (last)
			level.removeBlock(pos, false);
		return taken;
	}

	// Copies, so nothing done with what comes out can change a piece.
	private static List<ItemStack> contentsOf(AmalgamPiece piece) {
		return piece.contents().stream().filter(stack -> !stack.isEmpty()).map(ItemStack::copy).toList();
	}

	// The way a chest's contents come out, whatever the tile drops rule says.
	private static void dropContents(Level level, BlockPos pos, List<ItemStack> contents) {
		for (ItemStack stack : contents)
			Containers.dropItemStack(level, pos.getX(), pos.getY(), pos.getZ(), stack);
	}

	// Whatever is still in the space when the block goes, however it goes, lets out what it holds.
	@Override
	public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
		AmalgamBlockEntity space = state.is(newState.getBlock()) ? null : space(level, pos);
		if (space != null)
			for (AmalgamPiece piece : space.pieces())
				dropContents(level, pos, contentsOf(piece));
		super.onRemove(state, level, pos, newState, movedByPiston);
	}

	// Support

	private static boolean anythingSupported(AmalgamBlockEntity space, LevelReader level, BlockPos pos) {
		for (AmalgamPiece piece : space.pieces())
			if (piece.isSupported(level, pos))
				return true;
		return false;
	}

	// An empty space isn't anything, so it goes.
	@Override
	public boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
		AmalgamBlockEntity space = space(level, pos);
		return space != null && anythingSupported(space, level, pos);
	}

	// A space set some other way than by a piece's item (a command) is checked the next tick, by which time the pieces
	// put in with it are there.
	@Override
	public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
		super.onPlace(state, level, pos, oldState, movedByPiston);
		if (!oldState.is(this))
			level.scheduleTick(pos, this, 1);
	}

	// When a block a piece holds on to or stands on changes, check it still holds. When nothing in the space would be left,
	// it all falls off right away, like a torch; otherwise the server takes off just what fell on the next tick.
	@Override
	public BlockState updateShape(BlockState state, Direction direction, BlockState neighborState, LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
		AmalgamBlockEntity space = space(level, pos);
		if (space != null) {
			boolean affected = false;
			for (AmalgamPiece piece : space.pieces())
				affected |= piece.supportSide() == direction;
			if (affected) {
				if (!anythingSupported(space, level, pos))
					return Blocks.AIR.defaultBlockState();
				level.scheduleTick(pos, this, 1);
			}
		}
		return super.updateShape(state, direction, neighborState, level, pos, neighborPos);
	}

	// Pieces that lost their support fall off, dropping as items, and the rest stay.
	@Override
	public void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
		AmalgamBlockEntity space = space(level, pos);
		// Nothing to drop or break: it just goes, quietly.
		if (space == null || space.size() == 0) {
			level.removeBlock(pos, false);
			return;
		}
		// In case it loaded giving off light worked out differently (see AmalgamBlockEntity#onLoad).
		space.updateLight();
		if (!anythingSupported(space, level, pos)) {
			level.destroyBlock(pos, true);
			return;
		}
		boolean[] keep = new boolean[space.size()];
		boolean fell = false;
		for (int i = 0; i < keep.length; i++) {
			AmalgamPiece piece = space.piece(i);
			keep[i] = piece.isSupported(level, pos);
			if (keep[i])
				continue;
			fell = true;
			for (ItemStack drop : piece.drops(level))
				popResource(level, pos, drop);
			dropContents(level, pos, contentsOf(piece));
			pieceBreakEffects(level, pos, space, i, null);
		}
		if (fell)
			space.keep(keep);
	}

	// Shapes

	// Every piece together.
	@Override
	public VoxelShape getShape(BlockState state, BlockGetter world, BlockPos pos, CollisionContext context) {
		AmalgamBlockEntity space = space(world, pos);
		return space == null ? Shapes.empty() : space.shape();
	}

	// Only what's solid of each piece (phials, not labels: those are only paper, like signs).
	@Override
	public VoxelShape getCollisionShape(BlockState state, BlockGetter world, BlockPos pos, CollisionContext context) {
		AmalgamBlockEntity space = space(world, pos);
		return space == null ? Shapes.empty() : space.collisionShape();
	}

	@Override
	public VoxelShape getVisualShape(BlockState state, BlockGetter world, BlockPos pos, CollisionContext context) {
		return Shapes.empty();
	}

	// Sound and mining

	// Something a player does to a space they're looking at sounds like the piece they look at: mining a phial beside a
	// label sounds like glass. Otherwise it sounds like what's solid in it (what's walked on), or else its first piece.
	@Override
	public SoundType getSoundType(BlockState state, LevelReader level, BlockPos pos, @Nullable Entity entity) {
		AmalgamBlockEntity space = space(level, pos);
		if (space == null || space.size() == 0)
			return super.getSoundType(state, level, pos, entity);
		if (entity instanceof Player player) {
			Vec3 eye = player.getEyePosition();
			BlockHitResult hit = space.shape().clip(eye, eye.add(player.getViewVector(1.0F).scale(player.getBlockReach() + 1.0)), pos);
			if (hit != null)
				return space.piece(pieceAt(space, hit.getLocation())).sound();
		}
		for (AmalgamPiece piece : space.pieces())
			if (!piece.collisionShape().isEmpty())
				return piece.sound();
		return space.piece(0).sound();
	}

	// Each piece is mined in its own time. The server can't see exactly where the player looks, so it allows the quickest
	// piece's time, rather than turn down a quick one mined on time.
	@Override
	public float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
		float progress = super.getDestroyProgress(state, player, level, pos);
		AmalgamBlockEntity space = space(level, pos);
		if (space == null || space.size() == 0)
			return progress;
		float hardness;
		if (player.level().isClientSide) {
			hardness = space.piece(targetedPiece(space, pos, player)).hardness();
		} else {
			hardness = Float.MAX_VALUE;
			for (AmalgamPiece piece : space.pieces())
				hardness = Math.min(hardness, piece.hardness());
		}
		return hardness <= 0 ? 1.0F : progress * HARDNESS / hardness;
	}

	// With more than one piece in the space, mining breaks only the piece being looked at (the whole of a pile): its own
	// sound and bits, rather than the whole block's. The block itself stays (see onDestroyedByPlayer).
	@Override
	public void playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
		AmalgamBlockEntity space = space(level, pos);
		if (space == null || space.size() <= 1) {
			super.playerWillDestroy(level, pos, state, player);
			return;
		}
		if (level instanceof ServerLevel server) {
			int index = targetedPiece(space, pos, player);
			if (index >= 0)
				pieceBreakEffects(server, pos, space, index, player);
		}
	}

	// The piece being mined comes off whole (every item of a pile), dropping its items when the player could harvest it,
	// and the block is kept for the rest. The last piece in the space breaks the block as usual.
	@Override
	public boolean onDestroyedByPlayer(BlockState state, Level level, BlockPos pos, Player player, boolean willHarvest, FluidState fluid) {
		AmalgamBlockEntity space = space(level, pos);
		if (space == null || space.size() <= 1)
			return super.onDestroyedByPlayer(state, level, pos, player, willHarvest, fluid);
		if (!level.isClientSide) {
			int index = targetedPiece(space, pos, player);
			if (index >= 0) {
				AmalgamPiece piece = space.piece(index);
				List<ItemStack> contents = contentsOf(piece);
				// Out of the space first, so what it held isn't dropped again (see onRemove).
				space.remove(index);
				dropContents(level, pos, contents);
				if (willHarvest) {
					for (ItemStack drop : piece.drops(level))
						popResource(level, pos, drop.copy());
					player.awardStat(Stats.BLOCK_MINED.get(this));
					player.causeFoodExhaustion(0.005F);
				}
			}
		}
		return false;
	}

	// Breaking the block drops everything in it, each item with a 1 in (blast size) chance to survive an explosion.
	@Override
	public List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
		List<ItemStack> drops = new ArrayList<>();
		if (!(params.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof AmalgamBlockEntity space))
			return drops;
		Float explosionRadius = params.getOptionalParameter(LootContextParams.EXPLOSION_RADIUS);
		RandomSource random = params.getLevel().getRandom();
		for (AmalgamPiece piece : space.pieces())
			for (ItemStack drop : piece.drops(params.getLevel()))
				if (explosionRadius == null || random.nextFloat() <= 1.0F / explosionRadius)
					drops.add(drop);
		return drops;
	}

	// Picking the block (middle-click) gives the piece under the cursor, as itself: an aspect label with its aspect, a
	// phial filled with its essentia. Mods showing the block's name can use this too. Ctrl-picking in creative adds that
	// piece's own data, a label's writing (see AmalgamClient#pickWithData).
	@Override
	public ItemStack getCloneItemStack(BlockState state, HitResult target, BlockGetter level, BlockPos pos, Player player) {
		AmalgamBlockEntity space = space(level, pos);
		int index = space == null ? -1 : pieceAt(space, target.getLocation());
		if (index < 0 || !(level instanceof LevelReader reader))
			return ItemStack.EMPTY;
		return space.piece(index).item(reader);
	}

	// Use

	// The piece under the cursor gets the first say about an item used on it, told where it was hit as though it weren't
	// turned (see AmalgamPiece#useItemOn). If it passes, a click with the main hand is then its use without an item (see
	// AmalgamPiece#useWithoutItem): how later versions of the game split a block's use in two.
	@Override
	public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hitResult) {
		AmalgamBlockEntity space = space(level, pos);
		int index = space == null ? -1 : pieceAt(space, hitResult.getLocation());
		if (index < 0)
			return InteractionResult.PASS;
		AmalgamPiece piece = space.piece(index);
		BlockHitResult hit = Turning.of(piece).turnBack(hitResult, piece.shape());
		InteractionResult result = piece.useItemOn(space, index, player.getItemInHand(hand), level, pos, player, hit);
		if (result != InteractionResult.PASS || hand != InteractionHand.MAIN_HAND)
			return result;
		return piece.useWithoutItem(space, index, level, pos, player, hit);
	}

	/**
	 * Crouch right-clicking takes the piece under the cursor off (the top label off a pile) and hands it back: with an
	 * empty hand any piece, and holding a piece's item only one of that kind. Holding anything else keeps the normal
	 * crouch behaviour (placing against it). This listens before the item and block get their turn, because crouching with
	 * an item in hand normally skips the block entirely.
	 */
	public static void onUseItemOnBlock(PlayerInteractEvent.RightClickBlock event) {
		Player player = event.getEntity();
		if (!player.isSecondaryUseActive() || !player.mayBuild())
			return;
		Level level = event.getLevel();
		BlockPos pos = event.getPos();
		AmalgamBlockEntity space = space(level, pos);
		if (space == null)
			return;
		int index = pieceAt(space, event.getHitVec().getLocation());
		if (index < 0)
			return;
		ItemStack held = event.getItemStack();
		if (held.isEmpty() ? event.getHand() != InteractionHand.MAIN_HAND : !space.piece(index).isKindOf(held))
			return;
		if (!level.isClientSide) {
			boolean last = space.itemCount() <= 1;
			Taken taken = takeOff(level, pos, space, index);
			Amalgam.playPickUpSound(level, player);
			level.gameEvent(player, last ? GameEvent.BLOCK_DESTROY : GameEvent.BLOCK_CHANGE, pos);
			player.getInventory().placeItemBackInInventory(taken.item());
			taken.contents().forEach(player.getInventory()::placeItemBackInInventory);
		}
		event.setCanceled(true);
		event.setCancellationResult(InteractionResult.sidedSuccess(level.isClientSide));
	}
}
