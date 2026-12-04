# Changelog

## 0.2.0

- Made mining break entire multi count pieces at once. Crouch right-clicking still takes them off one at a time.
- Multi count pieces drop every item by default, by taking them off one at a time with `withoutTop()`, so each keeps its own data. `drops()` no longer has to be overridden.

## 0.1.0

- First release: the amalgam block, split out of Thaumic Decoration.
