# Analysis: a phone is allowed in, and can be shut out

> A working artefact of the branch, from docs-bootstrap v0.5.0's `templates/analysis.md`, opened on
> the documents as they stood at `221793f`. **Deleted before the branch merges.** What it settled is
> in `feature-remote-pairing`, the two screens, the `control` and `cli` documents, research D18 and
> the acceptance of the items.

A cell the documents did not answer is written `?` with the number of its answer in section 5. The
items are the ones the brief's seeds became: B-196 the socket's move, B-197 the messages, B-198 the
devices, B-199 the listener, B-200 `serve --remote`, B-202 the window's section, B-203 the module,
B-204 the pairing screen, B-205 the walk. B-215 to B-218 did not exist when it was opened.

A decision here is a default this analysis took. The owner was not asked about any of them.

## 1. Owner

| # | Thing | What it does | Item whose acceptance fails without it | If left out: what the user sees instead |
|---|---|---|---|---|
| O1 | the switch, in the window | turns the listener on and off | B-202 | — |
| O2 | the switch, at the next start of the client, hidden in the tray included | the listener is on again | `?` → 1 | the phone stops working after a reboot until somebody opens the settings |
| O3 | turning it off while devices are paired | closes every connection; what happens to the devices | B-199 closes; the devices `?` → 2 | — |
| O4 | the address beside the code | tells the phone where to go | `?` → 3 | an address the phone cannot reach, on a computer with two networks |
| O5 | the QR code, in the window | the same as typing | B-202 by its picture only: `?` → 4 | a code that matches its reference and that no phone reads |
| O6 | "Show a new code" | replaces the code | B-202 | — |
| O7 | the time a code has left, at zero | | `?` → 5 | a dead code beside an instruction to scan it |
| O8 | `Pairing` becoming `Devices` | the code goes away once it was used | `?` → 6 | the person does not know that it worked |
| O9 | "last connection" | says which device is in use | `?` → 7 | a date nobody defined |
| O10 | Revoke, and its dialog | shuts one device out | B-198, B-202 | — |
| O11 | "Pair another device" | a code with devices already there | B-202; the state is drawn with "no devices yet": `?` → 6 | the list disappears while a second phone is paired |
| O12 | the port cannot be bound | the system's words | B-202 for the window; how to get out of it, and `serve`: `?` → 8 | a switch that is on and does nothing |
| O13 | `serve --remote`: list, revoke, a new code after two minutes | the same three things the window's section does | `?` → 9 | a lost phone cannot be shut out, and the second phone needs a restart |
| O14 | "Scan the code" when there is no scanner, the camera is refused, or the code is not ours | | `?` → 10 | a button that returns to the same screen |
| O15 | the address field | where to connect; it has no place for a port | `?` → 11 | typing fails on every computer |
| O16 | the code field | `K7Q2-M4XD`, typed by a person | `?` → 12 | `k7q2m4xd` is refused |
| O17 | Cancel, while connecting | closes the connection | B-204 | — |
| O18 | "Try again", after a refusal and after silence | | `?` → 13 | the address is typed again |
| O19 | where the app goes once it is paired | the torrent list, which is an item of the *next* stage | `?` → 14 | a blank screen at the end of the first stage |
| O20 | "Forget this client" | a rule of this feature, on a screen of the other one | `?` → 14 | the first stage ends with no way to unpair the phone |
| O21 | the start destination: paired or not | | B-204 | — |
| O22 | the port the listener takes | a phone remembers it; `serve --ws-port` is 0 today, and the system picks another each time | `?` → 15 | "a restart keeps the devices" fails at the first restart |
| O23 | who a connection is, when it comes from this machine to the network port | the rule asks for the *peer's* address | `?` → 16 | a proxy or an emulator on the computer turns a stranger into the owner |
| O24 | the device's name | drawn in the window, sent by a stranger's program | `?` → 17 | a name a page long, or two rows called the same |
| O25 | the computer's firewall | lets the bind succeed and drops the phone | `?` → 18 | "did not answer", with nothing to do about it |

## 2. Shared facts

