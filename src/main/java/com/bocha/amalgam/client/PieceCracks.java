package com.bocha.amalgam.client;

import com.bocha.amalgam.Amalgam;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;

import javax.annotation.Nullable;

import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.BlockDestructionProgress;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import net.minecraftforge.client.model.IQuadTransformer;

import com.bocha.amalgam.AmalgamBlock;
import com.bocha.amalgam.piece.AmalgamPiece;
import com.bocha.amalgam.piece.Turning;
import com.bocha.amalgam.AmalgamBlockEntity;

/**
 * The cracks of mining on an amalgam, drawn over just the piece being mined, on every one of its faces. The game draws
 * cracks itself by laying them over the whole block, so a piece only a few pixels wide shows whatever bit of the texture
 * happens to be where it is. Here each face gets the cracks centred on it, as big as the piece says (see
 * {@link AmalgamPiece#crackSize}), with their pixels lined up with the face's edges, and over anything drawn on it. A
 * face is everything of the piece that lies flat in one plane the same way round, however many quads that is, and the
 * cracks on a tilted one are turned with it. Only a piece's own
 * outside cracks, not what's inside it.
 * <p>
 * The game's crack textures only come in 10 stages, and small faces only show the middle of them, which is cracked
 * nearly all over from the first stage. So on some pieces (see {@link PieceModel#crackSpreads}) each face's cracks
 * spread over it from its middle a crack pixel at a time, reaching its last pixels at the last stage. The game's own
 * cracks are left off (see {@link AmalgamBakedModel}).
 * <p>
 * Cracks are drawn with the game's own, after the solid blocks. Anything see-through is drawn after that and would be
 * painted over them, so on a piece with any of that they're drawn once the see-through blocks are (see
 * {@link #drawLater}).
 */
final class PieceCracks {
	/** A pixel, in blocks. */
	private static final float PIXEL = 1.0F / 16.0F;
	/** How far along mining is at each block being mined, by everyone, as the game keeps it for drawing its cracks. */
	@Nullable
	private static final Field PROGRESS = findProgress();

	/** Cracks to draw once the see-through blocks have been, this frame. */
	private record Later(BlockPos pos, AmalgamPiece piece, AmalgamBakedModel.Cracked cracked, int stage, int packedLight) {
	}

	private static final List<Later> LATER = new ArrayList<>();

	private PieceCracks() {
	}

	// The field's name in the game as players have it (destructionProgress), or else its own name, in a dev run whose
	// game isn't obfuscated and can't translate one into the other.
	@Nullable
	private static Field findProgress() {
		try {
			return ObfuscationReflectionHelper.findField(LevelRenderer.class, "f_109409_");
		} catch (RuntimeException obfuscated) {
			try {
				return ObfuscationReflectionHelper.findField(LevelRenderer.class, "destructionProgress");
			} catch (RuntimeException named) {
				named.addSuppressed(obfuscated);
				Amalgam.LOGGER.warn("Couldn't find how far blocks are mined; amalgams will show the game's own cracks", named);
				return null;
			}
		}
	}

	/** How far along the mining of a block is, as the crack texture to show (0 to 9), or -1 if nobody is mining it. */
	static int stage(BlockPos pos) {
		if (PROGRESS == null)
			return -1;
		try {
			@SuppressWarnings("unchecked")
			Long2ObjectMap<SortedSet<BlockDestructionProgress>> all = (Long2ObjectMap<SortedSet<BlockDestructionProgress>>) PROGRESS.get(Minecraft.getInstance().levelRenderer);
			SortedSet<BlockDestructionProgress> progress = all.get(pos.asLong());
			return progress == null || progress.isEmpty() ? -1 : progress.last().getProgress();
		} catch (IllegalAccessException | ClassCastException e) {
			return -1;
		}
	}

	/** Draws the cracks on the piece being mined, at this stage. The pose is at the space's corner. */
	static void render(AmalgamBlockEntity space, int stage, PoseStack poseStack, int packedLight) {
		if (stage < 0 || stage >= ModelBakery.DESTROY_TYPES.size())
			return;
		BlockPos pos = space.getBlockPos();
		Vec3 point = MinedPart.point(pos);
		int index = point == null ? -1 : AmalgamBlock.pieceAt(space, point);
		BakedModel model = Minecraft.getInstance().getBlockRenderer().getBlockModel(space.getBlockState());
		if (index < 0 || !(model instanceof AmalgamBakedModel amalgam))
			return;
		AmalgamPiece piece = space.piece(index);
		AmalgamBakedModel.Cracked cracked = amalgam.cracked(piece);
		if (cracked == null)
			return;
		if (cracked.seeThrough()) {
			LATER.add(new Later(pos, piece, cracked, stage, packedLight));
			return;
		}
		draw(piece, cracked, stage, poseStack.last(), packedLight);
	}

