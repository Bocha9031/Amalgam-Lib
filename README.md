# Amalgam Lib

A library for small decorative pieces that share one block space. On its own it adds nothing a player can use: mods and
datapacks give it pieces.

- **Minecraft:** 1.21.1
- **Loader:** NeoForge 21.1.x
- **Java:** 21
- **Mod ID:** `amalgam_lib`
- **Mod version:** 0.1.0 (see [CHANGELOG.md](CHANGELOG.md))

## Plain decorations (no code)

A piece is always placed by an **item**. That item has to exist in the game: a vanilla item, or one your mod adds
(register it as you would any item). Using the item on a block puts the piece in the block space instead of placing the
item's own block, and the piece is drawn with a **model** you supply. Taking it off gives the item back.

Two files make a piece, in a mod or in a datapack plus a resource pack:

- the definition, at `data/<namespace>/amalgam_lib/amalgam_piece/<name>.json`
- the model, in `assets/<namespace>/models/amalgam/` (everything in that folder is loaded)

```json
{
  "item": "minecraft:flint",
  "model": "mymod:amalgam/flint",
  "grid": "2x2",
  "boxes": [[4, 0, 4, 12, 0.5, 12]]
}
```

Definitions are read when a world loads, not by `/reload`. If several definitions name the same item, the first is used.

### Fields

| Field | Required | Default | What it does |
|---|---|---|---|
| `item` | yes | | The item that places the piece, and what it's given back as. |
| `model` | yes | | The model it's drawn with, e.g. `mymod:amalgam/flint`. |
| `grid` | yes | | Where in the block it can stand (see below). |
| `boxes` | yes | | Its hitbox: a list of `[x1, y1, z1, x2, y2, z2]`, each from lower to higher. The first box is what it stands on. |
| `faces_player` | no | `true` | The model's front faces whoever places it. If `false`, it always faces north. |
| `directional_grid` | no | `true` | `side` and `depth` follow the placer's view. If `false`, `side` always runs west to east and `depth` north to south. |
| `sound` | no | `minecraft:stone` | A block whose sounds the piece makes. |
| `hardness` | no | `0.3` | How long it takes to mine, like a block's hardness (0 to 100). |
| `light` | no | `0` | Light levels it adds to the block space (0 to 15). |
| `also_taken_off_by` | no | `[]` | Other items that take it off when used while crouching. |
| `crack_outside_only` | no | `false` | Mining cracks skip what's inside the model. |
| `crouch_only` | no | `false` | Only placed while crouching. For items that already do something when used on a block, which they keep otherwise. |
| `crack_size` | no | `1` | How big mining cracks are on it: 1 is the game's own size, 0.5 is half (0.0625 to 4). |

Boxes and models are in pixels (16 to a block), made as the piece stands in the middle of the block, facing north.

### Grids

A grid is the set of spots in a block where the middle of a piece can stand. Pieces snap to the spot nearest where the
player points, and a piece only goes in if its boxes don't overlap anything already in the block. Spots are in pixels,
from 0 to 16 across the block.

| Grid | Spots, across and away from the placer |
|---|---|
| `"2x2"` | 4 and 12 |
| `"3x3"` | 4, 8 and 12 |
| `"4x4"` | 2, 6, 10 and 14 |
| `{"side": [..], "depth": [..]}` | Your own lists. `side` is across the placer's view, `depth` goes away from them. |

For example, `{"side": [4, 8, 12], "depth": [3, 8, 13]}` has three spots across and three away, with the outer rows
nearer the edges. A smaller grid means fewer, bigger pieces per block; a bigger one fits more, smaller pieces.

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

## Known limits

- A piece whose mod is removed, or that fails to load, is dropped from the world at its next save.
- A bad definition stops the world from loading.
- The API may still change.
