# Analysis: the list and the toolbar, in a pocket

> A working artefact of the branch, from docs-bootstrap v0.5.0's `templates/analysis.md`, opened on the documents as they
> stood at `8363e2e` and on the unmerged drafts of this feature. **Deleted before the branch merges.** What it settled is in
> research D21 and the acceptance of the items.

`?` is a cell nothing answered, with the number of its answer in section 5. A decision here is a default this analysis took;
the owner was not asked about any of them.

## 1. Owner

| # | Thing | What it does | Item whose acceptance fails without it | If left out: what the user sees instead |
|---|---|---|---|---|
| O1 | the order of the rows | the contract: "in no particular order; the client sorts" | `?` → 1 | rows that change places when a torrent is added |
| O2 | a row's state | one of the design's seven; the client has an eighth, *Queued* | B-207 for the function; which states: `?` → 2 | a torrent that waits for its turn is drawn as downloading nothing |
| O3 | the banner "Not connected — trying again" | says that the rows are old | B-207; the pairing's page has two more reasons, the permission and "lost for 30 s, pair again": `?` → 3 | a phone that may not reach the network says that it is trying |
| O4 | the page before the first snapshot when nobody answers | `Connecting` has a progress indicator | `?` → 3 | it turns for ever |
| O5 | the rates of a stale list | drawn, dimmed | `?` → 4 | 4.3 MiB/s from a computer that is off |
| O6 | Pause, Resume, Remove | send the request | B-207; between the press and the snapshot: `?` → 5 | pressed twice, or nothing happens and nobody says so |
| O7 | Remove, without data | takes the torrent off the list | B-207; it asks nothing, beside a button that does: `?` → 6 | one slip, and the torrent is gone from a phone that has no file to add it from |
| O8 | the actions of a row that is a magnet | | `?` → 7 | Pause on something that cannot be paused |
| O9 | the sheet or the dialog when its torrent goes, or the connection does | | `?` → 8 | a confirmation for something that is not there |
| O10 | the docked refusal | the backend's sentence until dismissed | B-207; a second one, and the one sentence per file of a removal: `?` → 9 | the last of five hundred |
| O11 | Add | sends; leads to the list | B-209; nothing in the contract says that it worked: `?` → 10 | the page closes on a refusal that has not come yet |
| O12 | a magnet's refusal, minutes later | "a sentence, when it happens" | B-216; the phone is connected only while it is looked at: `?` → 11 | the sentence goes to a closed connection, and the row is gone |
| O13 | the check of a link | on the phone, before it is sent | B-209; the parser is the engine's, and the app has the contract alone: `?` → 12 | two parsers that disagree |
| O14 | "Choose a .torrent file" | sends the bytes | B-209; a message from a remote ends at 4 MiB: `?` → 13 | the connection is closed and the page says "did not answer" |
| O15 | a link and a file, both given | | `?` → 14 | which of them is added |
| O16 | where it is saved | the backend's default directory | nobody says it: → 15, left out | — |
| O17 | a link or a file opened on the phone | | open question 8, the owner's → 16, left out | kachok is not among the apps to open it with |
| O18 | the unit a limit is typed in | the window: KiB/s; the drawing: MiB/s | `?` → 17 | a limit set in the window that the phone cannot show |
| O19 | who writes a limit down | `keepLimits`, whoever changed it | B-210 | — |
| O20 | a row of a magnet, pressed | opens the details | `?` → 7 | a page of dashes |
| O21 | a file that is not wanted | in the Files tab | `?` → 18 | 0 % for ever |
| O22 | "Forget this client" | moves from the stand-in page | B-210 | — |
| O23 | sending at all | the app's connection has no way to send a request, or to hear a refusal after `hello` | inside B-207, which waits for the design: `?` → 19 | — |

## 2. Shared facts

| # | Fact | Every place that shows or computes it | The one rule, and where it is computed | What changes it, and which places then follow |
|---|---|---|---|---|
| S1 | a torrent's state | the window's `stateOf`; the phone's row and details | two functions over two types, one order of precedence: `?` → 2 | a new state |
| S2 | the percentage | the window's row, the phone's row, the details | `downloaded / totalLength`, rounded down; while checking, pieces: `?` → 20 | — |
| S3 | a torrent's rates; the totals | the window, the phone's row, header | the backend sums the peers; the phone sums the torrents | a stale list: → 4 |
| S4 | "not current" | the list, the details, This client | the acceptance says five seconds, `BackendClient` waits ten for a frame: `?` → 21 | a phone that comes back into sight: `?` → 22 |
| S5 | a snapshot older than the newest | the feature's rule | one connection is one TCP stream: the rule can never fire → 23 | — |
| S6 | a magnet being fetched | the window's rows, outside the `TorrentSet`; no snapshot | research, open question 9: `?` → 7 | it becomes a torrent, fails, or is taken off: `?` → 11 |
| S7 | the largest `.torrent` | the backend's `MAX_MESSAGE`; the phone's check | `?` → 13 | — |

## 3. Life cycle

