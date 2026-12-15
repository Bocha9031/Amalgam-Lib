# Amalgam Lib

A library for small decorative pieces that share one block space. On its own it adds nothing a player can use: mods and
datapacks give it pieces.

- **Minecraft:** 1.20.1
- **Loader:** Forge 47.4.x (47.4.0 or later)
- **Java:** 17
- **Mod ID:** `amalgam_lib`
- **Mod version:** 0.3.0 (see [CHANGELOG.md](CHANGELOG.md))

A piece can be made three ways, each more hands on than the last:

1. **A data piece:** two JSON files, no code. For decorations that just sit there.
2. **A `ModelPiece`:** a record drawn by copying one of your models onto its spot. For pieces with state or behaviour.
3. **An `AmalgamPiece`:** a record drawn however you like. For anything else.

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
| `boxes` | yes | | Its hitbox: a list of `[x1, y1, z1, x2, y2, z2]`, each from lower to higher. It stands on its lowest boxes: every box whose `y1` is the lowest. |
| `directions` | no | `4` | How many ways it can turn to face whoever places it: `1` (always north), `4`, `8` or `16`, a quarter, an eighth or a sixteenth of a turn apart. Its boxes turn with its model. |
| `needs_support` | no | `true` | Whether it needs the top of the block below under any of its lowest boxes, and falls off without it. If `false`, it stays up whatever is under it. |
| `directional_grid` | no | `true` | `side` and `depth` follow the placer's view. If `false`, `side` always runs west to east and `depth` north to south. |
| `sound` | no | `minecraft:stone` | A block whose sounds the piece makes. |
| `hardness` | no | `0.3` | How long it takes to mine, like a block's hardness (0 to 100). |
| `light` | no | `0` | The light level it gives off (0 to 15). A block space gives off its brightest piece's. |
| `also_taken_off_by` | no | `[]` | Other items that take it off when used while crouching. |
| `crack_outside_only` | no | `false` | Mining cracks skip what's inside the model. |
| `crouch_only` | no | `false` | Only placed while crouching. For items that already do something when used on a block, which they keep otherwise. |
| `keeps_data` | no | `false` | Keeps the very item put down, with any data of its own (a name, damage, a binding), and gives that back. If `false`, only plain items place it, and it gives back a fresh one. |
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

A piece written in code is an immutable record. Pick what it implements by how it's drawn:

- **`ModelPiece`:** drawn by copying one of your block models onto its spot. Give `model()` (the model's id),
  `middleX()` and `middleZ()` (where its spot is, in pixels), and list its models with `AmalgamClient.spotModels`.
  Most pieces are this.
- **`AmalgamPiece`:** drawn however you like, with your own `PieceModel` (`AmalgamClient.pieceModel`).

Either kind can also have a `PieceRenderer` (`AmalgamClient.pieceRenderer`), drawing every frame what changes too often
to bake into the chunk, like writing or held items. Then register it:

| What | How | When |
|---|---|---|
| How it's saved | `AmalgamPieces.register(ResourceLocation, MapCodec)` | mod constructor |
| Which item places it | `AmalgamPlacing.registerPiece(item, placement)` | common setup |
| How it's drawn | `AmalgamClient.spotModels`, `pieceModel`, `pieceRenderer` | mod constructor, client only |

A piece is saved by a codec: a `RecordCodecBuilder.mapCodec` with a field for each of the record's components. It
saves and loads in one declaration, and the same code works on every version of Minecraft. The piece's kind is saved
beside its fields as `Kind`, so don't use that name for a field. If a piece's data doesn't fit its codec, such as a
number out of range, the piece is deleted (no item drops) and the log says why, with the data.

Kind ids are saved in worlds, so they never change. Depend on the mod in `mods.toml`:

```toml
[[dependencies.mymod]]
    modId="amalgam_lib"
    mandatory=true
    versionRange="[0.3.0,)"
    ordering="AFTER"
    side="BOTH"
```

### Turning

Make everything about a piece facing north: its hitbox, its model, and whatever its renderer draws. A piece that turns
returns how far from `turn()`, in degrees clockwise (90 faces east), and the library turns its hitbox, model, renderer,
mining cracks and break bits to match. It turns about `pivotX()` and `pivotZ()`: its spot for a `ModelPiece`, otherwise
the middle of its hitbox. A piece that doesn't say stays facing north.

- **Facing whoever places it:** store the turn (a record component named `turn` already is `turn()`), set it with
  `Turning.towardPlacer(context, directions)` for 1, 4, 8 or 16 directions, and save it.
- **Facing a side of its own,** like the wall it hangs on: return `Turning.degrees(side)`.

The library turns everything it does with a piece. Your own code that meets the world has to allow for the turn too:

- **Support:** a piece standing on the floor can just return `standsOnBlockBelow(level, pos, base)` from
  `isSupported`. Otherwise, `Turning.of(this).bounds(shape())` is where its hitbox is in the world.
- **Clicks:** `useItemOn` and `useWithoutItem` are told where the piece was hit already turned back, on its boxes as
  `shape()` gives them. A hit from anywhere else, like a Jade plugin, turns back with
  `Turning.of(piece).turnBack(hit, piece.shape())`.
- **Looks:** a custom `look()` has to include whatever decides the turn, so a piece is drawn again when it turns.

Turned a quarter at a time, a hitbox is exact. Between those, players and mobs bump into it as quarter-pixel strips, at
most 0.35 pixels past the real boxes, while aiming at it, its outline, arrows and whether pieces overlap all go by its
exact turned boxes.

## Examples

[docs/examples.md](docs/examples.md) has four complete pieces: a decoration with no code, a lantern that turns to face
whoever places it and switches on and off, a stack of coins, and a wall shelf that holds books.

## Known limits

- A piece whose mod is removed, or that fails to load, is deleted without dropping an item: it's left out when its
  space loads, and gone from the world once its chunk is next saved.
- A bad definition stops the world from loading.
- The API may still change.