	/** Draws the cracks left for after the see-through blocks, now they've been drawn. */
	static void drawLater(Vec3 camera) {
		if (LATER.isEmpty())
			return;
		PoseStack poseStack = new PoseStack();
		for (Later later : LATER) {
			poseStack.pushPose();
			poseStack.translate(later.pos().getX() - camera.x, later.pos().getY() - camera.y, later.pos().getZ() - camera.z);
			draw(later.piece(), later.cracked(), later.stage(), poseStack.last(), later.packedLight());
			poseStack.popPose();
		}
		LATER.clear();
		// The game has already drawn its own batch of cracks for this frame, so these are drawn now.
		Minecraft.getInstance().renderBuffers().crumblingBufferSource().endBatch();
	}

	private static void draw(AmalgamPiece piece, AmalgamBakedModel.Cracked cracked, int stage, PoseStack.Pose pose, int packedLight) {
		VertexConsumer consumer = Minecraft.getInstance().renderBuffers().crumblingBufferSource().getBuffer(ModelBakery.DESTROY_TYPES.get(stage));
		float size = piece.crackSize();
		// Where something is drawn in front of a side (a label's writing), that side gets them again just in front of it,
		// so they show over it too.
		PieceRenderer<AmalgamPiece> renderer = AmalgamClient.renderer(piece);
		// The faces are turned with the piece (see AmalgamBakedModel#cracked), so the side drawn on is too.
		Direction drawnOn = renderer == null ? null : renderer.drawnOn(piece);
		Direction front = drawnOn == null ? null : Turning.of(piece).turn(drawnOn);
		for (List<BakedQuad> flat : flat(cracked.faces())) {
			Vector3f origin = middleOfFace(flat, size);
			if (cracked.spreads()) {
				spread(flat, origin, size, stage, pose, consumer, packedLight);
				continue;
			}
			for (BakedQuad quad : flat) {
				crackWhole(quad, origin, size, 0.0F, pose, consumer, packedLight);
				if (quad.getDirection() == front)
					crackWhole(quad, origin, size, renderer.drawnDepth() + 0.0005F, pose, consumer, packedLight);
			}
		}
	}

	// The quads by face: those lying the same way in the same plane.
	private static Collection<List<BakedQuad>> flat(List<BakedQuad> quads) {
		Map<List<Object>, List<BakedQuad>> flat = new LinkedHashMap<>();
		for (BakedQuad quad : quads) {
			Face face = Face.of(quad, new Vector3f());
			flat.computeIfAbsent(List.of(face.facing(), rounded(face.normal()), rounded(face.across()), Math.round(face.depth() * 1024)), key -> new ArrayList<>()).add(quad);
		}
		return flat.values();
	}

	private static List<Integer> rounded(Vector3f direction) {
		return List.of(Math.round(direction.x * 100), Math.round(direction.y * 100), Math.round(direction.z * 100));
	}

	/**
	 * Where the cracks on a face are centred: its middle, moved by no more than half a crack pixel so the crack pixels
	 * line up with the face's left and top edges, and so with the pixels of its texture. Given as a point level with the
	 * space's corner: only how far across and down the face it is matters.
	 */
	private static Vector3f middleOfFace(List<BakedQuad> flat, float size) {
		float left = Float.MAX_VALUE, right = -Float.MAX_VALUE, top = Float.MAX_VALUE, bottom = -Float.MAX_VALUE;
		Face face = null;
		for (BakedQuad quad : flat) {
			face = Face.of(quad, new Vector3f());
			left = Math.min(left, face.left());
			right = Math.max(right, face.right());
			top = Math.min(top, face.top());
			bottom = Math.max(bottom, face.bottom());
		}
		// The crack texture is 16 pixels, with a pixel edge at its middle.
		float texel = size / 16.0F;
		float x = left + Math.round((right - left) / 2.0F / texel) * texel;
		float y = top + Math.round((bottom - top) / 2.0F / texel) * texel;
		return new Vector3f(face.across()).mul(x).add(new Vector3f(face.down()).mul(y));
	}

