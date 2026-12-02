package com.bocha.amalgam.piece;

import com.bocha.amalgam.Amalgam;
import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import com.bocha.amalgam.AmalgamBlock;

/**
 * A plain decoration in an amalgam, standing on one spot of its grid, everything about it coming from its definition (see
 * {@link PieceType}). It holds nothing of its own, and gives back a fresh one of its item.
 *
 * @param id     the definition's name
 * @param type   the definition
 * @param column which of the grid's "side" places it's on
 * @param row    which of its "depth" places
 * @param facing which way its model's front faces, like a block's facing
 * @param sideAlongX whether its grid's "side" places run along x, and "depth" along z, or the other way about
 */
public record GridPiece(ResourceLocation id, PieceType type, int column, int row, Direction facing, boolean sideAlongX) implements SpotPlaced {
	public static final ResourceLocation KIND = Amalgam.id("grid");
	/** Saved with each piece, for upgrades (see {@link AmalgamPieces#upgrade}) to tell what was saved before a change. */
	public static final int VERSION = 1;

	/** Where the held item would go used as {@code context} describes (see {@link AmalgamBlock#aimOrBeside}). */
	public static Placement placement(BlockPlaceContext context, Holder.Reference<PieceType> definition) {
		return AmalgamBlock.aimOrBeside(context, point -> at(context, definition, point));
	}

	// On the spot of its grid nearest a point.
	private static Placement at(BlockPlaceContext context, Holder.Reference<PieceType> definition, Vec3 point) {
		PieceType type = definition.value();
		BlockPos pos = BlockPos.containing(point);
		Direction facing = type.facesPlayer() ? context.getHorizontalDirection().getOpposite() : Direction.NORTH;
		double x = (point.x - pos.getX()) * 16, z = (point.z - pos.getZ()) * 16;
		// Across the view of whoever puts it down is x when they look north or south.
		boolean sideAlongX = !type.directionalGrid() || context.getHorizontalDirection().getAxis() == Direction.Axis.Z;
		int column = nearest(type.grid().side(), sideAlongX ? x : z), row = nearest(type.grid().depth(), sideAlongX ? z : x);
		return new Placement(pos, new GridPiece(definition.key().location(), type, column, row, facing, sideAlongX));
	}

	// For a piece saved without which way its grid lies: as it was then, going by the way it faces.
	private static boolean sideAlongX(PieceType type, Direction facing) {
		return !type.directionalGrid() || !type.facesPlayer() || facing.getAxis() == Direction.Axis.Z;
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
		return sideAlongX ? type.grid().side().get(column) : type.grid().depth().get(row);
	}

	@Override
	public double middleZ() {
		return sideAlongX ? type.grid().depth().get(row) : type.grid().side().get(column);
	}

	@Override
	public ResourceLocation kind() {
		return KIND;
	}

	// A box of its model, turned the way it faces about its middle (as SpotModels turns the model) and moved to its spot.
	private VoxelShape box(List<Double> box) {
		double x1 = box.get(0) - 8, z1 = box.get(2) - 8, x2 = box.get(3) - 8, z2 = box.get(5) - 8;
		double[] turned = switch (facing) {
			case EAST -> new double[] {-z2, x1, -z1, x2};
			case SOUTH -> new double[] {-x2, -z2, -x1, -z1};
			case WEST -> new double[] {z1, -x2, z2, -x1};
			default -> new double[] {x1, z1, x2, z2};
		};
		return Block.box(middleX() + turned[0], box.get(1), middleZ() + turned[1], middleX() + turned[2], box.get(4), middleZ() + turned[3]);
	}

	@Override
	public VoxelShape shape() {
		VoxelShape shape = Shapes.empty();
		for (List<Double> box : type.boxes())
			shape = Shapes.or(shape, box(box));
		return shape;
	}

	@Override
	public VoxelShape collisionShape() {
		return shape();
	}

	// It needs some of the top face of the block below under its first box.
	@Override
	public boolean isSupported(LevelReader level, BlockPos pos) {
		BlockPos below = pos.below();
		VoxelShape top = level.getBlockState(below).getBlockSupportShape(level, below).getFaceShape(Direction.UP);
		return Shapes.joinIsNotEmpty(top, Shapes.create(box(type.boxes().get(0)).bounds().setMinY(0).setMaxY(1)), BooleanOp.AND);
	}

	@Override
	public Direction supportSide() {
		return Direction.DOWN;
	}

	@Override
	public SoundType sound() {
		return type.soundType();
	}

	@Override
	public float hardness() {
		return type.hardness();
	}

	@Override
	public float crackSize() {
		return type.crackSize();
	}

	@Override
	public float lightEmission() {
		return type.light();
	}

	@Override
	public boolean isKindOf(ItemStack stack) {
		return stack.is(type.item()) || type.alsoTakenOffBy().stream().anyMatch(stack::is);
	}

	@Override
	public ItemStack item(LevelReader level) {
		return new ItemStack(type.item());
	}

	@Override
	public void save(CompoundTag tag, HolderLookup.Provider registries) {
		tag.putInt("Version", VERSION);
		tag.putString("Piece", id.toString());
		tag.putInt("Column", column);
		tag.putInt("Row", row);
		tag.putString("Facing", facing.getSerializedName());
		tag.putBoolean("SideAlongX", sideAlongX);
	}

	@Nullable
	public static GridPiece load(CompoundTag tag, HolderLookup.Provider registries) {
		ResourceLocation id = ResourceLocation.tryParse(tag.getString("Piece"));
		Direction facing = Direction.byName(tag.getString("Facing"));
		if (id == null || facing == null || facing.getAxis() == Direction.Axis.Y)
			return null;
		PieceType type = registries.lookup(PieceType.REGISTRY).flatMap(types -> types.get(ResourceKey.create(PieceType.REGISTRY, id))).map(Holder::value).orElse(null);
		if (type == null) {
			Amalgam.LOGGER.warn("Dropping an amalgam piece with no definition: {}", id);
			return null;
		}
		int column = tag.getInt("Column"), row = tag.getInt("Row");
		if (column < 0 || column >= type.grid().side().size() || row < 0 || row >= type.grid().depth().size())
			return null;
		return new GridPiece(id, type, column, row, facing, tag.contains("SideAlongX") ? tag.getBoolean("SideAlongX") : sideAlongX(type, facing));
	}
}
