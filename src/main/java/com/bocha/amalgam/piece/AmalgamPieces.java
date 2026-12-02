package com.bocha.amalgam.piece;

import net.minecraft.resources.ResourceLocation;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;

import javax.annotation.Nullable;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;

/** Every kind of piece an amalgam can hold, by the id each is saved under. */
public final class AmalgamPieces {
	private static final String KIND = "Kind";
	/** Reads a piece of each kind back from what it saved: null if that doesn't make a piece. */
	private static final Map<ResourceLocation, BiFunction<CompoundTag, HolderLookup.Provider, AmalgamPiece>> LOADERS = new ConcurrentHashMap<>();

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

	public static CompoundTag save(AmalgamPiece piece, HolderLookup.Provider registries) {
		CompoundTag tag = new CompoundTag();
		tag.putString(KIND, piece.kind().toString());
		piece.save(tag, registries);
		return tag;
	}

	/** The piece saved in this tag, or null for an unknown kind or one that doesn't load. */
	@Nullable
	public static AmalgamPiece load(CompoundTag tag, HolderLookup.Provider registries) {
		ResourceLocation kind = ResourceLocation.tryParse(tag.getString(KIND));
		BiFunction<CompoundTag, HolderLookup.Provider, AmalgamPiece> loader = kind == null ? null : LOADERS.get(kind);
		return loader == null ? null : loader.apply(tag, registries);
	}
}
