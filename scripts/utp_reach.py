#!/usr/bin/env python3
"""
B-261: how much further a dial would reach with µTP beside TCP, on a real swarm.

    python3 scripts/utp_reach.py swarm https://releases.ubuntu.com/26.04/<name>.torrent
    python3 scripts/utp_reach.py swarm --punch https://…            # and who could be hole-punched
    python3 scripts/utp_reach.py target 127.0.0.1:6881 127.0.0.1:1

WHAT IT DOES. Takes the info hash out of a .torrent, asks the DHT who has it, and tries every
address over TCP and over µTP at the same moment: one `connect` with this client's own ten-second
timeout, and one BEP 29 ST_SYN sent again at three and at six seconds. It announces nothing and
transfers nothing: a TCP connection is closed as soon as it opens, a µTP one is reset.

WHAT COUNTS. TCP: `connect` completed. µTP: an ST_STATE on our connection id that acknowledges our
SYN, or an ST_FIN that does — a client that accepts and at once hangs up, which over TCP is an open
connection too. ST_FIN answers are also counted on their own. Neither is a BitTorrent handshake, and that is deliberate: both stop at the same layer, so the
two columns can be compared, and neither may be compared with a count of handshakes.

WHY BOTH AT ONCE. A peer that leaves between two passes would be counted for whichever pass came
first. Tried together, the same peer in the same second answers for both transports.

NO ADDRESS IS PRINTED. The output is counts; who was in the swarm is nobody's business.
"""
import argparse
import asyncio
import collections
import hashlib
import json
import os
import random
import socket
import struct
import time
import urllib.request

BOOTSTRAP = [
    ("router.bittorrent.com", 6881),
    ("dht.transmissionbt.com", 6881),
    ("dht.libtorrent.org", 25401),
    ("router.utorrent.com", 6881),
]
TCP_TIMEOUT = 10.0
SYN_AT = (0.0, 3.0, 6.0)
UTP_TIMEOUT = 10.0
ST_FIN, ST_STATE, ST_RESET, ST_SYN = 1, 2, 3, 4


def bdecode(data, at=0):
    """Returns (value, end, spans) — spans holds the byte range of each top-level dictionary value."""
    c = data[at : at + 1]
    if c == b"i":
        end = data.index(b"e", at)
        return int(data[at + 1 : end]), end + 1, None
    if c == b"l":
        at, out = at + 1, []
        while data[at : at + 1] != b"e":
            value, at, _ = bdecode(data, at)
            out.append(value)
        return out, at + 1, None
    if c == b"d":
        at, out, spans = at + 1, {}, {}
        while data[at : at + 1] != b"e":
            key, at, _ = bdecode(data, at)
            start = at
            out[key], at, _ = bdecode(data, at)
            spans[key] = (start, at)
        return out, at + 1, spans
    colon = data.index(b":", at)
    size = int(data[at:colon])
    if colon + 1 + size > len(data):
        raise ValueError("string cut short")
    return data[colon + 1 : colon + 1 + size], colon + 1 + size, None


def bencode(value):
    if isinstance(value, int):
        return b"i%de" % value
    if isinstance(value, bytes):
        return b"%d:%s" % (len(value), value)
    return b"d" + b"".join(bencode(k) + bencode(value[k]) for k in sorted(value)) + b"e"


def compact(blob, step=6):
    for i in range(0, len(blob) - step + 1, step):
        host, port = struct.unpack("!4sH", blob[i + step - 6 : i + step])
        yield blob[i : i + step - 6], (socket.inet_ntoa(host), port)


