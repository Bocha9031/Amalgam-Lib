package com.bocha.amalgam.piece;

import java.util.List;
import java.util.Optional;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.resources.RegistryFixedCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import com.bocha.amalgam.Amalgam;
import com.bocha.amalgam.AmalgamBlock;

/**
 * A plain decoration in an amalgam, standing on one spot of its grid, everything about it coming from its definition (see
 * {@link PieceDefinition}). It gives back a fresh one of its item, unless its definition keeps data: then it holds the
 * very item put down, if that had data of its own, and gives that back.
 *
 * @param definition its definition, and the name it's saved by
 * @param column     which of the grid's "side" places it's on
 * @param row        which of its "depth" places
 * @param sideAlongX whether its grid's "side" places run along x, and "depth" along z, or the other way about
 * @param turn       how far it's turned clockwise from facing north, in degrees (see {@link PieceDefinition#directions})
 * @param kept       the very item it was put down as, never changed, or empty for a plain one (see
 *                   {@link PieceDefinition#keepsData})
 */
public record DataPiece(Holder<PieceDefinition> definition, int column, int row, boolean sideAlongX, float turn, ItemStack kept) implements ModelPiece {
	public static final ResourceLocation KIND = Amalgam.id("data_piece");
	private static final Codec<Holder<PieceDefinition>> DEFINITION = RegistryFixedCodec.create(PieceDefinition.REGISTRY);
	/** How it's saved: its definition by name, its spot, its turn, and the item it keeps, if any. */
	public static final MapCodec<DataPiece> CODEC = ExtraCodecs.validate(RecordCodecBuilder.<DataPiece>mapCodec(fields -> fields.group(
			DEFINITION.fieldOf("Piece").forGetter(DataPiece::definition),
			Codec.INT.fieldOf("Column").forGetter(DataPiece::column),
			Codec.INT.fieldOf("Row").forGetter(DataPiece::row),
			Codec.BOOL.fieldOf("SideAlongX").forGetter(DataPiece::sideAlongX),
			Codec.FLOAT.fieldOf("Turn").forGetter(DataPiece::turn),
			OptionalFields.of(ItemStack.CODEC, "Item").forGetter(piece -> piece.kept.isEmpty() ? Optional.empty() : Optional.of(piece.kept)))
			.apply(fields, (definition, column, row, sideAlongX, turn, kept) -> new DataPiece(definition, column, row, sideAlongX, turn, kept.orElse(ItemStack.EMPTY)))),
			DataPiece::onItsGrid);

	private static final Codec<Direction> SIDE = ExtraCodecs.validate(Direction.CODEC, side -> side.getAxis().isHorizontal() ? DataResult.success(side)
			: DataResult.error(() -> "faces " + side + ", not a side"));
	/**
	 * A data piece as 0.2.0 and before saved it, under the kind amalgam_lib:grid, facing one of four sides: read as the
	 * same piece turned that way, and saved again as a data piece.
	 */
	public static final MapCodec<DataPiece> GRID_CODEC = ExtraCodecs.validate(RecordCodecBuilder.<DataPiece>mapCodec(fields -> fields.group(
			DEFINITION.fieldOf("Piece").forGetter(DataPiece::definition),
			Codec.INT.fieldOf("Column").forGetter(DataPiece::column),
			Codec.INT.fieldOf("Row").forGetter(DataPiece::row),
			Codec.BOOL.fieldOf("SideAlongX").forGetter(DataPiece::sideAlongX),
			SIDE.fieldOf("Facing").forGetter(piece -> Direction.fromYRot(piece.turn() + 180.0F)))
			.apply(fields, (definition, column, row, sideAlongX, facing) -> new DataPiece(definition, column, row, sideAlongX, Turning.degrees(facing)))),
			DataPiece::onItsGrid);

	public DataPiece {
		turn = Mth.positiveModulo(turn, 360.0F);
	}

	/** A data piece that keeps no item. */
	public DataPiece(Holder<PieceDefinition> definition, int column, int row, boolean sideAlongX, float turn) {
		this(definition, column, row, sideAlongX, turn, ItemStack.EMPTY);
	}

	// A definition can change under pieces saved with it: one whose spot is no longer on its grid doesn't load.
	private static DataResult<DataPiece> onItsGrid(DataPiece piece) {
		PieceDefinition.Grid grid = piece.definition.value().grid();
		return piece.column >= 0 && piece.column < grid.side().size() && piece.row >= 0 && piece.row < grid.depth().size() ? DataResult.success(piece)
				: DataResult.error(() -> "column " + piece.column + ", row " + piece.row + " isn't on its definition's grid");
	}

