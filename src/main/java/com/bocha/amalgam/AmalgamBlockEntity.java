package com.bocha.amalgam;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.function.UnaryOperator;

import javax.annotation.Nullable;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.Decoder;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.Encoder;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.resources.RegistryOps;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.model.data.ModelData;
import net.neoforged.neoforge.model.data.ModelProperty;

import com.bocha.amalgam.piece.AmalgamPiece;
import com.bocha.amalgam.piece.AmalgamPieces;

/**
 * What's in an amalgam's space (see {@link AmalgamBlock}): its pieces, in the order they were put in. Nothing about the
 * block itself says what's there; it's all kept here.
 */
public class AmalgamBlockEntity extends BlockEntity {
	/** The pieces, handed to the block's model so it bakes them all into the chunk. */
	public static final ModelProperty<List<AmalgamPiece>> PIECES = new ModelProperty<>();
	/** The space's position, so its model knows whose pieces it's drawing (for the cracks of mining, and bits). */
	public static final ModelProperty<BlockPos> POS = new ModelProperty<>();

	private final List<AmalgamPiece> pieces = new ArrayList<>();
	/** The player allowed to change a piece, and which one, set when they open its editor. */
	@Nullable
	private UUID editor;
	private int editing;
	/** Every piece's hitbox together, and what of them is solid, each worked out once until the pieces change. */
	@Nullable
	private VoxelShape shape;
	@Nullable
	private VoxelShape collision;
	/** Client: how the pieces looked when the block's model was last asked to draw them. */
	private List<Object> modelLooks = List.of();
	/** Server: the piece last picked, by number (see {@link #picked}), or -1. */
	private int picked = -1;

	public AmalgamBlockEntity(BlockPos pos, BlockState state) {
		super(Amalgam.BLOCK_ENTITY.get(), pos, state);
	}

	public List<AmalgamPiece> pieces() {
		return Collections.unmodifiableList(pieces);
	}

	public int size() {
		return pieces.size();
	}

	public AmalgamPiece piece(int index) {
		return pieces.get(index);
	}

	/** The piece with this number if it's of this kind, or null if it's something else or there's no such piece. */
	@Nullable
	public <P extends AmalgamPiece> P piece(int index, Class<P> kind) {
		return index >= 0 && index < pieces.size() && kind.isInstance(pieces.get(index)) ? kind.cast(pieces.get(index)) : null;
	}

	/** How many items are in the space: both labels of a pile count. */
	public int itemCount() {
		int count = 0;
		for (AmalgamPiece piece : pieces)
			count += piece.count();
		return count;
	}

	/** Whether this hitbox (in the space) would overlap any piece but the one numbered {@code except} (-1 for none). */
	public boolean overlaps(VoxelShape shape, int except) {
		for (int i = 0; i < pieces.size(); i++)
			if (i != except && Shapes.joinIsNotEmpty(shape, pieces.get(i).shape(), BooleanOp.AND))
				return true;
		return false;
	}

	public void add(AmalgamPiece piece) {
		pieces.add(piece);
		piecesChanged();
	}

	public void set(int index, AmalgamPiece piece) {
		pieces.set(index, piece);
		piecesChanged();
	}

	public void remove(int index) {
		pieces.remove(index);
		piecesChanged();
	}

	/** Takes out every piece but the ones marked to keep (by number). */
	public void keep(boolean[] keep) {
		List<AmalgamPiece> kept = new ArrayList<>(pieces.size());
		for (int i = 0; i < pieces.size(); i++)
			if (keep[i])
				kept.add(pieces.get(i));
		pieces.clear();
		pieces.addAll(kept);
		piecesChanged();
	}

	/** Every piece's hitbox together, worked out once until they change. */
	public VoxelShape shape() {
		VoxelShape current = shape;
		if (current == null) {
			current = Shapes.empty();
			for (AmalgamPiece piece : pieces)
				current = Shapes.or(current, piece.shape());
			shape = current;
		}
		return current;
	}

