---
id: B-221
title: "`serve` on a taken `--ws-port` prints a stack trace"
status: done
priority: P3
size: S
stage: remote-1-door
found_by: implementation
---

# B-221 — `serve` on a taken `--ws-port` prints a stack trace

`kachok serve --ws-port <n>`, with the port held by another program, ends with exit code 1 and
`Exception in thread "main" java.net.BindException: Address already in use` and its stack. `Serve.run` has a
`catch (IOException)` that says `kachok: cannot serve: …`, and the socket is bound one statement above the
`try` it belongs to. The engine that was built before it is not closed either; the process ends, so nobody notices.

Found while the socket moved to `:control` ([B-196](B-196-the-socket-and-its-backend-move-to-control.md)), with
the same client run against `serve` before and after: both do it. That item moved the code and changed no
behaviour, so it is here.

- Not this item: the network listener's own port, which is [B-200](B-200-serve-remote-prints-how-to-pair.md)'s.

- AC: with the port taken the command prints one line on stderr, `kachok: cannot serve:` and the system's
  sentence, nothing on stdout, and exits with 1.
- AC: a test holds the port and reads both streams, and fails when the socket is opened outside the `try` again.
- Anchors: `cli/src/main/kotlin/io/github/youndie/kachok/cli/serve/Serve.kt`

## What was done

The socket is opened inside the `try`, so the sentence is the one for every other failure, and the engine and the
single-instance lock are given back as in any other end. `ServeRemoteTest.aTakenWsPortIsOneLineAndNothingIsServed` holds the
port, with `--remote` and without.
