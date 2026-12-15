package com.bocha.amalgam.piece;

import com.bocha.amalgam.Amalgam;
import java.util.List;
import java.util.Optional;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;


/**
 * A kind of plain decoration an amalgam holds, defined in data rather than code (see {@link DataPiece}): something with a
 * model that stands on the floor and does nothing but be there. Each is a file at
 * {@code data/<namespace>/amalgam_lib/amalgam_piece/<name>.json}, read when a world loads (not by /reload) and
 * sent to clients:
 *
 * <pre>
 * {
 *   "item": "minecraft:flint",                      what places it, and what it's given back as
 *   "model": "mymod:amalgam/flint",
 *   "grid": "3x3",                                  or "2x2", "4x4", or {"side": [4, 8, 12], "depth": [3, 8, 13]}
 *   "boxes": [[6, 0, 6, 10, 4, 10]],                its hitbox; it stands on its lowest boxes, all that start as low
 *   "directional_grid": true,                       optional (true): "side" and "depth" are as whoever places it sees
 *                                                   them, or always west to east and north to south
 *   "sound": "minecraft:glass",                     optional: the block whose sounds it makes (stone)
 *   "hardness": 0.3,                                optional (0.3)
 *   "light": 0,                                     optional (0): the light level it gives off; a space gives off
 *                                                   its brightest piece's
 *   "also_taken_off_by": [],                        optional: other items that take it off while crouching
 *   "crack_outside_only": false,                    optional: mining cracks skip what's inside the model
 *   "crouch_only": false,                           optional: only placed while crouching, for items with a use of
 *                                                   their own on blocks, which they keep otherwise
 *   "crack_size": 1,                                optional (1): how big mining cracks are on it, 1 being the game's
 *                                                   own size and 0.5 half that (see AmalgamPiece#crackSize)
 *   "directions": 4,                                optional (4): how many ways its front can face whoever places it,
 *                                                   1, 4, 8 or 16 (always north, or a quarter, an eighth or a
 *                                                   sixteenth of a turn apart); its boxes turn with its model
 *   "needs_support": true,                          optional (true): it needs the top of the block below under any
 *                                                   of its lowest boxes, and falls off without it; false keeps it up
 *                                                   regardless
 *   "keeps_data": false                             optional (false): it keeps the very item put down, with any data
 *                                                   of its own (a name, damage, a binding), and gives that back;
 *                                                   otherwise only plain items place it, and it gives back a fresh one
 * }
 * </pre>
 *
 * Boxes are {x1, y1, z1, x2, y2, z2} in pixels, of the model as it's made: standing in the middle of the block, facing
 * north. The grid's numbers are where the middle of a piece can be, in pixels: "side" across the view of whoever places
 * it and "depth" going away from them (see "directional_grid").
 * <p>
 * Models go in {@code assets/<namespace>/models/amalgam/}: everything there is loaded, as clients load models before
 * they know any world's data.
 */
