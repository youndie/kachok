---
id: B-248
title: "A short key of the encrypted handshake is padded, and no test sees it"
status: done
priority: P3
size: S
stage: m9-swarm
epic: feature-remote-control
found_by: development
---

# B-248 — A short key of the encrypted handshake is padded, and no test sees it

Found on 2026-12-24 by a mutant, while testing [B-241](B-241-an-add-that-the-disk-refuses-is-not-answered.md). A public key of the encrypted handshake is 96 bytes on the wire, and
one of 256 is a smaller number that has to be padded on the left. In `toFixedWidth` the line that does it can be broken, `KEY_SIZE + raw.size` for
`KEY_SIZE - raw.size`, and every test passes: the keys of the tests are random, and that one does not come up.

- AC: a test with a key pair whose public key is short, chosen and not random. It fails with the line broken.
- Anchors: `engine/src/jvmMain/kotlin/io/github/youndie/kachok/engine/mse/Crypto.jvm.kt`

## What was done

`ShortKeyTest` takes secrets of its own choice. The generator is 2, so the public key of a small secret is a power of two that can be read off: 2 for the
secret 1, 256 for 8. The shared secret is one too. The two widths next to the full one are there as well, 95 bytes and 96 with the top bit set.

`JvmDhKeyPair` is internal for it and not private. Broken by hand: the line of this item, and the same line without its padding, both caught.
`>` for `>=` in the condition above it changes nothing: at the full width both branches copy the same bytes to the same place.
