package com.bocha.amalgam;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.DataPackRegistryEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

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

	private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(NAMESPACE);
	private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, NAMESPACE);

	public static final DeferredBlock<AmalgamBlock> BLOCK = BLOCKS.registerBlock("amalgam", AmalgamBlock::new);
	// Only ops can set its data (was AmalgamBlockEntity#onlyOpCanSetNbt, now said by the type).
	public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<AmalgamBlockEntity>> BLOCK_ENTITY = BLOCK_ENTITIES.register("amalgam",
			() -> new BlockEntityType<>(AmalgamBlockEntity::new, true, BLOCK.get()));

	private Amalgam() {
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(NAMESPACE, path);
	}

	// From the mod's constructor.
	static void register(IEventBus modEventBus) {
		BLOCKS.register(modEventBus);
		BLOCK_ENTITIES.register(modEventBus);
		// The plain decorations are defined in data (see PieceDefinition).
		modEventBus.addListener((DataPackRegistryEvent.NewRegistry event) -> event.dataPackRegistry(PieceDefinition.REGISTRY, PieceDefinition.CODEC, PieceDefinition.CODEC));
		// Only ever runs on the client, so the client class it calls is never loaded on a dedicated server.
		modEventBus.addListener((RegisterPayloadHandlersEvent event) -> event.registrar("1").playToClient(PieceBrokenPayload.TYPE, PieceBrokenPayload.STREAM_CODEC,
				(payload, context) -> AmalgamClient.pieceBroken(payload.pos(), payload.index())));
		NeoForge.EVENT_BUS.addListener(AmalgamBlock::onUseItemOnBlock);
		NeoForge.EVENT_BUS.addListener(AmalgamPlacing::onUseItemOnBlock);
		AmalgamPieces.register(DataPiece.KIND, DataPiece.CODEC);
		AmalgamPieces.register(id("grid"), DataPiece.GRID_CODEC);
	}

	/** Server: the sound of a player taking something back by hand, the same as picking an item up off the ground. */
	public static void playPickUpSound(Level level, Player player) {
		level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.2F, (level.getRandom().nextFloat() - level.getRandom().nextFloat()) * 1.4F + 2.0F);
	}
}