class Udp(asyncio.DatagramProtocol):
    """One socket for the DHT and for µTP, told apart by the first byte, as a client would do it."""

    def __init__(self):
        self.krpc = {}
        self.utp = {}

    def connection_made(self, transport):
        self.transport = transport

    def datagram_received(self, data, addr):
        if data[:1] == b"d":
            try:
                message, _, _ = bdecode(data)
            except (ValueError, IndexError, RecursionError):
                return
            waiting = self.krpc.pop(message.get(b"t"), None)
            if waiting and not waiting.done():
                waiting.set_result(message)
        elif len(data) >= 20 and data[0] & 0x0F == 1:
            kind = data[0] >> 4
            connection, = struct.unpack("!H", data[2:4])
            seq, ack = struct.unpack("!HH", data[16:20])
            waiting = self.utp.get((addr[0], addr[1], connection))
            if waiting and not waiting[0].done() and kind in (ST_FIN, ST_STATE, ST_RESET):
                if kind == ST_RESET or ack == waiting[1]:
                    waiting[0].set_result((kind, seq))

    def error_received(self, exc):
        pass

    def send(self, data, addr):
        try:
            self.transport.sendto(data, addr)
        except OSError:
            pass


def utp_header(kind, connection, seq, ack):
    now = time.monotonic_ns() // 1000 & 0xFFFFFFFF
    return struct.pack("!BBHIIIHH", kind << 4 | 1, 0, connection, now, 0, 1 << 20, seq, ack)


async def ask(udp, node, method, arguments):
    transaction = os.urandom(4)
    waiting = asyncio.get_running_loop().create_future()
    udp.krpc[transaction] = waiting
    udp.send(bencode({b"t": transaction, b"y": b"q", b"q": method, b"a": arguments}), node)
    try:
        return (await asyncio.wait_for(waiting, 3)).get(b"r")
    except asyncio.TimeoutError:
        return None
    finally:
        udp.krpc.pop(transaction, None)


async def lookup(udp, info_hash, want, most_nodes):
    """BEP 5's get_peers, walked past the closest eight: this wants every peer it can find."""
    me = os.urandom(20)
    target = int.from_bytes(info_hash, "big")
    loop = asyncio.get_running_loop()
    known, asked, peers = {}, set(), set()
    for host, port in BOOTSTRAP:
        try:
            for info in await loop.getaddrinfo(host, port, family=socket.AF_INET, type=socket.SOCK_DGRAM):
                known[info[4]] = 1 << 160
        except OSError:
            continue
    while len(peers) < want and len(asked) < most_nodes:
        nearest = sorted((d, a) for a, d in known.items() if a not in asked)[:32]
        if not nearest:
            break
        batch = [a for _, a in nearest]
        asked.update(batch)
        answers = await asyncio.gather(
            *(ask(udp, a, b"get_peers", {b"id": me, b"info_hash": info_hash}) for a in batch)
        )
        for answer in answers:
            if not isinstance(answer, dict):
                continue
            nodes = answer.get(b"nodes", b"")
            for node_id, address in compact(nodes if isinstance(nodes, bytes) else b"", 26):
                known.setdefault(address, int.from_bytes(node_id, "big") ^ target)
            for value in answer.get(b"values", []) or []:
                if isinstance(value, bytes) and len(value) == 6:
                    peers.update(address for _, address in compact(value))
    return peers, len(asked)


async def try_tcp(address):
    started = time.monotonic()
    try:
        _, writer = await asyncio.wait_for(asyncio.open_connection(*address), TCP_TIMEOUT)
    except asyncio.TimeoutError:
        return "timeout", None
    except ConnectionRefusedError:
        return "refused", None
    except OSError:
        return "other", None
    writer.transport.abort()
    return "open", time.monotonic() - started


async def try_utp(udp, address):
    connection, seq = random.randrange(1, 0xFFFE), random.randrange(1, 0xFFFF)
    waiting = asyncio.get_running_loop().create_future()
    key = (address[0], address[1], connection)
    udp.utp[key] = (waiting, seq)
    started = time.monotonic()
    try:
        for i, _ in enumerate(SYN_AT):
            udp.send(utp_header(ST_SYN, connection, seq, 0), address)
            until = SYN_AT[i + 1] if i + 1 < len(SYN_AT) else UTP_TIMEOUT
            left = started + until - time.monotonic()
            done, _ = await asyncio.wait([waiting], timeout=max(left, 0))
            if done:
                kind, theirs = waiting.result()
                if kind == ST_RESET:
                    return "reset", None
                udp.send(utp_header(ST_RESET, connection + 1, seq + 1 & 0xFFFF, theirs), address)
                return ("open" if kind == ST_STATE else "hung up"), time.monotonic() - started
        return "timeout", None
    finally:
        udp.utp.pop(key, None)