| # | Entity | States, and who moves it | What each move does to other entities | How each move is undone | When its time passes, on an installation that runs for weeks | What can happen twice, or in part |
|---|---|---|---|---|---|---|
| L1 | a magnet being fetched | asked for by a client; a torrent, by the swarm; failed, by the swarm; taken off: `?` → 11 | a torrent: kept, started | `?` → 11 | the client closes meanwhile: `?` → 24 | sent twice; sent while the torrent is there: `?` → 25 |
| L2 | a request the phone sent | sent; seen in a snapshot; refused; lost with the connection | — | — | `?` → 5 | the connection ends after the press: `?` → 5 |
| L3 | the last snapshot on the phone | current, not current | commands | the next one | the app was closed by Android: nothing is kept, → 3 | — |
| L4 | a page of a torrent | open, gone | — | the torrent is added again: the page stays *Gone*, → 26 | — | — |
| L5 | what was typed on Add | typed, sent, refused, accepted | — | — | — | the phone is turned, or the app is closed by Android while the file picker is open: `?` → 27 |

## 4. Questions to every command and page

- **A library of many files.** A snapshot has every file of every torrent, once a second, over Wi-Fi: `?` → 28.
- **The other fetches.** An agent's magnet is fetched inside its own request, and is in no list either: `?` → 29.
- Refused by a rule, not answered, pressed twice: 5, 9, 10.
- Reached with "back": the sheet, the dialog and `Editing` close before the page does. The platform's rule → no row.

## 5. Answers

| # | Answer | Ends as |
|---|---|---|
| 1 | By name, compared as the window's default sort does. The phone has no other order | decision; AC of B-232 |
| 2 | The window's precedence: error, paused, queued, checking, seeding, downloading; a magnet is not a torrent. *Queued* is drawn. One table is read by the tests of both | decision; AC of B-232, a row in B-206 |
| 3 | Two more pictures, `Torrents_NotPermitted` and `Torrents_Lost`; both also when no snapshot ever came, over an empty page | decision; states of B-206, AC of B-207 |
| 4 | A stale list shows no rates and no totals: a rate is of now | decision; `Torrents_Stale`, AC of B-232 |
| 5 | The control waits until a snapshot shows the change, and five seconds at most; then, or when the connection ends, "study-pc did not answer". Nothing is sent again by itself | decision; AC of B-232 |
| 6 | It asks, as the window does. One dialog with two texts; the picture is of the one with data | decision; AC of B-207 |
| 7 | A list of its own in the snapshot, `fetching`: hash, name if the link has one, failure. Its row has one action, Remove, and opens no page | decision; closes open question 9; AC of B-216 |
| 8 | Its torrent gone: closes. The connection gone: stays, and cannot be confirmed | decision; AC of B-207 |
| 9 | The newest replaces the one before. A removal says once what it could not delete, with the first file and how many more | decision; AC of B-207 and B-216 |
| 10 | A new reply, `added`, with the info hash, to the client that asked: for a file when it is in the set, for a magnet when the fetch has begun. The page waits for it, five seconds at most | decision; message; AC of B-216, B-209 |
| 11 | A fetch that failed stays in `fetching` with its sentence until somebody takes it off or sends the link again. `remove` of its hash takes it off, or stops it | decision; AC of B-216 |
| 12 | The contract gets the check, a function of the link to its hash or to a sentence. The engine's parser stays; a test that sees both runs one table through them | decision; AC of B-232 |
| 13 | Three mebibytes, a constant of the contract, said by the phone before it sends | decision; AC of B-232, B-209 |
| 14 | One replaces the other | decision; AC of B-209 |
| 15 | Left out: "saved where the computer saves" needs a directory in the snapshot that nobody else reads | line |
| 16 | Left out until the owner answers | line |
| 17 | Typed in KiB/s, as in the window, and shown in the unit that reads best | decision; `RemoteClient_Editing`, AC of B-210 |
| 18 | "Not wanted" in the place of its share | decision; `TorrentDetails_Files`, AC of B-208 |
| 19 | An item before the drawing: the connection that sends, the state of a page, the rules | item B-232 |
| 20 | The window's rule, 99.9 % is 99 % | decision; AC of B-232 |
| 21 | Five seconds without a snapshot is not current; ten without a frame is a new connection, as today | decision; AC of B-232 |
| 22 | The list is there at once, its commands wait, and the banner comes after a second without a snapshot | decision; AC of B-232 |
| 23 | The rule goes. `BackendClient` keeps its own check, which costs nothing | line |
| 24 | It is forgotten, as the window forgets its own today | line |
| 25 | A torrent that is there: the set's sentence, at once. A magnet that is being fetched: "this magnet is being fetched already" | decision; AC of B-216 |
| 26 | *Gone* is of the page and not of the torrent | line |
| 27 | What was typed is kept. A chosen file is chosen again | decision; AC of B-209 |
| 28 | Measured before it is changed | item B-233 |
| 29 | The window's fetches and an agent's go through the same list as a phone's | item B-234 |