| # | Fact | Every place that shows or computes it | The one rule, and where it is computed | What changes it, and which places then follow |
|---|---|---|---|---|
| S1 | are remotes accepted | the switch in the preferences; the `--remote` flag; the listener | two sources: `?` → 19 | a window takes the engine from a `serve` with a phone on it |
| S2 | the address and port | the section, the QR code, `serve`'s output, the phone's pairing, `Unreachable`, `Connecting` | `control` computes it once | the router gives the computer another address: `?` → 20 |
| S3 | the backend's name | `paired`, `welcome`, the phone's list and its client screen | `control`; what it is when the host name is `localhost` or missing: `?` → 21 | — |
| S4 | how long a code lives | the countdown, `serve`'s text, the check | the backend's own clock, one that a corrected system time does not move; the countdown shows what the backend says is left | — (settled with 5) |
| S5 | the token | the phone's storage; the device's record on the disk | "never shown again" says nothing about the file: `?` → 22 | a backup of the configuration directory opens the client |
| S6 | the protocol version | `hello`, `welcome`; `pair` has none | `?` → 23 | a phone pairs, uses up the code, and is refused straight after |
| S7 | why something was refused | the sentence; the phone's choice of screen | the reason a program reads, research D19; what each reason *does* on the phone: `?` → 24 | — |

## 3. Life cycle

| # | Entity | States, and who moves it | What each move does to other entities | How each move is undone | When its time passes, on an installation that runs for weeks | What can happen twice, or in part |
|---|---|---|---|---|---|---|
| L1 | pairing code | shown by the person, used by a phone, expired by the clock, cancelled by a new one | used: a device | a new one | `?` → 5 | two phones at once: one wins, the check and the use are one step. A guess, repeated: `?` → 25. A code that was never shown: the table has words for "expired" and "used" and none for a mistyped one: `?` → 26 |
| L2 | device | paired; revoked | revoked: its connection closes | revoking: by pairing again. A revoked device and one that never existed: `?` → 27 | nothing: a device unused for a year stays until it is revoked. → 32 | the answer to `pair` is lost on the way: `?` → 28. The same phone is paired again: `?` → 29 |
| L3 | a device's record on the disk | written at pairing, on revoking, when it connects | — | — | — | one file unreadable: `?` → 30 |
| L4 | connection | open, identified, closed | — | the phone reconnects | a phone asleep keeps it open and reads nothing: research Risk 9 | the same device twice, the old one not dead yet: `?` → 31 |
| L5 | the phone's pairing | made by `paired`; deleted by forgetting or by a refusal | — | pairing again | — | the app is removed and installed again: the pairing is gone, the computer still lists it → 33. The app is killed while pairing → 34 |
| L6 | accepting remotes | off, on | off: a shown code is cancelled, connections close | the switch | — | see 2 |

## 4. Questions to every command and page

Only the ones nothing answered.

- *The backend does not answer*: `Connecting` has no end written down: `?` → 35.
- *The backend is somebody else's*: the computer's address now belongs to another machine, and the
  phone sends it a token → 36.
- *Reached another way*: the QR code read by the phone's own camera → 37.

## 5. How each open cell ended