async def listen_for_pex(address, info_hash, seconds):
    """What a peer offers in its extension handshake, and who it says it is connected to (BEP 10, 11)."""
    heard = {"handshake": False, "punches": False, "utp": 0, "listed": {}}
    writer = None

    async def talk():
        nonlocal writer
        reader, writer = await asyncio.wait_for(asyncio.open_connection(*address), TCP_TIMEOUT)
        reserved = bytes([0, 0, 0, 0, 0, 0x10, 0, 0])
        writer.write(b"\x13BitTorrent protocol" + reserved + info_hash + b"-XX0001-" + os.urandom(12))
        theirs = await reader.readexactly(68)
        if theirs[28:48] != info_hash:
            return
        heard["handshake"] = True
        if not theirs[25] & 0x10:
            return
        offer = b"\x14\x00" + bencode({b"m": {b"ut_pex": 1, b"ut_holepunch": 2}})
        writer.write(struct.pack("!I", len(offer)) + offer)
        while True:
            size, = struct.unpack("!I", await reader.readexactly(4))
            if size > 1 << 20:
                return
            frame = await reader.readexactly(size)
            if frame[:1] != b"\x14":
                continue
            message, _, _ = bdecode(frame, 2)
            if frame[1] == 0:
                heard["punches"] = bool(message.get(b"m", {}).get(b"ut_holepunch", 0))
            elif frame[1] == 1:
                flags = message.get(b"added.f", b"")
                for i, (_, listed) in enumerate(compact(message.get(b"added", b""))):
                    heard["listed"][listed] = flags[i] if i < len(flags) else 0

    try:
        await asyncio.wait_for(talk(), seconds)
    except (asyncio.TimeoutError, asyncio.IncompleteReadError, OSError, ValueError, IndexError, AttributeError):
        pass
    finally:
        if writer:
            writer.transport.abort()
    return heard


async def punchable(udp, info_hash, reached, at_once, seconds):
    heard = await asyncio.gather(*(listen_for_pex(a, info_hash, seconds) for a in reached))
    listed, introduced = {}, set()
    for one in heard:
        for address, flags in one["listed"].items():
            if public(address):
                listed[address] = listed.get(address, 0) | flags
                if one["punches"] and flags & 0x08:
                    introduced.add(address)
    results = await probe(udp, list(introduced), at_once)
    closed = sum(1 for (tcp, _), (utp, _) in results if tcp != "open" and utp not in ("open", "hung up"))
    return {
        "held": len(reached),
        "handshaked": sum(one["handshake"] for one in heard),
        "offer_ut_holepunch": sum(one["punches"] for one in heard),
        "sent_pex": sum(bool(one["listed"]) for one in heard),
        "listed_by_pex": len(listed),
        "listed_with_utp_flag": sum(bool(f & 0x04) for f in listed.values()),
        "listed_with_holepunch_flag": sum(bool(f & 0x08) for f in listed.values()),
        "introduced_by_a_peer_that_punches": len(introduced),
        "punchable": closed,
        "introduced_answers": {
            "{0}/{1}".format(*k): n
            for k, n in sorted(collections.Counter((t, u) for (t, _), (u, _) in results).items())
        },
    }


def public(address):
    host, port = address
    first, second = (int(x) for x in host.split(".")[:2])
    private = first in (0, 10, 127) or first >= 224 or (first, second) in ((192, 168), (169, 254))
    private = private or (first == 172 and 16 <= second < 32) or (first == 100 and 64 <= second < 128)
    return port > 1 and not private


