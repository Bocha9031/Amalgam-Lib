package com.bocha.amalgam.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.function.ToIntFunction;

import javax.annotation.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShapeRenderer;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ExtractBlockOutlineRenderStateEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.client.model.standalone.SimpleUnbakedStandaloneModel;
import net.neoforged.neoforge.client.model.standalone.StandaloneModelKey;

import com.bocha.amalgam.Amalgam;
import com.bocha.amalgam.AmalgamBlock;
import com.bocha.amalgam.AmalgamBlockEntity;
import com.bocha.amalgam.piece.AmalgamPiece;
import com.bocha.amalgam.piece.GridPiece;
import com.bocha.amalgam.piece.SpotPiece;

/**
 * The amalgam on the client, and where mods say how their pieces are drawn. Say it from the mod's constructor: models are
 * loaded very early. Pieces defined in data need nothing said (their models are found in {@code models/amalgam/}).
 */
@EventBusSubscriber(modid = Amalgam.NAMESPACE, value = Dist.CLIENT)
public final class AmalgamClient {
	/** The folder of the models of pieces defined in data (see PieceType): every model in it is loaded. */
	private static final String PIECE_FOLDER = "amalgam";

	/** The baked models a piece model is made from. */
	public interface Models {
		/** A model asked for with {@link AmalgamClient#model}, or null if it isn't there. */
		@Nullable
		BlockStateModel get(Identifier model);

		/** The amalgam's block state, which the models' parts can depend on. */
		BlockState state();
	}

	private static final List<Identifier> MODELS = new CopyOnWriteArrayList<>();
	private static final List<Function<Models, PieceModel>> PIECE_MODELS = new CopyOnWriteArrayList<>();
	private static final Map<Class<?>, Function<BlockEntityRendererProvider.Context, ? extends PieceRenderer<?>>> RENDERER_MAKERS = new HashMap<>();
	private static volatile Map<Class<?>, PieceRenderer<?>> renderers = Map.of();
	/** Each piece model loaded on its own, by name, as of the last time models were loaded. */
	private static volatile Map<Identifier, StandaloneModelKey<BlockStateModel>> standalone = Map.of();

	private AmalgamClient() {
	}

	/** Has a model loaded, for a piece model to use. */
	public static void model(Identifier model) {
		MODELS.add(model);
	}

	/** Adds how a kind of piece is drawn, made each time models are baked. A null one is left out. */
	public static void pieceModel(Function<Models, PieceModel> make) {
		PIECE_MODELS.add(make);
	}

	/**
	 * Draws a kind of piece standing on spots by copying one of these models of it, in the middle of the block and facing
	 * north, turned and moved to each piece (see {@link SpotPiece#model}).
	 *
	 * @param tint the colour (ARGB) a piece is tinted, or null to draw them as their textures are
	 */
	public static <P extends SpotPiece> void spotModels(Class<P> kind, List<Identifier> names, @Nullable ToIntFunction<P> tint) {
		names.forEach(AmalgamClient::model);
		pieceModel(models -> {
			List<BlockStateModel> baked = names.stream().map(models::get).filter(Objects::nonNull).toList();
			return baked.size() == names.size() ? new SpotModels<P>(kind, piece -> baked.get(piece.model()), models.state(), tint, piece -> false) : null;
		});
	}

	/** Draws what a kind of piece's model can't, every frame. */
	public static <P extends AmalgamPiece> void pieceRenderer(Class<P> kind, Function<BlockEntityRendererProvider.Context, PieceRenderer<P>> make) {
		RENDERER_MAKERS.put(kind, make);
	}

	/** The renderer of this piece's kind, or null. */
	@Nullable
	@SuppressWarnings("unchecked")
	static <P extends AmalgamPiece> PieceRenderer<P> renderer(P piece) {
		return (PieceRenderer<P>) renderers.get(piece.getClass());
	}

	static void makeRenderers(BlockEntityRendererProvider.Context context) {
		Map<Class<?>, PieceRenderer<?>> made = new HashMap<>();
		RENDERER_MAKERS.forEach((kind, make) -> made.put(kind, make.apply(context)));
		renderers = Map.copyOf(made);
	}

