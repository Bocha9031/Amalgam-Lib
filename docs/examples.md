# Examples

Four pieces, from simplest to most involved. In each, `examplemod` and `com.example.examplemod` stand for your mod.
Vanilla items stand in for your own: whatever item you register for a piece places it when used on a block.

1. [A decoration with no code](#1-a-decoration-with-no-code)
2. [A lamp that switches on and off](#2-a-lamp-that-switches-on-and-off)
3. [A stack of coins](#3-a-stack-of-coins)
4. [A wall shelf that holds books](#4-a-wall-shelf-that-holds-books)

## 1. A decoration with no code

A flat tile that flint places on the floor, on a 2x2 grid. Two files, either in a mod or in a datapack plus resource
pack.

`data/examplemod/amalgam_lib/amalgam_piece/tile.json`

```json
{
  "item": "minecraft:flint",
  "model": "examplemod:amalgam/tile",
  "grid": "2x2",
  "boxes": [[5, 0, 5, 11, 1, 11]]
}
```

`assets/examplemod/models/amalgam/tile.json`, drawn in the middle of the block, facing north:

```json
{
  "textures": { "all": "minecraft:block/stone", "particle": "minecraft:block/stone" },
  "elements": [
    {"from": [5, 0, 5], "to": [11, 1, 11], "faces": {
      "down": {"texture": "#all"}, "up": {"texture": "#all"}, "north": {"texture": "#all"},
      "south": {"texture": "#all"}, "west": {"texture": "#all"}, "east": {"texture": "#all"}}}
  ]
}
```

Every other field of a definition is described in
[`PieceType.java`](../src/main/java/com/bocha/amalgam/piece/PieceType.java).

## 2. A lamp that switches on and off

Shows state, light, right-clicking, saving, and drawing with one of two models. The lamp stands on one of four spots on
the floor.

```java
package com.example.examplemod;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;

import com.bocha.amalgam.AmalgamBlockEntity;
import com.bocha.amalgam.piece.AmalgamPieces;
import com.bocha.amalgam.piece.SpotPiece;
import com.bocha.amalgam.piece.Spots;
import com.bocha.amalgam.placing.AmalgamPlacing;

/** Pieces are immutable records: to change one, put a new one in its place. */
public record Lamp(int column, int row, Direction facing, boolean lit) implements SpotPiece {
	// Saved in worlds, so never change it.
	public static final Identifier KIND = Identifier.fromNamespaceAndPath("examplemod", "lamp");

	/** Call from your mod's constructor. */
	public static void register(IEventBus modEventBus) {
		AmalgamPieces.register(KIND, Lamp::load);
		modEventBus.addListener((FMLCommonSetupEvent event) -> AmalgamPlacing.registerPiece(Items.AMETHYST_SHARD, Lamp::placement));
	}

	// Where the item used like this would put one. Return null to place nothing.
	private static Placement placement(BlockPlaceContext context) {
		Vec3 aim = Spots.aimPoint(context.getClickLocation(), context.getClickedFace());
		BlockPos pos = BlockPos.containing(aim);
		int column = aim.x - pos.getX() < 0.5 ? 0 : 1;
		int row = aim.z - pos.getZ() < 0.5 ? 0 : 1;
		return new Placement(pos, new Lamp(column, row, context.getHorizontalDirection().getOpposite(), false));
	}

	// Where its model is drawn: the middle of its spot, in pixels.
	@Override
	public double middleX() {
		return 4 + 8 * column;
	}

	@Override
	public double middleZ() {
		return 4 + 8 * row;
	}

	// Which of the models given to spotModels draws it.
	@Override
	public int model() {
		return lit ? 1 : 0;
	}

	@Override
	public Identifier kind() {
		return KIND;
	}

	// The hitbox. A piece only goes where its hitbox overlaps no other piece's.
	@Override
	public VoxelShape shape() {
		return Block.box(middleX() - 2, 0, middleZ() - 2, middleX() + 2, 6, middleZ() + 2);
	}

	@Override
	public boolean isSupported(LevelReader level, BlockPos pos) {
		return Block.canSupportCenter(level, pos.below(), Direction.UP);
	}

	// A change on this side of the space makes it check its support again.
	@Override
	public Direction supportSide() {
		return Direction.DOWN;
	}

	// In light levels. A space gives off its pieces' light added together.
	@Override
	public float lightEmission() {
		return lit ? 12 : 0;
	}

	@Override
	public SoundType sound() {
		return SoundType.GLASS;
	}

	@Override
	public float hardness() {
		return 0.3F;
	}

	// Crouch right-clicking with an item this accepts, or an empty hand, takes the piece off.
	@Override
	public boolean isKindOf(ItemStack stack) {
		return stack.is(Items.AMETHYST_SHARD);
	}

	// What taking it off, breaking it or middle-clicking it gives.
	@Override
	public ItemStack item(LevelReader level) {
		return new ItemStack(Items.AMETHYST_SHARD);
	}

	// Runs on both sides: change the world on the server only.
	@Override
	public InteractionResult useWithoutItem(AmalgamBlockEntity space, int index, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (!player.mayBuild())
			return InteractionResult.PASS;
		if (!level.isClientSide())
			space.set(index, new Lamp(column, row, facing, !lit));
		return InteractionResult.SUCCESS;
	}

	// The kind is saved for you.
	@Override
	public void save(CompoundTag tag, HolderLookup.Provider registries) {
		tag.putInt("Column", column);
		tag.putInt("Row", row);
		tag.putString("Facing", facing.getSerializedName());
		tag.putBoolean("Lit", lit);
	}

	// Return null for data that doesn't make a piece.
	@Nullable
	private static Lamp load(CompoundTag tag, HolderLookup.Provider registries) {
		Direction facing = Direction.byName(tag.getStringOr("Facing", ""));
		if (facing == null || facing.getAxis() == Direction.Axis.Y)
			return null;
		return new Lamp(Math.clamp(tag.getIntOr("Column", 0), 0, 1), Math.clamp(tag.getIntOr("Row", 0), 0, 1), facing, tag.getBooleanOr("Lit", false));
	}
}
```

How it's drawn, on the client:

```java
package com.example.examplemod;

import java.util.List;

import net.minecraft.resources.Identifier;

import com.bocha.amalgam.client.AmalgamClient;

/** Client only. */
public final class LampClient {
	/** Call from your mod's constructor, only when {@code FMLEnvironment.getDist().isClient()}. */
	public static void register() {
		AmalgamClient.spotModels(Lamp.class, List.of(
				Identifier.fromNamespaceAndPath("examplemod", "block/lamp_off"),
				Identifier.fromNamespaceAndPath("examplemod", "block/lamp_on")), null);
	}
}
```

The two models, `assets/examplemod/models/block/lamp_off.json` and `lamp_on.json`, are ordinary block models drawn in
the middle of the block, facing north.

## 3. A stack of coins

Shows a piece made of several items: use another coin on it to add one, take them off one at a time by crouch right-clicking, or mine the whole pile at once. The library
needs only these to treat it as a pile:

| Method | What it's for |
|---|---|
| `count()` | how many items it's made of, so crouch right-clicking takes one off and leaves the rest (mining takes the whole pile) |
| `withoutTop()` | what's left once the top item is off, or null for nothing |
| `drops()` | everything, when it falls or breaks (optional: by default every item that taking them off one at a time would give) |
| `useItemOn` | adding to it |

```java
package com.example.examplemod;

import java.util.List;
import java.util.stream.IntStream;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;

import com.bocha.amalgam.AmalgamBlock;
import com.bocha.amalgam.AmalgamBlockEntity;
import com.bocha.amalgam.piece.AmalgamPiece;
import com.bocha.amalgam.piece.AmalgamPieces;
import com.bocha.amalgam.piece.SpotPiece;
import com.bocha.amalgam.piece.Spots;
import com.bocha.amalgam.placing.AmalgamPlacing;

public record CoinStack(int column, int row, int coins) implements SpotPiece {
	public static final Identifier KIND = Identifier.fromNamespaceAndPath("examplemod", "coin_stack");
	public static final int MAX = 4;

	public static void register(IEventBus modEventBus) {
		AmalgamPieces.register(KIND, CoinStack::load);
		modEventBus.addListener((FMLCommonSetupEvent event) -> AmalgamPlacing.registerPiece(Items.GOLD_NUGGET, CoinStack::placement));
	}

	private static Placement placement(BlockPlaceContext context) {
		Vec3 aim = Spots.aimPoint(context.getClickLocation(), context.getClickedFace());
		BlockPos pos = BlockPos.containing(aim);
		return new Placement(pos, new CoinStack(aim.x - pos.getX() < 0.5 ? 0 : 1, aim.z - pos.getZ() < 0.5 ? 0 : 1, 1));
	}

	// Adding a coin. Using one on a full stack does nothing, rather than starting another stack in the space above.
	@Override
	public InteractionResult useItemOn(AmalgamBlockEntity space, int index, ItemStack stack, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (!isKindOf(stack))
			return InteractionResult.TRY_WITH_EMPTY_HAND;
		if (coins >= MAX || !player.mayBuild())
			return InteractionResult.CONSUME;
		CoinStack taller = new CoinStack(column, row, coins + 1);
		// A taller hitbox has to still fit.
		if (space.overlaps(taller.shape(), index))
			return InteractionResult.CONSUME;
		if (!level.isClientSide()) {
			space.set(index, taller);
			// The place sound, the stat and the item used up.
			AmalgamBlock.pieceAdded(level, pos, sound(), player, stack);
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	public int count() {
		return coins;
	}

	@Override
	@Nullable
	public AmalgamPiece withoutTop() {
		return coins > 1 ? new CoinStack(column, row, coins - 1) : null;
	}

	// One item: what comes off the top.
	@Override
	public ItemStack item(LevelReader level) {
		return new ItemStack(Items.GOLD_NUGGET);
	}

	// All of them.
	@Override
	public List<ItemStack> drops(LevelReader level) {
		return IntStream.range(0, coins).mapToObj(coin -> item(level)).toList();
	}

	@Override
	public boolean isKindOf(ItemStack stack) {
		return stack.is(Items.GOLD_NUGGET);
	}

	@Override
	public double middleX() {
		return 4 + 8 * column;
	}

	@Override
	public double middleZ() {
		return 4 + 8 * row;
	}

	@Override
	public Direction facing() {
		return Direction.NORTH;
	}

	// A model for each height.
	@Override
	public int model() {
		return coins - 1;
	}

	@Override
	public VoxelShape shape() {
		return Block.box(middleX() - 2, 0, middleZ() - 2, middleX() + 2, coins, middleZ() + 2);
	}

	@Override
	public Identifier kind() {
		return KIND;
	}

	@Override
	public boolean isSupported(LevelReader level, BlockPos pos) {
		return Block.canSupportCenter(level, pos.below(), Direction.UP);
	}

	@Override
	public Direction supportSide() {
		return Direction.DOWN;
	}

	@Override
	public SoundType sound() {
		return SoundType.METAL;
	}

	@Override
	public float hardness() {
		return 0.3F;
	}

	@Override
	public void save(CompoundTag tag, HolderLookup.Provider registries) {
		tag.putInt("Column", column);
		tag.putInt("Row", row);
		tag.putInt("Coins", coins);
	}

	@Nullable
	private static CoinStack load(CompoundTag tag, HolderLookup.Provider registries) {
		return new CoinStack(Math.clamp(tag.getIntOr("Column", 0), 0, 1), Math.clamp(tag.getIntOr("Row", 0), 0, 1), Math.clamp(tag.getIntOr("Coins", 1), 1, MAX));
	}
}
```

```java
package com.example.examplemod;

import java.util.stream.IntStream;

import net.minecraft.resources.Identifier;

import com.bocha.amalgam.client.AmalgamClient;

/** Client only. */
public final class CoinStackClient {
	/** Call from your mod's constructor, only when {@code FMLEnvironment.getDist().isClient()}. */
	public static void register() {
		AmalgamClient.spotModels(CoinStack.class, IntStream.rangeClosed(1, CoinStack.MAX)
				.mapToObj(coins -> Identifier.fromNamespaceAndPath("examplemod", "block/coins_" + coins)).toList(), null);
	}
}
```

The models are `assets/examplemod/models/block/coins_1.json` to `coins_4.json`, each a stack one pixel per coin tall in
the middle of the block. For `coins_2.json`:

```json
{
  "textures": { "all": "minecraft:block/gold_block", "particle": "minecraft:block/gold_block" },
  "elements": [
    {"from": [6, 0, 6], "to": [10, 2, 10], "faces": {
      "down": {"texture": "#all"}, "up": {"texture": "#all"}, "north": {"texture": "#all"},
      "south": {"texture": "#all"}, "west": {"texture": "#all"}, "east": {"texture": "#all"}}}
  ]
}
```

## 4. A wall shelf that holds books

Shows a piece on a wall, three heights from one model, holding items, clicking one part of a piece, drawing items, and a
Jade readout. Use it on the side of a block to put it up, use a book on one of its three places, and take a book back
with an empty hand.

```java
package com.example.examplemod;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;

import com.bocha.amalgam.AmalgamBlockEntity;
import com.bocha.amalgam.piece.AmalgamPiece;
import com.bocha.amalgam.piece.AmalgamPieces;
import com.bocha.amalgam.piece.SpotPiece;
import com.bocha.amalgam.placing.AmalgamPlacing;

/**
 * @param facing which way it faces, out from the wall behind it
 * @param row    which of the three heights it's at, 0 for the bottom one
 * @param books  what's in each place, from the left as seen facing it, empty for none; never changed
 */
public record Shelf(Direction facing, int row, List<ItemStack> books) implements SpotPiece {
	public static final Identifier KIND = Identifier.fromNamespaceAndPath("examplemod", "shelf");
	public static final int SLOTS = 3, ROWS = 3;

	/** Everything the chunk's drawing of it depends on. */
	private record Look(Direction facing, int row) {
	}

	public Shelf {
		books = List.copyOf(books);
	}

	public static void register(IEventBus modEventBus) {
		AmalgamPieces.register(KIND, Shelf::load);
		modEventBus.addListener((FMLCommonSetupEvent event) -> AmalgamPlacing.registerPiece(Items.STICK, Shelf::placement));
	}

	private static List<ItemStack> empty() {
		return Collections.nCopies(SLOTS, ItemStack.EMPTY);
	}

	private Shelf with(int slot, ItemStack book) {
		List<ItemStack> changed = new ArrayList<>(books);
		changed.set(slot, book);
		return new Shelf(facing, row, changed);
	}

	// On the side of a block only, at the height clicked.
	@Nullable
	private static Placement placement(BlockPlaceContext context) {
		Direction face = context.getClickedFace();
		if (face.getAxis() == Direction.Axis.Y)
			return null;
		BlockPos pos = context.getClickedPos();
		int row = Math.clamp((int) Math.floor((context.getClickLocation().y - pos.getY()) * ROWS), 0, ROWS - 1);
		return new Placement(pos, new Shelf(face, row, empty()));
	}

	/**
	 * Which place a point of the shelf (in the world) is in. {@code side} is the face it's on: a point on the side of a
	 * book belongs to that book, not the one touching it.
	 */
	public static int slotAt(Vec3 point, Direction side, BlockPos pos, Direction facing) {
		Vec3 local = point.subtract(Vec3.atLowerCornerOf(pos)).subtract(Vec3.atLowerCornerOf(side.getUnitVec3i()).scale(0.001));
		Direction right = facing.getCounterClockWise();
		double across = right.getAxis().choose(local.x, local.y, local.z);
		if (right.getAxisDirection() == Direction.AxisDirection.NEGATIVE)
			across = 1 - across;
		return Math.clamp((int) Math.floor((across * 16 - 2) / 4), 0, SLOTS - 1);
	}

	/** How high the underside of the board is in a row, in pixels. */
	public static double bottom(int row) {
		return 0.5 + 5 * row;
	}

	// A box given as on a shelf facing north, turned to face this way. Hitboxes aren't turned for you.
	private VoxelShape box(double x1, double y1, double z1, double x2, double y2, double z2) {
		return switch (facing) {
			case SOUTH -> Block.box(16 - x2, y1, 16 - z2, 16 - x1, y2, 16 - z1);
			case EAST -> Block.box(16 - z2, y1, x1, 16 - z1, y2, x2);
			case WEST -> Block.box(z1, y1, 16 - x2, z2, y2, 16 - x1);
			default -> Block.box(x1, y1, z1, x2, y2, z2);
		};
	}

	// The model is turned about the middle of the block, so a wall piece is drawn against the wall in its model and
	// leaves these in the middle.
	@Override
	public double middleX() {
		return 8;
	}

	@Override
	public double middleZ() {
		return 8;
	}

	@Override
	public int model() {
		return 0;
	}

	// The model is the bottom shelf; higher ones are the same model moved up.
	@Override
	public double lift() {
		return bottom(row) - bottom(0);
	}

	// The books are drawn by the renderer, so a change to them needn't redraw the chunk.
	@Override
	public Object look() {
		return new Look(facing, row);
	}

	@Override
	public Identifier kind() {
		return KIND;
	}

	// The board, and a box for each book, so the cursor lands on the book looked at.
	@Override
	public VoxelShape shape() {
		double y = bottom(row);
		VoxelShape shape = box(2, y, 11, 14, y + 1, 16);
		for (int slot = 0; slot < SLOTS; slot++)
			if (!books.get(slot).isEmpty())
				shape = Shapes.or(shape, box(10 - 4 * slot, y + 1, 13, 14 - 4 * slot, y + 5, 14));
		return shape;
	}

	// Some of the wall behind has to be there to hold it.
	@Override
	public boolean isSupported(LevelReader level, BlockPos pos) {
		BlockPos behind = pos.relative(supportSide());
		VoxelShape face = level.getBlockState(behind).getBlockSupportShape(level, behind).getFaceShape(facing);
		AABB box = shape().bounds();
		AABB back = facing.getAxis() == Direction.Axis.X ? box.setMinX(0).setMaxX(1) : box.setMinZ(0).setMaxZ(1);
		return Shapes.joinIsNotEmpty(face, Shapes.create(back), BooleanOp.AND);
	}

	@Override
	public Direction supportSide() {
		return facing.getOpposite();
	}

	@Override
	public SoundType sound() {
		return SoundType.WOOD;
	}

	@Override
	public float hardness() {
		return 0.5F;
	}

	@Override
	public boolean isKindOf(ItemStack stack) {
		return stack.is(Items.STICK);
	}

	@Override
	public ItemStack item(LevelReader level) {
		return new ItemStack(Items.STICK);
	}

	// Dropped, or handed over, however the shelf goes. Don't put these in item() or drops() too.
	@Override
	public List<ItemStack> contents() {
		return books.stream().filter(book -> !book.isEmpty()).toList();
	}

	@Override
	public InteractionResult useItemOn(AmalgamBlockEntity space, int index, ItemStack stack, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (!stack.is(ItemTags.BOOKSHELF_BOOKS) || !player.mayBuild())
			return InteractionResult.TRY_WITH_EMPTY_HAND;
		int slot = slotAt(hit.getLocation(), hit.getDirection(), pos, facing);
		Shelf filled = with(slot, stack.copyWithCount(1));
		// A piece that grows has to check it still fits.
		if (!books.get(slot).isEmpty() || space.overlaps(filled.shape(), index))
			return InteractionResult.CONSUME;
		if (!level.isClientSide()) {
			space.set(index, filled);
			stack.consume(1, player);
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	public InteractionResult useWithoutItem(AmalgamBlockEntity space, int index, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		int slot = slotAt(hit.getLocation(), hit.getDirection(), pos, facing);
		if (books.get(slot).isEmpty() || !player.mayBuild())
			return InteractionResult.PASS;
		if (!level.isClientSide()) {
			ItemStack taken = books.get(slot).copy();
			space.set(index, with(slot, ItemStack.EMPTY));
			player.getInventory().placeItemBackInInventory(taken);
		}
		return InteractionResult.SUCCESS;
	}

	// Whole stacks are saved, so enchantments and writing are kept.
	@Override
	public void save(CompoundTag tag, HolderLookup.Provider registries) {
		tag.putString("Facing", facing.getSerializedName());
		tag.putInt("Row", row);
		ListTag list = new ListTag();
		for (int slot = 0; slot < SLOTS; slot++)
			if (!books.get(slot).isEmpty()) {
				CompoundTag book = new CompoundTag();
				book.putInt("Slot", slot);
				book.put("Book", ItemStack.CODEC.encodeStart(registries.createSerializationContext(NbtOps.INSTANCE), books.get(slot)).getOrThrow());
				list.add(book);
			}
		tag.put("Books", list);
	}

	@Nullable
	private static AmalgamPiece load(CompoundTag tag, HolderLookup.Provider registries) {
		Direction facing = Direction.byName(tag.getStringOr("Facing", ""));
		if (facing == null || facing.getAxis() == Direction.Axis.Y)
			return null;
		List<ItemStack> books = new ArrayList<>(empty());
		for (Tag element : tag.getListOrEmpty("Books")) {
			if (!(element instanceof CompoundTag book))
				continue;
			int slot = book.getIntOr("Slot", -1);
			if (slot >= 0 && slot < SLOTS)
				books.set(slot, ItemStack.OPTIONAL_CODEC.parse(registries.createSerializationContext(NbtOps.INSTANCE), book.getCompoundOrEmpty("Book")).result()
						.orElse(ItemStack.EMPTY));
		}
		return new Shelf(facing, Math.clamp(tag.getIntOr("Row", 0), 0, ROWS - 1), books);
	}
}
```

The model, `assets/examplemod/models/block/shelf.json`: the bottom shelf facing north, against the wall to its south.

```json
{
  "textures": { "wood": "minecraft:block/oak_planks", "particle": "minecraft:block/oak_planks" },
  "elements": [
    {"from": [2, 0.5, 11], "to": [14, 1.5, 16], "faces": {
      "down": {"texture": "#wood"}, "up": {"texture": "#wood"}, "north": {"texture": "#wood"},
      "south": {"texture": "#wood"}, "west": {"texture": "#wood"}, "east": {"texture": "#wood"}}}
  ]
}
```

The books are drawn every frame by a renderer. Items can only be drawn through the game's submit collector, so it
overrides `submit` rather than `render`, with a new `ItemStackRenderState` for each book: what's submitted is drawn
later in the frame, so one reused state would draw every book as the last.

```java
package com.example.examplemod;

import javax.annotation.Nullable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.level.Level;

import com.bocha.amalgam.client.PieceRenderer;

/** Client only. Items can only be drawn through the game's submit collector, so this draws in submit, not render. */
public final class ShelfRenderer implements PieceRenderer<Shelf> {
	private final ItemModelResolver items;

	public ShelfRenderer(ItemModelResolver items) {
		this.items = items;
	}

	// The pose starts at the corner of the block space. Leave it as you found it.
	@Override
	public void submit(@Nullable Level level, Shelf shelf, PoseStack poseStack, SubmitNodeCollector collector, MultiBufferSource buffers, int packedLight) {
		poseStack.pushPose();
		// Turned the way the model is: about the middle of the block, from facing north.
		poseStack.translate(0.5F, 0, 0.5F);
		poseStack.mulPose(Axis.YP.rotationDegrees(180 - shelf.facing().toYRot()));
		poseStack.translate(-0.5F, 0, -0.5F);
		for (int slot = 0; slot < shelf.books().size(); slot++) {
			if (shelf.books().get(slot).isEmpty())
				continue;
			poseStack.pushPose();
			poseStack.translate((12 - 4 * slot) / 16.0F, (float) (Shelf.bottom(shelf.row()) + 3) / 16, 13.5F / 16);
			poseStack.scale(0.25F, 0.25F, 0.25F);
			// A new state for each book: what's submitted is only drawn later in the frame, so reusing one would draw every
			// book as the last.
			ItemStackRenderState book = new ItemStackRenderState();
			items.updateForTopItem(book, shelf.books().get(slot), ItemDisplayContext.FIXED, level, null, 0);
			book.submit(poseStack, collector, packedLight, OverlayTexture.NO_OVERLAY, 0);
			poseStack.popPose();
		}
		poseStack.popPose();
	}
}
```

```java
package com.example.examplemod;

import java.util.List;

import net.minecraft.resources.Identifier;

import com.bocha.amalgam.client.AmalgamClient;

/** Client only. */
public final class ShelfClient {
	/** Call from your mod's constructor, only when {@code FMLEnvironment.getDist().isClient()}. */
	public static void register() {
		AmalgamClient.spotModels(Shelf.class, List.of(Identifier.fromNamespaceAndPath("examplemod", "block/shelf")), null);
		AmalgamClient.pieceRenderer(Shelf.class, context -> new ShelfRenderer(context.itemModelResolver()));
	}
}
```

Optionally, [Jade](https://www.curseforge.com/minecraft/mc-mods/jade) can describe the book looked at. Jade finds the
plugin itself. Add `"config.jade.plugin_examplemod.shelf": "Shelf Books"` to your language file.

```java
package com.example.examplemod;

import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.phys.BlockHitResult;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.IBlockComponentProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.IWailaClientRegistration;
import snownee.jade.api.IWailaPlugin;
import snownee.jade.api.WailaPlugin;
import snownee.jade.api.config.IPluginConfig;

import com.bocha.amalgam.AmalgamBlock;
import com.bocha.amalgam.AmalgamBlockEntity;

@WailaPlugin
public class ShelfJadePlugin implements IWailaPlugin, IBlockComponentProvider {
	@Override
	public void registerClient(IWailaClientRegistration registration) {
		registration.registerBlockComponent(this, AmalgamBlock.class);
	}

	// Runs for every amalgam, so check the piece looked at is yours.
	@Override
	public void appendTooltip(ITooltip tooltip, BlockAccessor accessor, IPluginConfig config) {
		if (!(accessor.getBlockEntity() instanceof AmalgamBlockEntity space))
			return;
		BlockHitResult hit = accessor.getHitResult();
		Shelf shelf = space.piece(AmalgamBlock.pieceAt(space, hit.getLocation()), Shelf.class);
		if (shelf == null)
			return;
		ItemStack book = shelf.books().get(Shelf.slotAt(hit.getLocation(), hit.getDirection(), accessor.getPosition(), shelf.facing()));
		if (!book.isEmpty())
			book.getTooltipLines(Item.TooltipContext.of(accessor.getLevel()), accessor.getPlayer(), TooltipFlag.NORMAL).forEach(tooltip::add);
	}

	@Override
	public Identifier getUid() {
		return Identifier.fromNamespaceAndPath("examplemod", "shelf");
	}
}
```

Some mods add their name to every item tooltip, so this can show it above Jade's own. Filter that line, or add only the
lines you want.
