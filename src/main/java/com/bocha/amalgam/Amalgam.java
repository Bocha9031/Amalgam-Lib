package com.bocha.amalgam;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;
import net.minecraftforge.registries.DataPackRegistryEvent;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

import net.minecraft.core.registries.Registries;

import com.bocha.amalgam.client.AmalgamClient;
import com.bocha.amalgam.net.PieceBrokenPayload;
import com.bocha.amalgam.piece.AmalgamPieces;
import com.bocha.amalgam.piece.DataPiece;
import com.bocha.amalgam.piece.PieceDefinition;
import com.bocha.amalgam.placing.AmalgamPlacing;

/**
 * The amalgam: one block space shared by small pieces, whoever's they are.
 * <p>
 * What a mod using it does:
 * <ul>
 * <li>plain decorations: only data, a definition and a model (see {@link PieceDefinition});
 * <li>pieces of its own: write a {@link com.bocha.amalgam.piece.ModelPiece}, drawn by one of its models, or an
 * {@link com.bocha.amalgam.piece.AmalgamPiece} drawn its own way; register the codec it's saved by
 * ({@link AmalgamPieces#register}) and which item puts it down ({@link AmalgamPlacing}), and on the client how it's drawn
 * ({@link AmalgamClient}).
 * </ul>
 */
public final class Amalgam {
	/** The mod's id: what its block, data and packets are registered under. */
	public static final String NAMESPACE = "amalgam_lib";
	public static final Logger LOGGER = LogManager.getLogger("amalgam");

	private static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(Registries.BLOCK, NAMESPACE);
	private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, NAMESPACE);

	public static final RegistryObject<AmalgamBlock> BLOCK = BLOCKS.register("amalgam", AmalgamBlock::new);
	public static final RegistryObject<BlockEntityType<AmalgamBlockEntity>> BLOCK_ENTITY = BLOCK_ENTITIES.register("amalgam",
			() -> BlockEntityType.Builder.of(AmalgamBlockEntity::new, BLOCK.get()).build(null));

	/** The mod's packets (see PieceBrokenPayload), which both sides need the same version of. */
	private static final String PROTOCOL = "1";
	static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(id("main"), () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

	private Amalgam() {
	}

	public static ResourceLocation id(String path) {
		return ResourceLocation.fromNamespaceAndPath(NAMESPACE, path);
	}

	// From the mod's constructor.
	static void register(IEventBus modEventBus) {
		BLOCKS.register(modEventBus);
		BLOCK_ENTITIES.register(modEventBus);
		// The plain decorations are defined in data (see PieceDefinition).
		modEventBus.addListener((DataPackRegistryEvent.NewRegistry event) -> event.dataPackRegistry(PieceDefinition.REGISTRY, PieceDefinition.CODEC, PieceDefinition.CODEC));
		// Only ever handled on the client, so the client class it calls is never loaded on a dedicated server.
		CHANNEL.messageBuilder(PieceBrokenPayload.class, 0, NetworkDirection.PLAY_TO_CLIENT).encoder(PieceBrokenPayload::encode).decoder(PieceBrokenPayload::decode)
				.consumerMainThread((payload, context) -> AmalgamClient.pieceBroken(payload.pos(), payload.index())).add();
		MinecraftForge.EVENT_BUS.addListener(AmalgamBlock::onUseItemOnBlock);
		// AmalgamPlacing is called where an item is used on a block (see ItemStackMixin).
		AmalgamPieces.register(DataPiece.KIND, DataPiece.CODEC);
		AmalgamPieces.register(id("grid"), DataPiece.GRID_CODEC);
	}

	/** Server: the sound of a player taking something back by hand, the same as picking an item up off the ground. */
	public static void playPickUpSound(Level level, Player player) {
		level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.2F, (level.random.nextFloat() - level.random.nextFloat()) * 1.4F + 2.0F);
	}
}