	/** What's solid in the space, worked out once until the pieces change. */
	public VoxelShape collisionShape() {
		VoxelShape current = collision;
		if (current == null) {
			current = Shapes.empty();
			for (AmalgamPiece piece : pieces)
				current = Shapes.or(current, piece.collisionShape());
			collision = current;
		}
		return current;
	}

	// A space with nothing in it mustn't exist: it can't be seen or aimed at, but is still in the way. Whatever left it
	// empty, its block's next tick takes it away (not at once, as it may only just have been placed, or be loading).
	private void removeIfEmpty() {
		if (pieces.isEmpty() && level != null && !level.isClientSide())
			level.scheduleTick(getBlockPos(), getBlockState().getBlock(), 1);
	}

	@Override
	public void onLoad() {
		super.onLoad();
		removeIfEmpty();
	}

	// Pieces can be renumbered, so an open editor may no longer point at the piece it was opened for.
	private void piecesChanged() {
		editor = null;
		shape = null;
		collision = null;
		setChanged();
		if (level == null)
			return;
		if (level.isClientSide()) {
			modelChanged();
			return;
		}
		removeIfEmpty();
		// The block's state says how much light the pieces give off; it's changed to match, which lights the area around.
		BlockState state = getBlockState();
		if (state.getBlock() instanceof AmalgamBlock amalgam) {
			BlockState lit = amalgam.withLight(state, lightEmission());
			if (lit != state)
				level.setBlock(getBlockPos(), lit, Block.UPDATE_CLIENTS);
		}
		level.sendBlockUpdated(getBlockPos(), getBlockState(), getBlockState(), Block.UPDATE_ALL);
	}

	/** How much light the pieces give off together, rounded up to a whole level (see {@link AmalgamPiece#lightEmission()}). */
	public int lightEmission() {
		float light = 0.0F;
		for (AmalgamPiece piece : pieces)
			light += piece.lightEmission();
		return (int) Math.ceil(light);
	}

	// Editing: a piece with something a player types or picks in a screen of its own (writing on a label). Whoever opens
	// the screen is set as the editor; what they send back is applied only if they still are.

	/** Whether someone else still has a piece here open for editing. */
	public boolean isBeingEditedByAnotherPlayer(Player player) {
		return editor != null && !editor.equals(player.getUUID()) && !playerIsTooFarAwayToEdit(editor);
	}

	public void setEditor(UUID editor, int index) {
		this.editor = editor;
		this.editing = index;
	}

	/** Same reach rule as signs: the editor closes, and edits are refused, once the player leaves or walks away. */
	public boolean playerIsTooFarAwayToEdit(UUID player) {
		Player editingPlayer = level == null ? null : level.getPlayerByUUID(player);
		return editingPlayer == null || !editingPlayer.isWithinBlockInteractionRange(getBlockPos(), 4.0);
	}

	/**
	 * Client only: changes a piece here without drawing the chunk again, to show an edit while it's being made. For what a
	 * renderer draws (see PieceRenderer), not the piece's model.
	 */
	public <P extends AmalgamPiece> void preview(int index, Class<P> kind, UnaryOperator<P> change) {
		P piece = piece(index, kind);
		if (piece != null)
			pieces.set(index, change.apply(piece));
	}

	/** Server: applies what the player's editor sent back, if they're the one allowed to edit that piece. */
	public <P extends AmalgamPiece> void finishEditing(Player player, int index, Class<P> kind, UnaryOperator<P> change) {
		P piece = piece(index, kind);
		if (level == null || piece == null || !player.getUUID().equals(editor) || index != editing || playerIsTooFarAwayToEdit(player.getUUID())) {
			Amalgam.LOGGER.warn("Player {} just tried to change a piece they weren't editing", player.getName().getString());
			return;
		}
		pieces.set(index, change.apply(piece));
		editor = null;
		shape = null;
		collision = null;
		setChanged();
		level.sendBlockUpdated(getBlockPos(), getBlockState(), getBlockState(), Block.UPDATE_ALL);
	}

	// Saving and syncing. Saved the same as before: a list of each piece's tag under "Pieces".

