# Changelog

## 0.3.0

- Any piece can turn, by `AmalgamPiece.turn()`: degrees clockwise from north, about `pivotX()` and `pivotZ()` (by default the middle of its hitbox, or its spot for a `ModelPiece`). A piece's hitboxes, model and renderer are all made facing north; the library turns its hitboxes, model, renderer, mining cracks and break particles. `Turning.towardPlacer(context, directions)` works out a placed piece's turn the way a skull or banner does, in 1, 4, 8 or 16 steps.
- Turned hitboxes: a quarter turn is exact. Between those, a piece collides as quarter pixel strips, at most 0.35 px past its boxes, while aiming, arrows, line of sight, the outline, which piece is picked and whether pieces overlap all go by its exact turned boxes.
- For a turned piece's own code: `useItemOn` and `useWithoutItem` are told where it was hit turned back, as though it weren't turned, and `Turning.turnBack(hit, shape)` does the same for a hit from anywhere else. `AmalgamPiece.standsOnBlockBelow` is a ready-made `isSupported` for a piece standing on the floor, however it's turned. `Turning.degrees(side)` is the turn of a piece facing a side, such as the wall it's on.
- Piece definitions: `directions` is `1`, `4` (the default), `8` or `16`. `faces_player` is gone: use `"directions": 1`. `needs_support` (default `true`) set to `false` keeps a piece up whatever is under it. A piece stands on its lowest boxes, every box whose `y1` is the lowest, instead of its first box: any one of them over the top of the block below holds it up, so a table stays up on any of its legs.
- Piece definitions: `keeps_data` (default `false`) set to `true` keeps the very item a piece is put down as, with any data of its own (a name, damage, a binding), and gives that back however it comes off. Without it, only plain items place a data piece, as before. `DataPiece` has a `kept` component for that item, saved as `Item`, and empty for a piece that keeps nothing.
- A breaking piece throws as many bits as the game gives a block its size: one for every 4 pixels cubed of its boxes, and at least 8, like a flower pot. Before, every box threw at least 8, so pieces made of several small boxes threw far more than their size.
- A space gives off the light of its brightest piece, not all its pieces' added up, and spaces saved before put their light right when they load. `lightEmission()` and a definition's `light` are whole light levels.
- Pieces are saved by codecs: `AmalgamPieces.register(kind, MapCodec)` replaces the loader and `AmalgamPiece.save`, so a piece's saving code is the same on every version of Minecraft. `AmalgamPieces.CODEC` saves any piece, with its kind. A piece whose data doesn't fit its codec is deleted (no item drops), and the log says why.
- Renamed: `GridPiece` to `DataPiece`, whose `definition` is now a `Holder<PieceDefinition>` (replacing its `id` and `type`), `PieceType` to `PieceDefinition`. `SpotPiece` and `SpotPlaced` are merged into `ModelPiece`, whose `model()` is now its model's id; `facing()` is gone, replaced by `turn()`.
- Data pieces are saved as `amalgam_lib:data_piece`. Ones saved by 0.2.0 and before load as the same pieces, turned the way they faced.
- `AmalgamBlockEntity.overlaps(AmalgamPiece, int)` replaces `overlaps(VoxelShape, int)`, and `AmalgamBlock.partShapeAt` is gone.

## 0.2.0

- Made mining break entire multi count pieces at once. Crouch right-clicking still takes them off one at a time.
- Multi count pieces drop every item by default, by taking them off one at a time with `withoutTop()`, so each keeps its own data. `drops()` no longer has to be overridden.

## 0.1.0

- First release: the amalgam block, split out of Thaumic Decoration.