	@SubscribeEvent
	public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
		event.registerBlockEntityRenderer(Amalgam.BLOCK_ENTITY.get(), AmalgamRenderer::new);
	}

	@SubscribeEvent
	public static void registerClientExtensions(RegisterClientExtensionsEvent event) {
		event.registerBlock(new AmalgamParticles(), Amalgam.BLOCK.get());
	}

	// The pieces' models aren't any block state's, so they're loaded on their own.
	@SubscribeEvent
	public static void registerModels(ModelEvent.RegisterStandalone event) {
		Set<Identifier> names = new LinkedHashSet<>(MODELS);
		// Whatever any resource pack has in the folder: which of them are used is up to each world's data.
		for (Identifier file : Minecraft.getInstance().getResourceManager().listResources("models/" + PIECE_FOLDER, file -> file.getPath().endsWith(".json")).keySet())
			names.add(file.withPath(path -> path.substring("models/".length(), path.length() - ".json".length())));
		Map<Identifier, StandaloneModelKey<BlockStateModel>> keys = new HashMap<>();
		for (Identifier name : names) {
			StandaloneModelKey<BlockStateModel> key = new StandaloneModelKey<>(name::toString);
			event.register(key, SimpleUnbakedStandaloneModel.blockStateModel(name));
			keys.put(name, key);
		}
		standalone = Map.copyOf(keys);
	}

	// The amalgam's model, from whichever resource pack, draws the pieces in its space with theirs (see AmalgamBakedModel).
	@SubscribeEvent
	public static void wrapModels(ModelEvent.ModifyBakingResult event) {
		ModelBakery.BakingResult result = event.getBakingResult();
		Map<Identifier, StandaloneModelKey<BlockStateModel>> keys = standalone;
		BlockState state = Amalgam.BLOCK.get().defaultBlockState();
		Models access = new Models() {
			@Override
			public BlockStateModel get(Identifier model) {
				StandaloneModelKey<BlockStateModel> key = keys.get(model);
				return key == null ? null : result.standaloneModels().get(key);
			}

			@Override
			public BlockState state() {
				return state;
			}
		};
		List<PieceModel> kinds = new ArrayList<>();
		for (Function<Models, PieceModel> make : PIECE_MODELS) {
			PieceModel made = make.apply(access);
			if (made != null)
				kinds.add(made);
		}
		// The pieces defined in data, which know their own models.
		Map<Identifier, BlockStateModel> defined = new HashMap<>();
		keys.forEach((name, key) -> {
			BlockStateModel model = result.standaloneModels().get(key);
			if (model != null && name.getPath().startsWith(PIECE_FOLDER + "/"))
				defined.put(name, model);
		});
		BlockStateModel missing = result.missingModels().block();
		kinds.add(new SpotModels<>(GridPiece.class, piece -> defined.getOrDefault(piece.type().model(), missing), state, null, piece -> piece.type().crackOutsideOnly()));
		// Every state is the same apart from how much light it gives off.
		for (BlockState each : Amalgam.BLOCK.get().getStateDefinition().getPossibleStates())
			result.blockStateModels().computeIfPresent(each, (location, model) -> new AmalgamBakedModel(model, kinds));
	}

	// Only the piece of an amalgam the cursor is on is outlined, not every one in the space, since that's the one a click or
	// mining acts on. Drawn the same way and colour as the normal block outline.
	@SubscribeEvent
	public static void outlinePart(ExtractBlockOutlineRenderStateEvent event) {
		BlockPos pos = event.getBlockPos();
		if (!(event.getBlockState().getBlock() instanceof AmalgamBlock block))
			return;
		VoxelShape part = block.partShapeAt(event.getLevel(), pos, event.getHitResult().getLocation());
		if (part == null)
			return;
		float lineWidth = Minecraft.getInstance().gameRenderer.getGameRenderState().windowRenderState.appropriateLineWidth;
		event.addCustomRenderer((outline, buffers, poseStack, translucentPass, levelState) -> {
			if (outline.isTranslucent() == translucentPass) {
				Vec3 camera = levelState.cameraRenderState.pos;
				double x = pos.getX() - camera.x, y = pos.getY() - camera.y, z = pos.getZ() - camera.z;
				if (outline.highContrast())
					ShapeRenderer.renderShape(poseStack, buffers.getBuffer(RenderTypes.secondaryBlockOutline()), part, x, y, z, 0xFF000000, 7.0F);
				ShapeRenderer.renderShape(poseStack, buffers.getBuffer(RenderTypes.lines()), part, x, y, z, outline.highContrast() ? 0xFF57FFE1 : ARGB.black(102), lineWidth);
				buffers.endLastBatch();
			}
			return true;
		});
	}

	// For the cracks on see-through pieces, which have to go on after what they're on.
	@SubscribeEvent
	public static void afterSeeThrough(RenderLevelStageEvent.AfterTranslucentBlocks event) {
		PieceCracks.drawLater(event.getLevelRenderState().cameraRenderState.pos);
	}

	/** One piece of an amalgam broke off (by its number among the pieces, still there): its bits fly off it. */
	public static void pieceBroken(BlockPos pos, int index) {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.level != null && minecraft.level.getBlockEntity(pos) instanceof AmalgamBlockEntity space && index >= 0 && index < space.size())
			AmalgamParticles.burst(minecraft.level, pos, space.getBlockState(), space.piece(index), minecraft.particleEngine);
	}
}
