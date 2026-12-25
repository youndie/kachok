---
id: B-255
title: "The walk through the remote in a browser"
status: done
priority: P1
size: S
stage: remote-4-web
blocked_by: [B-254]
---

# B-255 — The walk through the remote in a browser

Each half is tested by itself. Nobody has gone from the switch to a torrent that was added from a browser.

- AC: every scenario of the feature is walked with the packaged application and a real browser at the computer's address on the
  network, at a phone's size and at a desk's; what cannot be walked is named.
- AC: how large the page is, and how long it takes from the link to the list, cold and with the files kept, are written down with what
  they were measured on.
- AC: each defect that was found is an item.
- Anchors: `docs/research/research-architecture.md`

## What was done

Walked on 2026-12-25 with the packaged application on macOS, always at the computer's address on the network and with every device let in by a code.

| Browser | Size | Where |
|---|---|---|
| Chrome 149, without a window | 1440 × 900 | a Linux computer on the same network |
| Safari of iOS 27 | an iPhone's | the simulator on the computer that runs kachok |

| Scenario of [the feature](../features/feature-remote-web.md) | Chrome | Safari |
|---|---|---|
| the link is opened | the list; no code in the address | the same, once [what its first start did](B-253-the-remote-is-built-for-a-browser.md) was mended |
| the address without the link | asks for the code | the same |
| opened again | the list | the list, with a new link as well |
| the switch turned off and on | [B-254](B-254-the-switch-for-the-remote-in-a-browser.md) | not tried |
| revoked | "this device is no longer paired" | the same |
| another site | the socket refused with 403, the frame blocked | not tried |
| kachok quit and started again | the page is there | the page that was open is back in the list by itself |
| a torrent added by a link | typed | pasted from the keyboard's own suggestion |
| a torrent's actions, and *back* | a click on the row | a long press, and Safari's *back* closed them |

**How large and how long.** 9 files, 5.3 MB as they go over the network. From the link to the list, three new profiles of that Chrome, each opened once and
then twice more; the times include the look every 100 ms:

| | Time | Over the network |
|---|---|---|
| nothing kept | 1.3 s, 1.5 s, 1.5 s | 5293 KiB |
| the files kept | 0.86–0.94 s, six times | 6 KiB |

**Found:**

- a mouse's right button and *Escape* do nothing: [B-257](B-257-the-page-knows-a-finger-and-not-a-mouse.md);
- in the Classic skin *Open it here* had no room in the settings, and the link's code was lost behind Safari's first question. Both were mended in the items they
  belong to.

**Not walked:** a real phone's browser, whose speed the simulator says nothing about; Firefox, which neither computer has; Safari on macOS; and the packages
for Windows and Linux.