public record PieceDefinition(Item item, ResourceLocation model, Grid grid, List<List<Double>> boxes, Block sound, float hardness, int light,
		List<Item> alsoTakenOffBy, boolean crackOutsideOnly, boolean crouchOnly, boolean directionalGrid, float crackSize, int directions, boolean needsSupport,
		boolean keepsData) {
	public static final ResourceKey<Registry<PieceDefinition>> REGISTRY = ResourceKey.createRegistryKey(ResourceLocation.fromNamespaceAndPath(Amalgam.NAMESPACE, "amalgam_piece"));

	/** Where the middle of a piece can be: across the placer's view, and going away from them. */
	public record Grid(List<Double> side, List<Double> depth) {
		private static final Grid TWO = new Grid(List.of(4.0, 12.0), List.of(4.0, 12.0));
		private static final Grid THREE = new Grid(List.of(4.0, 8.0, 12.0), List.of(4.0, 8.0, 12.0));
		private static final Grid FOUR = new Grid(List.of(2.0, 6.0, 10.0, 14.0), List.of(2.0, 6.0, 10.0, 14.0));

		private static final Codec<List<Double>> SPOTS = ExtraCodecs.validate(Codec.doubleRange(0, 16).listOf(), list -> list.isEmpty() ? DataResult.error(() -> "a grid needs a spot") : DataResult.success(list));
		private static final Codec<Grid> LISTED = RecordCodecBuilder.create(grid -> grid.group(
				SPOTS.fieldOf("side").forGetter(Grid::side),
				SPOTS.fieldOf("depth").forGetter(Grid::depth)).apply(grid, Grid::new));
		private static final Codec<Grid> NAMED = Codec.STRING.comapFlatMap(name -> switch (name) {
			case "2x2" -> DataResult.success(TWO);
			case "3x3" -> DataResult.success(THREE);
			case "4x4" -> DataResult.success(FOUR);
			default -> DataResult.error(() -> "unknown grid " + name + " (2x2, 3x3, 4x4, or side and depth lists)");
		}, grid -> grid.equals(TWO) ? "2x2" : grid.equals(FOUR) ? "4x4" : "3x3");
		static final Codec<Grid> CODEC = Codec.either(NAMED, LISTED).xmap(either -> either.map(grid -> grid, grid -> grid),
				grid -> grid.equals(TWO) || grid.equals(THREE) || grid.equals(FOUR) ? Either.left(grid) : Either.right(grid));
	}

	private static final Codec<List<Double>> BOX = ExtraCodecs.validate(Codec.DOUBLE.listOf(), box -> box.size() == 6 && box.get(0) < box.get(3) && box.get(1) < box.get(4) && box.get(2) < box.get(5)
			? DataResult.success(box) : DataResult.error(() -> "a box is [x1, y1, z1, x2, y2, z2], each from lower to higher: " + box));
	private static final Codec<Integer> DIRECTIONS = ExtraCodecs.validate(Codec.INT, directions -> directions == 1 || directions == 4 || directions == 8 || directions == 16
			? DataResult.success(directions) : DataResult.error(() -> "directions is 1, 4, 8 or 16: " + directions));

	// Optional fields are refused when they're wrong, rather than left at their defaults (see OptionalFields).
	public static final Codec<PieceDefinition> CODEC = RecordCodecBuilder.create(type -> type.group(
			BuiltInRegistries.ITEM.byNameCodec().fieldOf("item").forGetter(PieceDefinition::item),
			ResourceLocation.CODEC.fieldOf("model").forGetter(PieceDefinition::model),
			Grid.CODEC.fieldOf("grid").forGetter(PieceDefinition::grid),
			ExtraCodecs.validate(BOX.listOf(), boxes -> boxes.isEmpty() ? DataResult.error(() -> "a piece needs a box") : DataResult.success(boxes)).fieldOf("boxes").forGetter(PieceDefinition::boxes),
			OptionalFields.of(BuiltInRegistries.BLOCK.byNameCodec(), "sound", net.minecraft.world.level.block.Blocks.STONE).forGetter(PieceDefinition::sound),
			OptionalFields.of(Codec.floatRange(0, 100), "hardness", 0.3F).forGetter(PieceDefinition::hardness),
			OptionalFields.of(Codec.intRange(0, 15), "light", 0).forGetter(PieceDefinition::light),
			OptionalFields.of(BuiltInRegistries.ITEM.byNameCodec().listOf(), "also_taken_off_by", List.of()).forGetter(PieceDefinition::alsoTakenOffBy),
			OptionalFields.of(Codec.BOOL, "crack_outside_only", false).forGetter(PieceDefinition::crackOutsideOnly),
			OptionalFields.of(Codec.BOOL, "crouch_only", false).forGetter(PieceDefinition::crouchOnly),
			OptionalFields.of(Codec.BOOL, "directional_grid", true).forGetter(PieceDefinition::directionalGrid),
			OptionalFields.of(Codec.floatRange(0.0625F, 4), "crack_size", 1.0F).forGetter(PieceDefinition::crackSize),
			OptionalFields.of(DIRECTIONS, "directions", 4).forGetter(PieceDefinition::directions),
			OptionalFields.of(Codec.BOOL, "needs_support", true).forGetter(PieceDefinition::needsSupport),
			OptionalFields.of(Codec.BOOL, "keeps_data", false).forGetter(PieceDefinition::keepsData)).apply(type, PieceDefinition::new));

	/** The definition this item places, if any: the first, if several name it. */
	public static Optional<Holder.Reference<PieceDefinition>> forItem(HolderLookup.Provider registries, Item item) {
		return registries.lookup(REGISTRY).flatMap(types -> types.listElements().filter(type -> type.value().item() == item).findFirst());
	}

	@SuppressWarnings("deprecation")
	public SoundType soundType() {
		return sound.defaultBlockState().getSoundType();
	}
}