	/** Where the held item would go used as {@code context} describes (see {@link AmalgamBlock#aimOrBeside}). */
	public static Placement placement(BlockPlaceContext context, Holder.Reference<PieceDefinition> definition) {
		return AmalgamBlock.aimOrBeside(context, point -> at(context, definition, point));
	}

	// On the spot of its grid nearest a point.
	private static Placement at(BlockPlaceContext context, Holder.Reference<PieceDefinition> definition, Vec3 point) {
		PieceDefinition defined = definition.value();
		BlockPos pos = BlockPos.containing(point);
		double x = (point.x - pos.getX()) * 16, z = (point.z - pos.getZ()) * 16;
		// Across the view of whoever puts it down is x when they look north or south.
		boolean sideAlongX = !defined.directionalGrid() || context.getHorizontalDirection().getAxis() == Direction.Axis.Z;
		int column = nearest(defined.grid().side(), sideAlongX ? x : z), row = nearest(defined.grid().depth(), sideAlongX ? z : x);
		float turn = Turning.towardPlacer(context, defined.directions());
		// Only kept when there's something to keep, so a plain one is saved as one that keeps nothing.
		ItemStack held = context.getItemInHand();
		ItemStack kept = defined.keepsData() && !isPlain(held) ? held.copyWithCount(1) : ItemStack.EMPTY;
		return new Placement(pos, new DataPiece(definition, column, row, sideAlongX, turn, kept));
	}

	// With no data of its own: no different from a new one (which can have some already, like a tool's damage).
	private static boolean isPlain(ItemStack stack) {
		return !stack.hasTag() || ItemStack.isSameItemSameTags(stack, new ItemStack(stack.getItem()));
	}

	private static int nearest(List<Double> spots, double at) {
		int best = 0;
		for (int i = 1; i < spots.size(); i++)
			if (Math.abs(spots.get(i) - at) < Math.abs(spots.get(best) - at))
				best = i;
		return best;
	}

	@Override
	public double middleX() {
		PieceDefinition.Grid grid = definition.value().grid();
		return sideAlongX ? grid.side().get(column) : grid.depth().get(row);
	}

	@Override
	public double middleZ() {
		PieceDefinition.Grid grid = definition.value().grid();
		return sideAlongX ? grid.depth().get(row) : grid.side().get(column);
	}

	@Override
	public ResourceLocation kind() {
		return KIND;
	}

	@Override
	public ResourceLocation model() {
		return definition.value().model();
	}

	// Drawn the same whatever item it keeps, which is left out: an item stack is only ever equal to itself.
	@Override
	public Object look() {
		return kept.isEmpty() ? this : new DataPiece(definition, column, row, sideAlongX, turn);
	}

	// A box of its model moved from the middle of the block to its spot, facing north: the library turns it.
	private VoxelShape box(List<Double> box) {
		double x = middleX() - 8, z = middleZ() - 8;
		return Block.box(box.get(0) + x, box.get(1), box.get(2) + z, box.get(3) + x, box.get(4), box.get(5) + z);
	}

	@Override
	public VoxelShape shape() {
		VoxelShape shape = Shapes.empty();
		for (List<Double> box : definition.value().boxes())
			shape = Shapes.or(shape, box(box));
		return shape;
	}

	@Override
	public VoxelShape collisionShape() {
		return shape();
	}

	// It stands on its lowest boxes, any one of them over the block below holding it up, unless it needs no support.
	@Override
	public boolean isSupported(LevelReader level, BlockPos pos) {
		return !definition.value().needsSupport() || standsOnBlockBelow(level, pos, feet());
	}

	// Every box that starts as low as its lowest one.
	private VoxelShape feet() {
		List<List<Double>> boxes = definition.value().boxes();
		double bottom = boxes.stream().mapToDouble(box -> box.get(1)).min().orElseThrow();
		VoxelShape feet = Shapes.empty();
		for (List<Double> box : boxes)
			if (box.get(1) == bottom)
				feet = Shapes.or(feet, box(box));
		return feet;
	}

	@Override
	public Direction supportSide() {
		return Direction.DOWN;
	}

	@Override
	public SoundType sound() {
		return definition.value().soundType();
	}

	@Override
	public float hardness() {
		return definition.value().hardness();
	}

	@Override
	public float crackSize() {
		return definition.value().crackSize();
	}

	@Override
	public int lightEmission() {
		return definition.value().light();
	}

	@Override
	public boolean isKindOf(ItemStack stack) {
		return stack.is(definition.value().item()) || definition.value().alsoTakenOffBy().stream().anyMatch(stack::is);
	}

	@Override
	public ItemStack item(LevelReader level) {
		return kept.isEmpty() ? new ItemStack(definition.value().item()) : kept.copy();
	}
}