	/**
	 * Saves a piece with the registries being saved with, which only a codec is told. The level's own won't do: an amalgam
	 * in a chunk still being generated (in a structure) has no level yet.
	 */
	private static final Codec<AmalgamPiece> SAVED_PIECE = Codec.of(new Encoder<>() {
		@Override
		public <T> DataResult<T> encode(AmalgamPiece piece, DynamicOps<T> ops, T prefix) {
			HolderLookup.Provider registries = ops instanceof RegistryOps<T> known ? CommonHooks.extractLookupProvider(known) : RegistryAccess.EMPTY;
			return CompoundTag.CODEC.encode(AmalgamPieces.save(piece, registries), ops, prefix);
		}
	}, Decoder.error("Pieces are read by loadAdditional"));

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		output.store("Pieces", SAVED_PIECE.listOf(), pieces);
	}

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		pieces.clear();
		for (CompoundTag element : input.read("Pieces", CompoundTag.CODEC.listOf()).orElse(List.of())) {
			AmalgamPiece piece = AmalgamPieces.load(element, input.lookup());
			if (piece != null)
				pieces.add(piece);
			else
				Amalgam.LOGGER.warn("Dropping an unreadable amalgam piece at {}: {}", getBlockPos(), element);
		}
		shape = null;
		collision = null;
		removeIfEmpty();
	}

	// Whatever is still in the space when the block goes, however it goes, lets out what it holds.
	@Override
	public void preRemoveSideEffects(BlockPos pos, BlockState state) {
		super.preRemoveSideEffects(pos, state);
		if (level != null)
			for (AmalgamPiece piece : pieces)
				AmalgamBlock.dropContents(level, pos, AmalgamBlock.contentsOf(piece));
	}

	private List<Object> looks() {
		List<Object> looks = new ArrayList<>(pieces.size());
		for (AmalgamPiece piece : pieces)
			looks.add(piece.look());
		return looks;
	}

	@Override
	public ModelData getModelData() {
		return ModelData.builder().with(PIECES, List.copyOf(pieces)).with(POS, getBlockPos()).build();
	}

	// Client: the chunk is drawn again so the block's model draws the pieces as they are now. Writing is drawn by the
	// renderer, so a change to that alone doesn't need this.
	private void modelChanged() {
		modelLooks = looks();
		requestModelDataUpdate();
		if (level != null)
			level.sendBlockUpdated(getBlockPos(), getBlockState(), getBlockState(), Block.UPDATE_IMMEDIATE);
	}

	private void dataReceived() {
		if (!looks().equals(modelLooks))
			modelChanged();
	}

	@Override
	public void onDataPacket(Connection connection, ValueInput input) {
		super.onDataPacket(connection, input);
		dataReceived();
	}

	@Override
	public void handleUpdateTag(ValueInput input) {
		super.handleUpdateTag(input);
		dataReceived();
	}

	@Override
	public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
		return saveCustomOnly(registries);
	}

	@Override
	public Packet<ClientGamePacketListener> getUpdatePacket() {
		return ClientboundBlockEntityDataPacket.create(this);
	}

	/**
	 * None of the amalgam's data goes on an item. Ctrl-picking a block in creative copies its block entity data onto the
	 * picked item, which here is the plain item of the piece under the cursor, so that would load every piece of the
	 * space onto a label or phial and stop it being put down. Vanilla leaves the data off when this empties the tag.
	 */
	@Override
	public void removeComponentsFromTag(ValueOutput output) {
		output.discard("Pieces");
		output.discard("NeoForgeData");
		output.discard(ATTACHMENTS_NBT_KEY);
	}

	/**
	 * Server: which piece was just picked (see AmalgamBlock#getCloneItemStack). Ctrl-picking in creative then asks this
	 * block entity for components to add to the picked item ({@link #collectImplicitComponents}), and only that piece's
	 * own data goes on it.
	 */
	public void picked(int index) {
		picked = index;
	}

	@Override
	protected void collectImplicitComponents(DataComponentMap.Builder components) {
		super.collectImplicitComponents(components);
		if (picked >= 0 && picked < pieces.size())
			pieces.get(picked).addPickedData(components);
		picked = -1;
	}
}