async def probe(udp, addresses, at_once):
    gate = asyncio.Semaphore(at_once)

    async def one(address):
        async with gate:
            return await asyncio.gather(try_tcp(address), try_utp(udp, address))

    return await asyncio.gather(*(one(a) for a in addresses))


def report(results):
    raw = collections.Counter((tcp, utp) for (tcp, _), (utp, _) in results)
    table = collections.Counter()
    for (t, u), n in raw.items():
        table[(t, "open" if u == "hung up" else u)] += n
    total = len(results)
    tcp = sum(n for (t, _), n in table.items() if t == "open")
    utp = sum(n for (_, u), n in table.items() if u == "open")
    both = table[("open", "open")]
    timed_out = sum(n for (t, _), n in table.items() if t == "timeout")
    return {
        "addresses": total,
        "tcp": tcp,
        "utp": utp,
        "both": both,
        "tcp_only": tcp - both,
        "utp_only": utp - both,
        "neither": total - tcp - utp + both,
        "gain_percent": round(100 * (utp - both) / tcp, 1) if tcp else None,
        "tcp_timed_out": timed_out,
        "tcp_timed_out_and_utp_open": table[("timeout", "open")],
        "table_tcp_utp": {"{0}/{1}".format(*k): n for k, n in sorted(raw.items())},
    }


async def main():
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    commands = parser.add_subparsers(dest="command", required=True)
    swarm = commands.add_parser("swarm", help="everyone the DHT knows for a torrent")
    swarm.add_argument("torrent", help="URL or path of a .torrent")
    swarm.add_argument("--want", type=int, default=1500, help="stop looking for peers past this many")
    swarm.add_argument("--nodes", type=int, default=1200, help="DHT nodes to ask at most")
    swarm.add_argument("--at-once", type=int, default=50, help="addresses tried at a time")
    swarm.add_argument("--punch", action="store_true", help="also ask the reached peers, over PEX, who can be punched")
    swarm.add_argument("--hold", type=int, default=75, help="seconds to listen for PEX")
    target = commands.add_parser("target", help="host:port, for the controls")
    target.add_argument("address", nargs="+")
    arguments = parser.parse_args()

    loop = asyncio.get_running_loop()
    _, udp = await loop.create_datagram_endpoint(Udp, local_addr=("0.0.0.0", 0))

    if arguments.command == "target":
        addresses = [(h, int(p)) for h, p in (a.rsplit(":", 1) for a in arguments.address)]
        for address, ((tcp, _), (utp, _)) in zip(addresses, await probe(udp, addresses, 10)):
            print("{0}:{1} tcp={2} utp={3}".format(*address, tcp, utp))
        return

    if "://" in arguments.torrent:
        with urllib.request.urlopen(arguments.torrent, timeout=30) as response:
            data = response.read()
    else:
        with open(arguments.torrent, "rb") as file:
            data = file.read()
    _, _, spans = bdecode(data)
    info_hash = hashlib.sha1(data[slice(*spans[b"info"])]).digest()
    peers, nodes = await lookup(udp, info_hash, arguments.want, arguments.nodes)
    addresses = [a for a in peers if public(a)]
    random.shuffle(addresses)
    started = time.time()
    results = await probe(udp, addresses, arguments.at_once)
    punch = {}
    if arguments.punch:
        reached = [a for a, ((tcp, _), _) in zip(addresses, results) if tcp == "open"][:300]
        found = await punchable(udp, info_hash, reached, arguments.at_once, arguments.hold)
        found["punch_gain_percent"] = round(100 * found["punchable"] / len(reached), 1) if reached else None
        punch = {"punch": found}
    print(
        json.dumps(
            {
                "torrent": arguments.torrent.rsplit("/", 1)[-1],
                "at": time.strftime("%Y-%m-%dT%H:%M:%S%z", time.localtime(started)),
                "seconds": round(time.time() - started),
                "dht_nodes_asked": nodes,
                **report(results),
                **punch,
            },
            indent=2,
        )
    )


if __name__ == "__main__":
    asyncio.run(main())
