package com.bocha.amalgam.piece;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.ArrayVoxelShape;
import net.minecraft.world.phys.shapes.BitSetDiscreteVoxelShape;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A piece's turn (see {@link AmalgamPiece#turn}) worked out in its space: so far clockwise looking down, about a vertical
 * line through its pivot. Points, boxes and hitboxes here are in the space, in blocks from its lower corner.
 * <p>
 * The game's hitboxes are made of boxes lined up with the block, so a hitbox turned between quarter turns can only be
 * held as near as they allow: it's cut into strips across x a quarter pixel wide, each as deep along z as the turned
 * hitbox is anywhere across it, on a grid of quarter pixels. That's never smaller than the turned boxes, and never more
 * than about a third of a pixel bigger, and it's what's walked into. Lines of sight, though, hit the turned boxes
 * exactly (see {@link #together}), and so does everything the library works out itself: the outline, which piece is
 * aimed at, and whether two pieces overlap.
 */
public final class Turning {
	/** No turn at all. */
	public static final Turning NONE = new Turning(0.0F, 0.0, 0.0);
	/** How finely a hitbox turned between quarter turns is cut: a quarter pixel, in blocks. */
	private static final double STEP = 1.0 / 64.0;
	/** Hitboxes that meet by less than this, in blocks, only touch. */
	private static final double TOUCHING = 1.0E-7;

	private final float degrees;
	/** Its pivot, in blocks. */
	private final double pivotX, pivotZ;
	/** How many quarter turns it is, worked exactly, or -1 for one between them. */
	private final int quarters;
	private final double cos, sin;

	private Turning(float degrees, double pivotX, double pivotZ) {
		this.degrees = Mth.positiveModulo(degrees, 360.0F);
		this.pivotX = pivotX;
		this.pivotZ = pivotZ;
		quarters = this.degrees % 90.0F == 0.0F ? (int) (this.degrees / 90.0F) : -1;
		double radians = Math.toRadians(this.degrees);
		cos = switch (quarters) {
			case 0 -> 1.0;
			case 1, 3 -> 0.0;
			case 2 -> -1.0;
			default -> Math.cos(radians);
		};
		sin = switch (quarters) {
			case 0, 2 -> 0.0;
			case 1 -> 1.0;
			case 3 -> -1.0;
			default -> Math.sin(radians);
		};
	}

	/** A piece's own turn, about its own pivot. */
	public static Turning of(AmalgamPiece piece) {
		float degrees = piece.turn();
		return Mth.positiveModulo(degrees, 360.0F) == 0.0F ? NONE : new Turning(degrees, piece.pivotX() / 16.0, piece.pivotZ() / 16.0);
	}

	/** A turn of so many degrees clockwise about a pivot ({@code pivotX}, {@code pivotZ}, in pixels). */
	public static Turning of(float degrees, double pivotX, double pivotZ) {
		return Mth.positiveModulo(degrees, 360.0F) == 0.0F ? NONE : new Turning(degrees, pivotX / 16.0, pivotZ / 16.0);
	}

	/**
	 * The turn, in degrees, of a piece placed now by whoever {@code context} says, with its front facing back toward
	 * them: the way they look, to the nearest of {@code directions} steps evenly apart (1, 4, 8 or 16), as a skull or a
	 * banner turns. With 1 it always faces north; with 4 it faces the way a block's facing would. With nobody placing it,
	 * it faces south, as though from someone looking north.
	 */
	public static float towardPlacer(BlockPlaceContext context, int directions) {
		if (directions != 1 && directions != 4 && directions != 8 && directions != 16)
			throw new IllegalArgumentException("A piece's directions are 1, 4, 8 or 16, not " + directions);
		// A view's yaw is measured clockwise from looking south, so it's also the way back to them measured from north.
		float yaw = context.getPlayer() == null ? 180.0F : context.getRotation();
		float step = 360.0F / directions;
		return Mth.positiveModulo(Math.round(yaw / step) * step, 360.0F);
	}

	/**
	 * The turn, in degrees, of a piece facing one side: none for north, 90 for east. For a piece that turns by a side of
	 * its own, such as the wall it hangs on.
	 */
	public static float degrees(Direction facing) {
		return (facing.toYRot() + 180.0F) % 360.0F;
	}

	/** The side nearest the way a piece with this turn faces. */
	private static Direction nearestSide(float degrees) {
		return Direction.fromYRot(degrees + 180.0F);
	}

	public boolean isNone() {
		return quarters == 0;
	}

	/** How far it turns, clockwise looking down, from 0 to under 360. */
	public float degrees() {
		return degrees;
	}

	/** Where the line it turns about is across x, in blocks. */
	public double pivotX() {
		return pivotX;
	}

	/** Where the line it turns about is across z, in blocks. */
	public double pivotZ() {
		return pivotZ;
	}

	/** A point turned. */
	public Vec3 turn(Vec3 point) {
		double x = point.x - pivotX, z = point.z - pivotZ;
		return new Vec3(pivotX + x * cos - z * sin, point.y, pivotZ + x * sin + z * cos);
	}

	/** A point turned back: where it would be if what it's on weren't turned. */
	public Vec3 turnBack(Vec3 point) {
		double x = point.x - pivotX, z = point.z - pivotZ;
		return new Vec3(pivotX + x * cos + z * sin, point.y, pivotZ - x * sin + z * cos);
	}

	/** The side nearest the way a side of something turned now faces. Up and down stay as they are. */
	public Direction turn(Direction side) {
		return quarters == 0 || side.getAxis() == Direction.Axis.Y ? side : nearestSide(degrees(side) + degrees);
	}

	/** The side of something turned nearest the way a side of its space faces: {@link #turn(Direction)} undone. */
	public Direction turnBack(Direction side) {
		return quarters == 0 || side.getAxis() == Direction.Axis.Y ? side : nearestSide(degrees(side) - degrees);
	}

	/**
	 * Where something turned was hit, turned back: the point on it, and the side of it, as though it weren't turned. The
	 * point is still in the world, in the same block. {@code shape} is what was hit, before its turn: the side is that of
	 * its face the point is on, as the hit's own side, already the nearest to a turned face, can't always be turned back
	 * (a face turned an eighth is as near one side as the next).
	 */
	public BlockHitResult turnBack(BlockHitResult hit, VoxelShape shape) {
		if (quarters == 0)
			return hit;
		Vec3 corner = Vec3.atLowerCornerOf(hit.getBlockPos());
		Vec3 at = turnBack(hit.getLocation().subtract(corner));
		Direction side = turnBack(hit.getDirection());
		if (quarters < 0) {
			// The face nearest the point; where it's on more than one (an edge), the one its own side says, if it's one.
			Direction said = side;
			double nearest = Double.MAX_VALUE;
			for (AABB box : shape.toAabbs()) {
				for (Direction face : Direction.values()) {
					double off = distanceToFace(box, face, at);
					if (off < nearest - TOUCHING || (off <= nearest + TOUCHING && face == said)) {
						nearest = Math.min(nearest, off);
						side = face;
					}
				}
			}
		}
		return new BlockHitResult(at.add(corner), side, hit.getBlockPos(), hit.isInside());
	}

	private static double distanceToFace(AABB box, Direction face, Vec3 at) {
		double x = Mth.clamp(at.x, box.minX, box.maxX), y = Mth.clamp(at.y, box.minY, box.maxY), z = Mth.clamp(at.z, box.minZ, box.maxZ);
		switch (face) {
			case WEST -> x = box.minX;
			case EAST -> x = box.maxX;
			case DOWN -> y = box.minY;
			case UP -> y = box.maxY;
			case NORTH -> z = box.minZ;
			case SOUTH -> z = box.maxZ;
		}
		return at.distanceTo(new Vec3(x, y, z));
	}

	/** A hitbox turned: see {@link #together}. */
	public VoxelShape turn(VoxelShape shape) {
		return together(List.of(shape), List.of(this));
	}

	/**
	 * Hitboxes (in the same space), each turned its own way: {@code shapes.get(i)} by {@code turnings.get(i)}, made in one
	 * go. Turned a quarter at a time it's exact, as the game's own hitboxes are; turned between, it's the strips the game
	 * can hold (see above), and a line of sight ({@link VoxelShape#clip}) hits it exactly where the turned boxes are.
	 */
	public static VoxelShape together(List<VoxelShape> shapes, List<Turning> turnings) {
		boolean turned = false;
		for (Turning turning : turnings)
			turned |= !turning.isNone();
		if (!turned) {
			VoxelShape all = Shapes.empty();
			for (VoxelShape shape : shapes)
				all = Shapes.or(all, shape);
			return all;
		}
		List<AABB> boxes = new ArrayList<>();
		boolean between = false;
		for (int i = 0; i < shapes.size(); i++) {
			Turning turning = turnings.get(i);
			between |= turning.quarters < 0;
			for (AABB box : shapes.get(i).toAabbs()) {
				if (turning.quarters == 0)
					boxes.add(box);
				else if (turning.quarters > 0)
					boxes.add(turning.bounds(box));
				else
					turning.strips(box, boxes);
			}
		}
		if (boxes.isEmpty())
			return Shapes.empty();
		double[] xs = edges(boxes, Direction.Axis.X), ys = edges(boxes, Direction.Axis.Y), zs = edges(boxes, Direction.Axis.Z);
		BitSetDiscreteVoxelShape cells = new BitSetDiscreteVoxelShape(xs.length - 1, ys.length - 1, zs.length - 1);
		for (AABB box : boxes) {
			int x2 = Arrays.binarySearch(xs, box.maxX), y2 = Arrays.binarySearch(ys, box.maxY), z2 = Arrays.binarySearch(zs, box.maxZ);
			for (int x = Arrays.binarySearch(xs, box.minX); x < x2; x++)
				for (int y = Arrays.binarySearch(ys, box.minY); y < y2; y++)
					for (int z = Arrays.binarySearch(zs, box.minZ); z < z2; z++)
						cells.fill(x, y, z);
		}
		return between ? new TurnedShape(cells, xs, ys, zs, List.copyOf(shapes), List.copyOf(turnings)) : new Cells(cells, xs, ys, zs);
	}

	/** Every edge of these boxes along one axis, in order, once each. */
	private static double[] edges(List<AABB> boxes, Direction.Axis axis) {
		double[] edges = new double[boxes.size() * 2];
		for (int i = 0; i < boxes.size(); i++) {
			edges[i * 2] = boxes.get(i).min(axis);
			edges[i * 2 + 1] = boxes.get(i).max(axis);
		}
		Arrays.sort(edges);
		int count = 0;
		for (double edge : edges)
			if (count == 0 || edge != edges[count - 1])
				edges[count++] = edge;
		return Arrays.copyOf(edges, count);
	}

	/** Hitboxes as the game's own kind, just as they are: hit by a line of sight as the game's own are. */
	private static final class Cells extends ArrayVoxelShape {
		Cells(BitSetDiscreteVoxelShape cells, double[] xs, double[] ys, double[] zs) {
			super(cells, xs, ys, zs);
		}
	}

	/**
	 * Turned hitboxes as the game's own kind, made of strips (see {@link #together}), but hit by a line of sight exactly
	 * where the turned boxes are: the line is turned back onto each unturned hitbox, and where it hits turned again.
	 */
	private static final class TurnedShape extends ArrayVoxelShape {
		private final List<VoxelShape> shapes;
		private final List<Turning> turnings;

		TurnedShape(BitSetDiscreteVoxelShape cells, double[] xs, double[] ys, double[] zs, List<VoxelShape> shapes, List<Turning> turnings) {
			super(cells, xs, ys, zs);
			this.shapes = shapes;
			this.turnings = turnings;
		}

		@Nullable
		@Override
		public BlockHitResult clip(Vec3 from, Vec3 to, BlockPos pos) {
			Vec3 corner = Vec3.atLowerCornerOf(pos);
			BlockHitResult nearest = null;
			double nearestDistance = Double.MAX_VALUE;
			for (int i = 0; i < shapes.size(); i++) {
				Turning turning = turnings.get(i);
				BlockHitResult hit = shapes.get(i).clip(turning.turnBack(from.subtract(corner)).add(corner), turning.turnBack(to.subtract(corner)).add(corner), pos);
				if (hit == null)
					continue;
				Vec3 at = turning.turn(hit.getLocation().subtract(corner)).add(corner);
				double distance = at.distanceToSqr(from);
				if (distance < nearestDistance) {
					nearest = new BlockHitResult(at, turning.turn(hit.getDirection()), pos, hit.isInside());
					nearestDistance = distance;
				}
			}
			return nearest;
		}
	}

	/** The smallest box lined up with the block that holds this hitbox turned. */
	public AABB bounds(VoxelShape shape) {
		AABB bounds = null;
		for (AABB box : shape.toAabbs())
			bounds = bounds == null ? bounds(box) : bounds.minmax(bounds(box));
		return bounds == null ? new AABB(pivotX, 0.0, pivotZ, pivotX, 0.0, pivotZ) : bounds;
	}

	private AABB bounds(AABB box) {
		double minX = Double.MAX_VALUE, minZ = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
		for (double[] corner : corners(box)) {
			minX = Math.min(minX, corner[0]);
			maxX = Math.max(maxX, corner[0]);
			minZ = Math.min(minZ, corner[1]);
			maxZ = Math.max(maxZ, corner[1]);
		}
		return new AABB(minX, box.minY, minZ, maxX, box.maxY, maxZ);
	}

	/** A box's corners across x and z, turned, in order around it. */
	private double[][] corners(AABB box) {
		double[][] corners = {{box.minX, box.minZ}, {box.maxX, box.minZ}, {box.maxX, box.maxZ}, {box.minX, box.maxZ}};
		for (double[] corner : corners) {
			double x = corner[0] - pivotX, z = corner[1] - pivotZ;
			corner[0] = pivotX + x * cos - z * sin;
			corner[1] = pivotZ + x * sin + z * cos;
		}
		return corners;
	}

	/**
	 * A box turned between quarter turns, as strips across x on the quarter pixel grid. Each strip reaches as far along z
	 * as the turned box does anywhere across it, rounded out to the grid; strips next to each other that reach the same
	 * go together.
	 */
	private void strips(AABB box, List<AABB> strips) {
		double[][] corners = corners(box);
		double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE;
		for (double[] corner : corners) {
			minX = Math.min(minX, corner[0]);
			maxX = Math.max(maxX, corner[0]);
		}
		int first = Mth.floor(minX / STEP + 1.0E-6), last = Mth.ceil(maxX / STEP - 1.0E-6);
		// The strips so far that reach the same, from {@code from}, not yet added.
		int from = first;
		double fromNear = 0.0, fromFar = 0.0;
		for (int strip = first; strip <= last; strip++) {
			double near = 0.0, far = 0.0;
			if (strip < last) {
				double[] reach = reachAlongZ(corners, strip * STEP, (strip + 1) * STEP);
				if (reach != null) {
					near = Mth.floor(reach[0] / STEP + 1.0E-6) * STEP;
					far = Mth.ceil(reach[1] / STEP - 1.0E-6) * STEP;
				}
			}
			if (strip > from && near == fromNear && far == fromFar)
				continue;
			if (strip > from && fromFar > fromNear)
				strips.add(new AABB(from * STEP, box.minY, fromNear, strip * STEP, box.maxY, fromFar));
			from = strip;
			fromNear = near;
			fromFar = far;
		}
	}

	/**
	 * How far along z a turned box (its corners in order around it) reaches anywhere from {@code x1} to {@code x2} across
	 * x, as {nearest, furthest}, or null if it doesn't reach that far across.
	 */
	@Nullable
	private static double[] reachAlongZ(double[][] corners, double x1, double x2) {
		double near = Double.MAX_VALUE, far = -Double.MAX_VALUE;
		for (int i = 0; i < corners.length; i++) {
			double[] a = corners[i], b = corners[(i + 1) % corners.length];
			if (a[0] >= x1 && a[0] <= x2) {
				near = Math.min(near, a[1]);
				far = Math.max(far, a[1]);
			}
			// Where this side crosses either edge of the strip.
			for (double x : new double[] {x1, x2}) {
				if (a[0] == b[0] || (a[0] - x) * (b[0] - x) > 0.0)
					continue;
				double z = a[1] + (x - a[0]) / (b[0] - a[0]) * (b[1] - a[1]);
				near = Math.min(near, z);
				far = Math.max(far, z);
			}
		}
		return near > far ? null : new double[] {near, far};
	}

	/** Whether two hitboxes, each turned its own way, overlap rather than only touch, worked out exactly. */
	public static boolean overlap(VoxelShape a, Turning aTurning, VoxelShape b, Turning bTurning) {
		if (a.isEmpty() || b.isEmpty())
			return false;
		List<AABB> bBoxes = b.toAabbs();
		for (AABB aBox : a.toAabbs()) {
			double[][] aCorners = aTurning.corners(aBox);
			for (AABB bBox : bBoxes) {
				if (aBox.minY >= bBox.maxY - TOUCHING || bBox.minY >= aBox.maxY - TOUCHING)
					continue;
				double[][] bCorners = bTurning.corners(bBox);
				if (!apartAlongSides(aCorners, aCorners, bCorners) && !apartAlongSides(bCorners, aCorners, bCorners))
					return true;
			}
		}
		return false;
	}

	/**
	 * Whether two turned boxes (corners in order around each) are apart along either of the sides of {@code sides}: for
	 * boxes, a gap along some side of one of them is the only way they can be apart.
	 */
	private static boolean apartAlongSides(double[][] sides, double[][] a, double[][] b) {
		for (int i = 0; i < 2; i++) {
			double alongX = sides[i + 1][0] - sides[i][0], alongZ = sides[i + 1][1] - sides[i][1];
			double length = Math.sqrt(alongX * alongX + alongZ * alongZ);
			if (length == 0.0)
				continue;
			double aMin = Double.MAX_VALUE, aMax = -Double.MAX_VALUE, bMin = Double.MAX_VALUE, bMax = -Double.MAX_VALUE;
			for (int c = 0; c < 4; c++) {
				double aAt = a[c][0] * alongX + a[c][1] * alongZ, bAt = b[c][0] * alongX + b[c][1] * alongZ;
				aMin = Math.min(aMin, aAt);
				aMax = Math.max(aMax, aAt);
				bMin = Math.min(bMin, bAt);
				bMax = Math.max(bMax, bAt);
			}
			if (aMax <= bMin + TOUCHING * length || bMax <= aMin + TOUCHING * length)
				return true;
		}
		return false;
	}
}
