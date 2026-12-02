# Amalgam Lib

A library for small decorative pieces that share one block space. On its own it adds nothing a player can use: mods and
datapacks give it pieces.

- **Minecraft:** 1.21.1
- **Loader:** NeoForge 21.1.x
- **Java:** 21
- **Mod ID:** `amalgam_lib`
- **Mod version:** 0.1.0 (see [CHANGELOG.md](CHANGELOG.md))

## Plain decorations (no code)

Add a definition at `data/<namespace>/amalgam_lib/amalgam_piece/<name>.json` and a model in
`assets/<namespace>/models/amalgam/`. The fields are described in `PieceType.java`. A datapack and resource pack work the
same way as a mod's own files.

```json
{
  "item": "minecraft:flint",
  "model": "mymod:amalgam/flint",
  "grid": "2x2",
  "boxes": [[4, 0, 4, 12, 0.5, 12]]
}
```

## Pieces with behaviour (code)

Implement `AmalgamPiece` (or `SpotPiece` for one drawn by copying a model), then:

| What | How | When |
|---|---|---|
| How it's loaded | `AmalgamPieces.register(ResourceLocation, loader)` | mod constructor |
| Which item places it | `AmalgamPlacing.registerPiece(item, placement)` | common setup |
| How it's drawn | `AmalgamClient.spotModels`, `pieceModel`, `pieceRenderer` | mod constructor, client only |

Kind ids are saved in worlds, so they never change. Depend on the mod in `neoforge.mods.toml`:

```toml
[[dependencies.mymod]]
    modId="amalgam_lib"
    type="required"
    versionRange="[0.1.0,)"
    ordering="AFTER"
    side="BOTH"
```

## Examples

[docs/examples.md](docs/examples.md) has four complete pieces: a decoration with no code, a lamp that switches on and off, a stack of
coins, and a wall shelf that holds books.

## Building

Compiles against Jade in a local `libs/` folder (`Jade-1.21.1-NeoForge-15.9.4.jar`), then:

```
./gradlew build
```

The jar is written to `build/libs/`.

## Known limits

- A piece whose mod is removed, or that fails to load, is dropped from the world at its next save.
- A bad definition stops the world from loading.
- The API may still change.
