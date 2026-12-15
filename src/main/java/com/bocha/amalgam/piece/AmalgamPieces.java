package com.bocha.amalgam.piece;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;

import net.minecraft.resources.ResourceLocation;

/**
 * Every kind of piece an amalgam can hold, by the id each is saved under, with the codec each is saved by. A piece is
 * saved as the fields of its kind's codec, beside a "Kind" field saying which kind it is.
 */
public final class AmalgamPieces {
	private static final Map<ResourceLocation, MapCodec<? extends AmalgamPiece>> CODECS = new ConcurrentHashMap<>();

	/**
	 * Any piece, saved with its kind. Use it with the world's registries ({@code RegistryOps.create(ops, registries)}), as
	 * pieces that hold items or name a definition need them.
	 */
	public static final Codec<AmalgamPiece> CODEC = ResourceLocation.CODEC.partialDispatch("Kind", piece -> DataResult.success(piece.kind()), AmalgamPieces::codec);

	private AmalgamPieces() {
	}

	/**
	 * Adds a kind of piece, during mod setup. {@code kind} is what its {@link AmalgamPiece#kind} says and is saved in
	 * worlds, so it never changes. It takes the namespace of the mod it belongs to ("mymod:lantern"), so two mods' kinds
	 * can share a name. {@code codec} saves and loads it, made with {@code RecordCodecBuilder.mapCodec}; it mustn't have
	 * a field named "Kind", which is the kind's.
	 */
	public static void register(ResourceLocation kind, MapCodec<? extends AmalgamPiece> codec) {
		if (CODECS.putIfAbsent(kind, codec) != null)
			throw new IllegalStateException("An amalgam piece kind is already registered as " + kind);
	}

	// A map codec's fields are saved beside the kind, not inside a field of their own.
	private static DataResult<Codec<? extends AmalgamPiece>> codec(ResourceLocation kind) {
		MapCodec<? extends AmalgamPiece> codec = CODECS.get(kind);
		return codec != null ? DataResult.success(codec.codec()) : DataResult.error(() -> "no kind of amalgam piece is " + kind + " (is its mod gone?)");
	}
}
