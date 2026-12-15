package com.bocha.amalgam.piece;

import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.MapLike;
import com.mojang.serialization.RecordBuilder;

/**
 * Optional fields that are an error when they're there but wrong, as the game's own are from 1.20.5 on. Before that,
 * {@code optionalFieldOf} passes a wrong value over as though it weren't there, so a definition with a typo would load as
 * one without it, rather than stopping the world loading, and a piece whose data is wrong would load as some other piece.
 */
final class OptionalFields {
	private OptionalFields() {
	}

	/** A field that may be left out, giving {@code otherwise}, which is also left out when saving. */
	static <A> MapCodec<A> of(Codec<A> codec, String name, A otherwise) {
		return new MapCodec<>() {
			@Override
			public <T> Stream<T> keys(DynamicOps<T> ops) {
				return Stream.of(ops.createString(name));
			}

			@Override
			public <T> DataResult<A> decode(DynamicOps<T> ops, MapLike<T> input) {
				T value = input.get(name);
				return value == null ? DataResult.success(otherwise) : codec.parse(ops, value);
			}

			@Override
			public <T> RecordBuilder<T> encode(A input, DynamicOps<T> ops, RecordBuilder<T> prefix) {
				return Objects.equals(input, otherwise) ? prefix : prefix.add(name, codec.encodeStart(ops, input));
			}

			@Override
			public String toString() {
				return "OptionalField[" + name + ": " + codec + "]";
			}
		};
	}

	/** A field that may be left out, giving nothing. */
	static <A> MapCodec<Optional<A>> of(Codec<A> codec, String name) {
		return new MapCodec<>() {
			@Override
			public <T> Stream<T> keys(DynamicOps<T> ops) {
				return Stream.of(ops.createString(name));
			}

			@Override
			public <T> DataResult<Optional<A>> decode(DynamicOps<T> ops, MapLike<T> input) {
				T value = input.get(name);
				return value == null ? DataResult.success(Optional.empty()) : codec.parse(ops, value).map(Optional::of);
			}

			@Override
			public <T> RecordBuilder<T> encode(Optional<A> input, DynamicOps<T> ops, RecordBuilder<T> prefix) {
				return input.isPresent() ? prefix.add(name, codec.encodeStart(ops, input.get())) : prefix;
			}

			@Override
			public String toString() {
				return "OptionalField[" + name + ": " + codec + "]";
			}
		};
	}
}