	/**
	 * The cracks over the whole of one quad of a face, centred on {@code origin}, {@code lift} blocks out in front of it.
	 * Drawn on the quad's own corners, so it fits one of any shape, slanted ones too (a crystal's points).
	 */
	private static void crackWhole(BakedQuad quad, Vector3f origin, float size, float lift, PoseStack.Pose pose, VertexConsumer consumer, int packedLight) {
		Face face = Face.of(quad, origin);
		Vector3f normal = face.normal();
		for (Vector3f corner : corners(quad)) {
			Vector3f offset = new Vector3f(corner).sub(face.origin());
			Vector3f point = corner.add(new Vector3f(normal).mul(lift));
			consumer.vertex(pose.pose(), point.x, point.y, point.z).color(1.0F, 1.0F, 1.0F, 1.0F).uv(0.5F + offset.dot(face.across()) / size, 0.5F + offset.dot(face.down()) / size)
					.uv2(packedLight).normal(pose.normal(), normal.x, normal.y, normal.z).endVertex();
		}
	}

	/** One crack pixel of a face, {@code x1} to {@code x2} across and {@code y1} to {@code y2} down from the cracks' centre. */
	private record Pixel(Face face, float x1, float x2, float y1, float y2) {
		/** How far its middle is from the cracks' centre, squared. */
		float distance() {
			return Mth.square((x1 + x2) / 2.0F) + Mth.square((y1 + y2) / 2.0F);
		}
	}

	/**
	 * Cracks spreading over a face a crack pixel at a time: the pixels nearest {@code origin} crack first, about an equal
	 * share more of them each stage, and the last ones at the last stage. Pixels equally near crack together, so they
	 * stay centred. The pixels are counted from the face's left and top edges (an edge that isn't a whole number of them
	 * in has a part pixel).
	 */
	private static void spread(List<BakedQuad> flat, Vector3f origin, float size, int stage, PoseStack.Pose pose, VertexConsumer consumer, int packedLight) {
		List<Face> faces = new ArrayList<>();
		float left = Float.MAX_VALUE, top = Float.MAX_VALUE;
		for (BakedQuad quad : flat) {
			Face face = Face.of(quad, origin);
			faces.add(face);
			left = Math.min(left, face.left());
			top = Math.min(top, face.top());
		}
		// A crack pixel, which is the size of one of the texture's on a piece that says its size right.
		float step = size * PIXEL;
		List<Pixel> pixels = new ArrayList<>();
		for (Face face : faces) {
			for (float y = top + Mth.floor((face.top() - top) / step + 0.001F) * step; y < face.bottom() - 0.0001F; y += step)
				for (float x = left + Mth.floor((face.left() - left) / step + 0.001F) * step; x < face.right() - 0.0001F; x += step)
					pixels.add(new Pixel(face, Math.max(x, face.left()), Math.min(x + step, face.right()), Math.max(y, face.top()), Math.min(y + step, face.bottom())));
		}
		if (pixels.isEmpty())
			return;
		// Nearest first.
		pixels.sort(Comparator.comparingDouble(Pixel::distance));
		int cracked = Math.max(1, Math.round(pixels.size() * (stage + 1) / (float) ModelBakery.DESTROY_TYPES.size()));
		// As far out as the last of that share, and everything else as near as it (allowing for rounding).
		float reach = pixels.get(Math.min(cracked, pixels.size()) - 1).distance() + 1.0E-6F;
		for (Pixel pixel : pixels) {
			if (pixel.distance() > reach)
				break;
			pixel.face().draw(pixel.x1(), pixel.x2(), pixel.y1(), pixel.y2(), size, 0.0F, pose, consumer, packedLight);
		}
	}

	/** The middle of a quad, in the space. */
	private static Vector3f middle(BakedQuad quad) {
		Vector3f middle = new Vector3f();
		for (Vector3f corner : corners(quad))
			middle.add(corner);
		return middle.div(4.0F);
	}

	private static Vector3f[] corners(BakedQuad quad) {
		int[] vertices = quad.getVertices();
		Vector3f[] corners = new Vector3f[4];
		for (int v = 0; v < 4; v++) {
			int at = v * IQuadTransformer.STRIDE + IQuadTransformer.POSITION;
			corners[v] = new Vector3f(Float.intBitsToFloat(vertices[at]), Float.intBitsToFloat(vertices[at + 1]), Float.intBitsToFloat(vertices[at + 2]));
		}
		return corners;
	}

