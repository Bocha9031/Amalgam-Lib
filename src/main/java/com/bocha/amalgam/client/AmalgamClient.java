package com.bocha.amalgam.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.function.ToIntFunction;

import javax.annotation.Nullable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.client.event.RenderHighlightEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.extensions.common.IClientBlockExtensions;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

import com.bocha.amalgam.Amalgam;
import com.bocha.amalgam.AmalgamBlock;
import com.bocha.amalgam.AmalgamBlockEntity;
import com.bocha.amalgam.piece.AmalgamPiece;
import com.bocha.amalgam.piece.DataPiece;
import com.bocha.amalgam.piece.ModelPiece;
import com.bocha.amalgam.piece.Turning;

/**
 * The amalgam on the client, and where mods say how their pieces are drawn. Say it from the mod's constructor: models are
 * loaded very early. Pieces defined in data need nothing said (their models are found in {@code models/amalgam/}).
 */
@Mod.EventBusSubscriber(modid = Amalgam.NAMESPACE, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class AmalgamClient {
	/** The folder of the models of pieces defined in data (see PieceDefinition): every model in it is loaded. */
	private static final String PIECE_FOLDER = "amalgam";

	/** The baked models a piece model is made from. */
	public interface Models {
		/** A model asked for with {@link AmalgamClient#model}, or null if it isn't there. */
		@Nullable
		BakedModel get(ResourceLocation model);

		/** The amalgam's block state, which the models' render types can depend on. */
		BlockState state();
	}

	private static final List<ResourceLocation> MODELS = new CopyOnWriteArrayList<>();
	private static final List<Function<Models, PieceModel>> PIECE_MODELS = new CopyOnWriteArrayList<>();
	private static final Map<Class<?>, Function<BlockEntityRendererProvider.Context, ? extends PieceRenderer<?>>> RENDERER_MAKERS = new HashMap<>();
	private static volatile Map<Class<?>, PieceRenderer<?>> renderers = Map.of();

	private AmalgamClient() {
	}

	/** Has a model loaded, for a piece model to use. */
	public static void model(ResourceLocation model) {
		MODELS.add(model);
	}

	/** Adds how a kind of piece is drawn, made each time models are baked. A null one is left out. */
	public static void pieceModel(Function<Models, PieceModel> make) {
		PIECE_MODELS.add(make);
	}

	/**
	 * Draws a kind of piece written in code by copying the one of these models each piece names (see
	 * {@link ModelPiece#model}), in the middle of the block and facing north, turned and moved to each piece. If any of
	 * them isn't there, the kind isn't drawn.
	 *
	 * @param tint the colour (ARGB) a piece is tinted, or null to draw them as their textures are
	 */
	public static <P extends ModelPiece> void spotModels(Class<P> kind, List<ResourceLocation> names, @Nullable ToIntFunction<P> tint) {
		names.forEach(AmalgamClient::model);
		pieceModel(models -> {
			Map<ResourceLocation, BakedModel> baked = new HashMap<>();
			for (ResourceLocation name : names) {
				BakedModel model = models.get(name);
				if (model == null)
					return null;
				baked.put(name, model);
			}
			return new SpotModels<P>(kind, piece -> {
				BakedModel model = baked.get(piece.model());
				if (model == null)
					throw new IllegalStateException(kind.getSimpleName() + " is drawn with " + piece.model() + ", which isn't one of the models its kind named");
				return model;
			}, models.state(), tint, piece -> false);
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

	/** The amalgam block's own client side, given by AmalgamBlock#initializeClient: its bits (see AmalgamParticles). */
	public static IClientBlockExtensions blockExtensions() {
		return new AmalgamParticles();
	}

	// What happens in the game, rather than while it loads, is on the game's own event bus.
	@SubscribeEvent
	public static void clientSetup(FMLClientSetupEvent event) {
		MinecraftForge.EVENT_BUS.addListener(AmalgamClient::outlinePart);
		MinecraftForge.EVENT_BUS.addListener(AmalgamClient::afterSeeThrough);
		MinecraftForge.EVENT_BUS.addListener(AmalgamClient::pickWithData);
	}

	@SubscribeEvent
	public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
		event.registerBlockEntityRenderer(Amalgam.BLOCK_ENTITY.get(), AmalgamRenderer::new);
	}

	// The pieces' models aren't any block state's, so they're loaded on their own.
	@SubscribeEvent
	public static void registerModels(ModelEvent.RegisterAdditional event) {
		for (ResourceLocation model : MODELS)
			event.register(model);
		// Whatever any resource pack has in the folder: which of them are used is up to each world's data.
		for (ResourceLocation file : Minecraft.getInstance().getResourceManager().listResources("models/" + PIECE_FOLDER, file -> file.getPath().endsWith(".json")).keySet())
			event.register(file.withPath(path -> path.substring("models/".length(), path.length() - ".json".length())));
	}

	// The amalgam's model, from whichever resource pack, draws the pieces in its space with theirs (see AmalgamBakedModel).
	@SubscribeEvent
	public static void wrapModels(ModelEvent.ModifyBakingResult event) {
		Map<ResourceLocation, BakedModel> models = event.getModels();
		BlockState state = Amalgam.BLOCK.get().defaultBlockState();
		Models access = new Models() {
			@Override
			public BakedModel get(ResourceLocation model) {
				return models.get(model);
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
		// The pieces defined in data, which know their own models. Models loaded on their own are named by their plain id,
		// a block state's by a ModelResourceLocation.
		Map<ResourceLocation, BakedModel> defined = new HashMap<>();
		models.forEach((location, model) -> {
			if (!(location instanceof ModelResourceLocation) && location.getPath().startsWith(PIECE_FOLDER + "/"))
				defined.put(location, model);
		});
		BakedModel missing = models.get(ModelBakery.MISSING_MODEL_LOCATION);
		kinds.add(new SpotModels<>(DataPiece.class, piece -> defined.getOrDefault(piece.model(), missing), state, null, piece -> piece.definition().value().crackOutsideOnly()));
		// Every state is the same apart from how much light it gives off.
		for (BlockState each : Amalgam.BLOCK.get().getStateDefinition().getPossibleStates())
			models.computeIfPresent(BlockModelShaper.stateToModelLocation(each), (location, model) -> new AmalgamBakedModel(model, kinds));
	}

	// Only the piece of an amalgam the cursor is on is outlined, not every one in the space, since that's the one a click or
	// mining acts on. Drawn the same way and colour as the normal block outline. A turned piece's outline is its unturned
	// hitbox's, with every edge turned: exactly the turned boxes, not the game's nearest hitbox to them (see Turning).
	public static void outlinePart(RenderHighlightEvent.Block event) {
		Level level = Minecraft.getInstance().level;
		BlockHitResult target = event.getTarget();
		BlockPos pos = target.getBlockPos();
		if (level == null || !(level.getBlockState(pos).getBlock() instanceof AmalgamBlock) || !(level.getBlockEntity(pos) instanceof AmalgamBlockEntity space))
			return;
		int index = AmalgamBlock.pieceAt(space, target.getLocation());
		if (index < 0)
			return;
		AmalgamPiece piece = space.piece(index);
		Turning turning = Turning.of(piece);
		Vec3 camera = event.getCamera().getPosition();
		VertexConsumer lines = event.getMultiBufferSource().getBuffer(RenderType.lines());
		PoseStack.Pose pose = event.getPoseStack().last();
		Vec3 corner = Vec3.atLowerCornerOf(pos).subtract(camera);
		piece.shape().forAllEdges((x1, y1, z1, x2, y2, z2) -> {
			Vec3 from = turning.turn(new Vec3(x1, y1, z1)).add(corner), to = turning.turn(new Vec3(x2, y2, z2)).add(corner);
			Vec3 along = to.subtract(from).normalize();
			lines.vertex(pose.pose(), (float) from.x, (float) from.y, (float) from.z).color(0.0F, 0.0F, 0.0F, 0.4F).normal(pose.normal(), (float) along.x, (float) along.y, (float) along.z)
					.endVertex();
			lines.vertex(pose.pose(), (float) to.x, (float) to.y, (float) to.z).color(0.0F, 0.0F, 0.0F, 0.4F).normal(pose.normal(), (float) along.x, (float) along.y, (float) along.z)
					.endVertex();
		});
		event.setCanceled(true);
	}

	// For the cracks on see-through pieces, which have to go on after what they're on.
	public static void afterSeeThrough(RenderLevelStageEvent event) {
		if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS)
			PieceCracks.drawLater(event.getCamera().getPosition());
	}

	/**
	 * Ctrl-picking an amalgam in creative. The game would copy all its data onto the picked item, which here is the plain
	 * item of the piece under the cursor: every piece of the space would go on a label or phial and stop it being put
	 * down. It's picked here instead, the way the game picks in creative, with only that piece's own data (see
	 * {@link AmalgamPiece#addPickedData}).
	 */
	public static void pickWithData(InputEvent.InteractionKeyMappingTriggered event) {
		Minecraft minecraft = Minecraft.getInstance();
		LocalPlayer player = minecraft.player;
		ClientLevel level = minecraft.level;
		if (!event.isPickBlock() || player == null || level == null || minecraft.gameMode == null || !player.getAbilities().instabuild || !Screen.hasControlDown()
				|| !(minecraft.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK
				|| !(level.getBlockEntity(hit.getBlockPos()) instanceof AmalgamBlockEntity space))
			return;
		event.setCanceled(true);
		event.setSwingHand(false);
		BlockPos pos = hit.getBlockPos();
		ItemStack stack = level.getBlockState(pos).getCloneItemStack(hit, level, pos, player);
		int index = AmalgamBlock.pieceAt(space, hit.getLocation());
		if (stack.isEmpty() || index < 0)
			return;
		CompoundTag data = new CompoundTag();
		space.piece(index).addPickedData(data);
		if (!data.isEmpty())
			stack.getOrCreateTag().merge(data);
		Inventory inventory = player.getInventory();
		inventory.setPickedItem(stack);
		minecraft.gameMode.handleCreativeModeItemAdd(player.getItemInHand(InteractionHand.MAIN_HAND), 36 + inventory.selected);
	}

	/** One piece of an amalgam broke off (by its number among the pieces, still there): its bits fly off it. */
	public static void pieceBroken(BlockPos pos, int index) {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.level != null && minecraft.level.getBlockEntity(pos) instanceof AmalgamBlockEntity space && index >= 0 && index < space.size())
			AmalgamParticles.burst(minecraft.level, pos, space.getBlockState(), space.piece(index), minecraft.particleEngine);
	}
}
