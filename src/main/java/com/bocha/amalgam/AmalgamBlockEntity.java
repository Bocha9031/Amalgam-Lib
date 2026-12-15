package com.bocha.amalgam;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.UnaryOperator;

import javax.annotation.Nullable;

import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.client.model.data.ModelProperty;
import net.minecraftforge.server.ServerLifecycleHooks;

import com.bocha.amalgam.piece.AmalgamPiece;
import com.bocha.amalgam.piece.AmalgamPieces;
import com.bocha.amalgam.piece.Turning;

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
	/**
	 * The pieces as saved, while they can't be read yet: a space loaded with its chunk is read before it's in its world,
	 * whose registries pieces need (see {@link #setLevel}).
	 */
	@Nullable
	private ListTag unread;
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

	/**
	 * Whether this piece would overlap any piece here but the one numbered {@code except} (-1 for none), exactly, however
	 * each is turned (see {@link Turning#overlap}).
	 */
	public boolean overlaps(AmalgamPiece piece, int except) {
		VoxelShape shape = piece.shape();
		Turning turning = Turning.of(piece);
		for (int i = 0; i < pieces.size(); i++) {
			AmalgamPiece other = pieces.get(i);
			if (i != except && Turning.overlap(shape, turning, other.shape(), Turning.of(other)))
				return true;
		}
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

	/**
	 * Every piece's hitbox together, each turned (see {@link Turning#together}: what's aimed at is hit exactly), worked
	 * out once until they change.
	 */
	public VoxelShape shape() {
		VoxelShape current = shape;
		if (current == null) {
			current = turnedTogether(AmalgamPiece::shape);
			shape = current;
		}
		return current;
	}

	/** What's solid in the space, each piece turned, worked out once until the pieces change. */
	public VoxelShape collisionShape() {
		VoxelShape current = collision;
		if (current == null) {
			current = turnedTogether(AmalgamPiece::collisionShape);
			collision = current;
		}
		return current;
	}

	private VoxelShape turnedTogether(Function<AmalgamPiece, VoxelShape> shapeOf) {
		List<VoxelShape> shapes = new ArrayList<>(pieces.size());
		List<Turning> turnings = new ArrayList<>(pieces.size());
		for (AmalgamPiece piece : pieces) {
			shapes.add(shapeOf.apply(piece));
			turnings.add(Turning.of(piece));
		}
		return Turning.together(shapes, turnings);
	}

	// A space with nothing in it mustn't exist: it can't be seen or aimed at, but is still in the way. Whatever left it
	// empty, its block's next tick takes it away (not at once, as it may only just have been placed, or be loading).
	private void removeIfEmpty() {
		if (pieces.isEmpty() && level != null && !level.isClientSide)
			level.scheduleTick(getBlockPos(), getBlockState().getBlock(), 1);
	}

	@Override
	public void onLoad() {
		super.onLoad();
		removeIfEmpty();
		// Its light may have been worked out differently when it was saved (added up, before 0.3.0). Like taking away an
		// empty space, putting it right waits for its block's next tick, not happening while it loads.
		BlockState state = getBlockState();
		if (level != null && !level.isClientSide && state.hasProperty(AmalgamBlock.LIGHT) && state.getValue(AmalgamBlock.LIGHT) != lightEmission())
			level.scheduleTick(getBlockPos(), state.getBlock(), 1);
	}

	// The block's state says how much light the space gives off; it's changed to match, which lights the area around.
	void updateLight() {
		BlockState state = getBlockState();
		if (level != null && !level.isClientSide && state.getBlock() instanceof AmalgamBlock amalgam) {
			BlockState lit = amalgam.withLight(state, lightEmission());
			if (lit != state)
				level.setBlock(getBlockPos(), lit, Block.UPDATE_CLIENTS);
		}
	}

	// Pieces can be renumbered, so an open editor may no longer point at the piece it was opened for.
	private void piecesChanged() {
		editor = null;
		shape = null;
		collision = null;
		setChanged();
		if (level == null)
			return;
		if (level.isClientSide) {
			modelChanged();
			return;
		}
		removeIfEmpty();
		updateLight();
		level.sendBlockUpdated(getBlockPos(), getBlockState(), getBlockState(), Block.UPDATE_ALL);
	}

	/** The light the space gives off: its brightest piece's (see {@link AmalgamPiece#lightEmission()}). */
	public int lightEmission() {
		int light = 0;
		for (AmalgamPiece piece : pieces)
			light = Math.max(light, piece.lightEmission());
		return light;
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
		return editingPlayer == null || editingPlayer.distanceToSqr(getBlockPos().getX(), getBlockPos().getY(), getBlockPos().getZ()) > 64.0;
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

	// Saving and syncing

	@Override
	protected void saveAdditional(CompoundTag tag) {
		super.saveAdditional(tag);
		// Never read, so saved just as it was loaded.
		if (unread != null) {
			tag.put("Pieces", unread.copy());
			return;
		}
		DynamicOps<Tag> ops = ops();
		ListTag list = new ListTag();
		for (AmalgamPiece piece : pieces) {
			DataResult<Tag> saved = AmalgamPieces.CODEC.encodeStart(ops, piece);
			saved.result().ifPresent(list::add);
			saved.error().ifPresent(error -> Amalgam.LOGGER.error("Couldn't save an amalgam piece at {}, {}: {}", getBlockPos(), piece, error.message()));
		}
		tag.put("Pieces", list);
	}

	@Override
	public void load(CompoundTag tag) {
		super.load(tag);
		ListTag list = tag.getList("Pieces", Tag.TAG_COMPOUND);
		if (level == null) {
			unread = list;
			pieces.clear();
			shape = null;
			collision = null;
			return;
		}
		read(list);
	}

	// A space loaded with its chunk is only now in its world.
	@Override
	public void setLevel(Level level) {
		super.setLevel(level);
		if (unread != null) {
			ListTag list = unread;
			unread = null;
			read(list);
		}
	}

	private void read(ListTag list) {
		DynamicOps<Tag> ops = ops();
		pieces.clear();
		for (Tag element : list) {
			DataResult<AmalgamPiece> read = AmalgamPieces.CODEC.parse(ops, element);
			read.result().ifPresent(pieces::add);
			read.error().ifPresent(error -> Amalgam.LOGGER.warn("Deleting an unreadable amalgam piece at {}, {}: {}", getBlockPos(), element, error.message()));
		}
		shape = null;
		collision = null;
		removeIfEmpty();
	}

	// With the world's registries, which pieces that name a definition need to be saved and read. A space only has no
	// world before it's read (see setLevel), but if it's saved then, the server's are the same.
	private DynamicOps<Tag> ops() {
		MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
		HolderLookup.Provider registries = level != null ? level.registryAccess() : server != null ? server.registryAccess() : null;
		return registries != null ? RegistryOps.create(NbtOps.INSTANCE, registries) : NbtOps.INSTANCE;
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
	public void onDataPacket(Connection connection, ClientboundBlockEntityDataPacket packet) {
		super.onDataPacket(connection, packet);
		dataReceived();
	}

	@Override
	public void handleUpdateTag(CompoundTag tag) {
		super.handleUpdateTag(tag);
		dataReceived();
	}

	@Override
	public CompoundTag getUpdateTag() {
		return saveWithoutMetadata();
	}

	@Override
	public Packet<ClientGamePacketListener> getUpdatePacket() {
		return ClientboundBlockEntityDataPacket.create(this);
	}

	@Override
	public boolean onlyOpCanSetNbt() {
		return true;
	}

	// None of the amalgam's data goes on an item: Ctrl-picking one in creative is done by AmalgamClient, with only the
	// picked piece's own data (see AmalgamPiece#addPickedData).
}