| n | What | Ended as | Changed |
|---|---|---|---|
| 1 | **Decision.** The switch is remembered and the listener starts with the client, before any window is drawn: autostart opens the client hidden in the tray, and that is when a phone needs it | decision | AC of B-202 |
| 2 | **Decision.** Off keeps the devices and refuses them; on, they connect again. Off is not a way to revoke, and the sentence beside the switch says so | decision | rule; `Off`; AC of B-198 |
| 3 | **Decision.** Every private IPv4 address of an interface that is up is a candidate, read again each time a code is shown. The QR code carries all of them and the phone tries them together; the text shows each on its line. With none, the section says that the computer is on no network and shows no code. IPv6 is left out: a phone on the same network has IPv4 too | decision | `Pairing`; flow; AC of B-199, B-202, B-204 |
| 4 | **Decision.** Dark on light with its quiet zone in every kit and skin, and a test decodes the drawn picture back to its text | decision | AC of B-202, B-200 |
| 5 | **Decision.** While the code is on the screen a new one replaces it at zero; when the section leaves the screen the code is cancelled. A code is good only while somebody can see it | decision | rule; scenario; AC of B-198, B-202 |
| 6 | **Decision.** A used code takes the section to `Devices` by itself, with the new device in it. With devices already there, `Pairing` keeps them under the code | decision | `Pairing`; navigation; AC of B-202 |
| 7 | **Decision.** The last `hello` that was accepted; while the device is connected the row says so instead of a date. Written on connect and on close, not every second | decision | `Devices`; AC of B-198 |
| 8 | **Decision.** Off and on again is the retry, and the section says so. `serve --remote` ends with exit code 1 and the system's sentence. Neither takes another port: the phones know this one | decision | `BindFailed`; AC of B-200, B-202 |
| 9 | **Item** B-218: `kachok remote` lists, revokes and asks for a new code, from another terminal, through the lock the running client holds | item | B-218 |
| 10 | **Decision.** Each leads to `Manual` with a sentence saying which of the three it was | decision | navigation; AC of B-204 |
| 11 | **Decision.** The field takes `address` or `address:port`; without a port it is the default one, which is the owner's question 7 | decision | `Manual`; AC of B-204 |
| 12 | **Decision.** Eight characters of an alphabet without look-alikes; case, spaces and the dash are ignored | decision | rule; AC of B-198, B-204 |
| 13 | **Decision.** Back to where it was tried from, with what was typed still there | decision | navigation; AC of B-204 |
| 14 | **Decision.** The first stage ends at a plain page: the client's name, whether it is connected, how many torrents it has, "Forget this client". It has no artboard and is replaced by the list. The scenarios that say "the torrent list" are accepted against that page in this stage and again in the next | decision | scenarios; AC of B-204; B-210 |
| 15 | **Decision.** The port is kept with the instance id and is the same at every start, whatever the default turns out to be | decision | rule; AC of B-199 |
| 16 | **Decision.** The listener a connection arrived at decides, not its address: the network one always asks for a token, from this machine too. `serve`'s loopback socket stays apart and as it is | decision | rule, which used to say the opposite for loopback; AC of B-199 |
| 17 | **Decision.** The phone's model by default. The backend cuts it to 64 characters and drops control characters; two alike are told apart by the date they were paired | decision | AC of B-198 |
| 18 | **Line.** Nothing can be detected from here. `Pairing` says to allow kachok through the computer's firewall if the phone gets no answer, and `Unreachable` names it third after the network and the switch. That Windows asks when the port is bound is not checked | line | `Pairing`, `Unreachable`; AC of B-205 |
| 19 | **Line.** The flag belongs to one run and the switch to the window; neither writes the other. When a window with its switch off takes the engine from `serve --remote`, the phone sees what "off" always looks like | line | rule; AC of B-217 |
| 20 | **Decision.** The phone offers "Pair again" when the remembered address has not answered for half a minute. The old pairing stays until the new one is made. Finding the computer by itself is left out of the first version | decision | rule; AC of B-204 |
| 21 | **Decision** (the brief's own question). The host name's first label; when it is missing, `localhost` or an address, "kachok at" and the address shown | decision | AC of B-199 |
| 22 | **Decision.** The backend keeps a SHA-256 of the token and compares in constant time. The token is random and long, so it needs no salt | decision | rule; AC of B-198 |
| 23 | **Decision.** `pair` carries the version too and is refused before the code is used | decision | the contract; AC of B-197 |
| 24 | **Decision.** Only "not paired" deletes the phone's pairing. A version it cannot speak, or a silence, keeps it. The version's sentence says which of the two has to be updated | decision | rule; AC of B-197, B-204 |
| 25 | **Decision.** Five wrong codes cancel the one that is shown, and the section shows a new one | decision | rule; scenario; AC of B-198 |
| 26 | **Decision.** "this is not the code on the screen; check it and try again" | decision | scenario; the contract; AC of B-198 |
| 27 | **Decision.** One answer for both, "this device is no longer paired". Revoking deletes the record, and no list of the dead is kept | decision | the contract; AC of B-198 |
| 28 | **Decision.** A device is listed at its first `hello`, which follows `paired` on the same connection. If that does not come within the five seconds the pairing is dropped, and the code stays used | decision | flow; AC of B-198 |
| 29 | **Decision.** A phone that has a pairing with this client sends its device id with `pair`, and the record is replaced. Without it — the app was reinstalled — there are two rows, told apart by their dates | decision | the contract; AC of B-198 |
| 30 | **Decision.** One file per device. An unreadable one costs that device its pairing and is reported once; the others load. The precedent is B-138 | decision | AC of B-198 |
| 31 | **Decision.** The newer connection wins and the older is closed | decision | AC of B-199 |
| 32 | **Line.** Stays, and is seen in the list with its date | line | nothing changes |
| 33 | **Line.** The app starts at `Welcome`; the computer lists the old row until it is revoked, as the rule says already | line | nothing changes |
| 34 | **Line.** The app starts at `Welcome` and the code is still good, or 28 applies | line | nothing changes |
| 35 | **Decision.** Five seconds to connect and to be answered, over all addresses together; then `Unreachable` | decision | rule; AC of B-204 |
| 36 | **Line.** Research D18 already gives the token to whoever reads the network; a stranger's machine that has it still has to reach this one | line | nothing changes |
| 37 | **Line.** Nothing opens: the app does not claim the address the code holds. Whether it should claim any is the owner's question 8 | line | nothing changes |

## 6. What it could not settle

The listener's default port, where the app comes from and what signs it, and what opens the app:
research, Open questions 6 to 8. They are the owner's.
