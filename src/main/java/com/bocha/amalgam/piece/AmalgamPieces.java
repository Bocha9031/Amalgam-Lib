package com.bocha.amalgam.piece;

import net.minecraft.resources.ResourceLocation;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.UnaryOperator;

import javax.annotation.Nullable;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;

/** Every kind of piece an amalgam can hold, by the id each is saved under. */
public final class AmalgamPieces {
	private static final String KIND = "Kind";
	/** Reads a piece of each kind back from what it saved: null if that doesn't make a piece. */
	private static final Map<ResourceLocation, BiFunction<CompoundTag, HolderLookup.Provider, AmalgamPiece>> LOADERS = new ConcurrentHashMap<>();
	private static final Map<String, UnaryOperator<CompoundTag>> UPGRADES = new ConcurrentHashMap<>();

	private AmalgamPieces() {
	}

	/**
	 * Adds a kind of piece, during mod setup. {@code kind} is what its {@link AmalgamPiece#kind} says and is saved in
	 * worlds, so it never changes. It takes the namespace of the mod it belongs to ("mymod:lantern"), so two mods' kinds
	 * can share a name.
	 */
	public static void register(ResourceLocation kind, BiFunction<CompoundTag, HolderLookup.Provider, AmalgamPiece> loader) {
		if (LOADERS.putIfAbsent(kind, loader) != null)
			throw new IllegalStateException("An amalgam piece kind is already registered as " + kind);
	}

	/**
	 * Changes what was saved under a name before it's loaded, for worlds from before something about a kind changed.
	 * {@code saved} is the name exactly as it was saved: a kind's id, or whatever it was called before it had one. What
	 * comes back is loaded by whichever kind it then says it is, without being upgraded again.
	 */
	public static void upgrade(String saved, UnaryOperator<CompoundTag> upgrade) {
		UPGRADES.put(saved, upgrade);
	}

	/** Names the kind a tag was saved as, for an upgrade that makes one kind into another. */
	public static void setKind(CompoundTag tag, ResourceLocation kind) {
		tag.putString(KIND, kind.toString());
	}

	public static CompoundTag save(AmalgamPiece piece, HolderLookup.Provider registries) {
		CompoundTag tag = new CompoundTag();
		setKind(tag, piece.kind());
		piece.save(tag, registries);
		return tag;
	}

	/** The piece saved in this tag, or null for an unknown kind or one that doesn't load. */
	@Nullable
	public static AmalgamPiece load(CompoundTag tag, HolderLookup.Provider registries) {
		UnaryOperator<CompoundTag> upgrade = UPGRADES.get(tag.getString(KIND));
		CompoundTag current = upgrade == null ? tag : upgrade.apply(tag.copy());
		ResourceLocation kind = ResourceLocation.tryParse(current.getString(KIND));
		BiFunction<CompoundTag, HolderLookup.Provider, AmalgamPiece> loader = kind == null ? null : LOADERS.get(kind);
		return loader == null ? null : loader.apply(current, registries);
	}
}
