---
id: B-269
title: "An attached kachok mcp hangs when its engine goes, and fails the next call"
status: done
priority: P2
size: S/M
stage: phase-3-server
found_by: walk
blocked_by: []
---

# B-269 — An attached `kachok mcp` hangs when its engine goes, and fails the next call

Found on 2026-12-26, updating a Mac from 0.1.350 to 0.1.351. A headless `kachok mcp` held the engine
and eleven more were attached to it. The new window was opened and was given the engine, as
[B-136](B-136-one-engine-that-remembers.md) has it. The holder exited. The eleven did not: they stayed
up, attached to nothing. The next tool call through one of them came back as *Connection closed* and
that process exited; the runtime started a new one and the call after it worked. The other ten were
still running the old version minutes later. Every update that replaces a running engine does this.

- **The cause is in `McpRelay.pump`.** When the far end closes, the thread that carries the answers
  closes the socket, and its comment says that this unblocks the read on the other thread. It does not:
  the other thread is reading the agent's stdin, not the socket. It learns of the loss when the agent's
  next frame cannot be written, and that frame is lost with it.
- **B-136 left this out on an assumption**: that the runtime starts `kachok mcp` again. It cannot know
  that it should, because the process it started is still there.
- **The decision: attach again.** A relay whose engine went looks for the lock's new holder and carries
  on there, with the same pipe to the agent. `McpServer` keeps nothing from `initialize`, so there is
  no handshake to repeat. A call that was in flight is answered with an error that says the engine was
  replaced, and is not sent again: whether an `add_torrent` or a `remove_torrent` was carried out is
  not known. Anything else in flight changes nothing in a client and is asked of the next one: an
  `initialize` answered with an error is an agent with no tools. With nobody to attach to for ten
  seconds, the process exits.
- **A call sent before the loss is noticed counts as one in flight**, though nobody read it: the relay
  cannot tell the two apart. The gap is the time a thread takes to wake. The first version of the tests
  fell into it once on Windows, and in 3 runs of 300 on a Mac.
- **The holder hangs up on its agents when it lets go of the lock**, after the lock's file and its port
  are gone. They used to learn of it from the end of its process.
- **Rejected: only exiting at once.** It is smaller, and no process is left behind. But what a runtime
  does about a server that exits is the runtime's to decide, and one that does not start it again
  leaves the agent without its tools.
- **The old version stays in memory** in a relay that attaches again. It carries lines and reads none
  of them, so that is harmless until the lock's handshake changes; then it is refused, and exits.
- Not this item: a relay becoming the engine itself when the holder went and no window came; and the
  agent whose process *was* the engine, which exits when it yields, as B-136 has it.

- AC: an agent is attached to a headless engine, a window takes the engine, and the agent's next
  `list_torrents` is answered by the window, with no error and no new process.
  **Automated:** `RememberTest.anAttachedAgentFollowsTheEngineToTheWindow`,
  `McpRelayTest.theNextCallIsAnsweredByTheClientThatTookTheLock`,
  `McpRelayTest.whatIsAskedWhileThereIsNoClientWaitsForTheNext`,
  `McpRelayTest.aHandshakeInFlightIsAskedOfTheNextClient`.
- AC: a tool call in flight when the engine goes is answered with a sentence saying so, rather than with
  silence or a closed pipe. **Automated:** `McpRelayTest.aCallInFlightIsAnsweredWithASentenceAndNotAskedAgain`.
- AC: an attached `kachok mcp` whose engine went, with no other to attach to, exits within seconds and
  without waiting for a frame from its agent. **Automated:**
  `McpRelayTest.withNoClientToFollowItExitsByItself`, `McpRelayTest.withNoClientToFollowWhatWasAskedIsRefused`.
- All seven tests fail on the code before this.
- Anchors: `control/src/main/kotlin/io/github/youndie/kachok/control/McpRelay.kt`,
  `control/src/main/kotlin/io/github/youndie/kachok/control/SingleInstance.kt`,
  `control/src/test/kotlin/io/github/youndie/kachok/control/McpRelayTest.kt`,
  `cli/src/main/kotlin/io/github/youndie/kachok/cli/mcp/Mcp.kt`,
  `cli/src/test/kotlin/io/github/youndie/kachok/cli/mcp/RememberTest.kt`,
  `docs/services/cli.md`, `docs/services/control.md`