	/**
	 * One quad of a piece, laid out flat around the point the cracks on its face are centred on ({@code origin}, which may
	 * be off it, in front or behind; {@code depth} is how far in front of that the quad is): across it to the right and
	 * down it as seen by someone looking at it (north is up on a top or bottom face), out to its edges {@code left},
	 * {@code right}, {@code top} and {@code bottom}, in blocks. For a rectangle, however it's tilted, across and down run
	 * along its own edges; other shapes (a crystal's points) are measured square to the way they mostly face.
	 */
	private record Face(Direction facing, Vector3f origin, Vector3f across, Vector3f down, Vector3f normal, float depth, float left, float right, float top, float bottom) {
		static Face of(BakedQuad quad, Vector3f origin) {
			Direction facing = quad.getDirection();
			Vector3f across, down;
			if (facing.getAxis() == Direction.Axis.Y) {
				across = new Vector3f(1.0F, 0.0F, 0.0F);
				down = new Vector3f(0.0F, 0.0F, facing == Direction.UP ? 1.0F : -1.0F);
			} else {
				Direction rightward = facing.getCounterClockWise();
				across = new Vector3f(rightward.getStepX(), 0.0F, rightward.getStepZ());
				down = new Vector3f(0.0F, -1.0F, 0.0F);
			}
			Vector3f normal = new Vector3f(facing.getStepX(), facing.getStepY(), facing.getStepZ());
			Vector3f[] corners = corners(quad);
			Vector3f first = new Vector3f(corners[1]).sub(corners[0]), second = new Vector3f(corners[3]).sub(corners[0]);
			boolean rectangle = first.length() > 1.0E-4F && second.length() > 1.0E-4F && Math.abs(first.normalize(new Vector3f()).dot(second.normalize(new Vector3f()))) < 0.001F
					&& new Vector3f(corners[1]).add(second).distance(corners[2]) < 1.0E-4F;
			if (rectangle) {
				Vector3f out = first.cross(second, new Vector3f()).normalize();
				if (out.dot(normal) < 0.0F)
					out.negate();
				// The edge that runs most nearly the way across would on a level face.
				first.normalize();
				second.normalize();
				Vector3f along = Math.abs(first.dot(across)) >= Math.abs(second.dot(across)) ? first : second;
				if (along.dot(across) < 0.0F)
					along.negate();
				across = along;
				down = along.cross(out, new Vector3f());
				normal = out;
			}
			float depth = middle(quad).sub(origin).dot(normal);
			float left = Float.MAX_VALUE, right = -Float.MAX_VALUE, top = Float.MAX_VALUE, bottom = -Float.MAX_VALUE;
			for (Vector3f corner : corners) {
				Vector3f offset = new Vector3f(corner).sub(origin);
				left = Math.min(left, offset.dot(across));
				right = Math.max(right, offset.dot(across));
				top = Math.min(top, offset.dot(down));
				bottom = Math.max(bottom, offset.dot(down));
			}
			return new Face(facing, new Vector3f(origin), across, down, normal, depth, left, right, top, bottom);
		}

		/** A point on the quad, {@code x} across and {@code y} down from the origin, {@code lift} blocks out in front of it. */
		private Vector3f at(float x, float y, float lift) {
			return new Vector3f(origin).add(new Vector3f(across).mul(x)).add(new Vector3f(down).mul(y)).add(new Vector3f(normal).mul(depth + lift));
		}

		/**
		 * The cracks on part of the face: {@code x1} to {@code x2} across and {@code y1} to {@code y2} down from the origin,
		 * {@code lift} blocks out in front of it. The crack texture, {@code size} blocks across, has its middle at the
		 * origin, so the cracks on any part of the face line up with those on the rest.
		 */
		void draw(float x1, float x2, float y1, float y2, float size, float lift, PoseStack.Pose pose, VertexConsumer consumer, int packedLight) {
			float[][] corners = {{x1, y1}, {x1, y2}, {x2, y2}, {x2, y1}};
			Vector3f[] points = new Vector3f[4];
			for (int v = 0; v < 4; v++)
				points[v] = at(corners[v][0], corners[v][1], lift);
			// Cracks only show from the front, so the corners go round the way that faces where the face does.
			boolean backwards = new Vector3f(points[1]).sub(points[0]).cross(new Vector3f(points[2]).sub(points[0])).dot(normal) < 0.0F;
			for (int i = 0; i < 4; i++) {
				int v = backwards ? 3 - i : i;
				Vector3f point = points[v];
				consumer.vertex(pose.pose(), point.x, point.y, point.z).color(1.0F, 1.0F, 1.0F, 1.0F).uv(0.5F + corners[v][0] / size, 0.5F + corners[v][1] / size).uv2(packedLight)
						.normal(pose.normal(), normal.x, normal.y, normal.z).endVertex();
			}
		}
	}
}
