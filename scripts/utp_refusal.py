#!/usr/bin/env python3
"""
B-261: what a libtorrent peer pays, dialling a client that has no µTP. Needs `pip install libtorrent`.

    python3 scripts/utp_refusal.py --rounds 5
    python3 scripts/utp_refusal.py --rounds 5 --against 6881     # a kachok already running here (B-262)

The listener here is the shape of this client: a TCP port that accepts, and beside it the UDP port
of the same number in one of three states —

    closed   nothing bound: the kernel answers ICMP port unreachable (the DHT off)
    silent   bound, and a µTP SYN is read and dropped (the DHT on, since B-143)
    reset    bound, and a µTP SYN is answered with ST_RESET

What is timed is `connect_peer` to `accept`. Arms are interleaved. The control turns µTP off in
libtorrent, and then the three have to be the same.

Against a running client nobody here sees `accept`, so what is timed is `connect_peer` to the
connection standing at the client's port in the kernel's table (Linux only). libtorrent's own
`peer_connect_alert` will not do: it says "connected (uTP)" of a port nobody is on. The DHT is asked
a `ping` on the same port before every dial.
"""
import argparse
import socket
import statistics
import struct
import threading
import time

import libtorrent as lt

ST_RESET, ST_SYN = 3, 4


class Listener:
    def __init__(self, arm):
        self.tcp = socket.socket()
        self.tcp.bind(("127.0.0.1", 0))
        self.tcp.listen(8)
        self.tcp.settimeout(40)
        self.port = self.tcp.getsockname()[1]
        self.syns = 0
        self.udp = None
        if arm != "closed":
            self.udp = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            self.udp.bind(("127.0.0.1", self.port))
            threading.Thread(target=self.answer, args=(arm == "reset",), daemon=True).start()

    def answer(self, reset):
        while True:
            try:
                data, peer = self.udp.recvfrom(2048)
            except OSError:
                return
            if len(data) < 20 or data[0] != ST_SYN << 4 | 1:
                continue
            self.syns += 1
            if reset:
                # The SYN carries the id its sender receives on, so it goes back unchanged, and
                # `ack_nr` is the SYN's own number: libtorrent ignores a reset that acknowledges
                # anything it has not sent.
                connection, seq = data[2:4], data[16:18]
                self.udp.sendto(struct.pack("!BB", ST_RESET << 4 | 1, 0) + connection + bytes(14 - 2) + seq + seq, peer)

    def close(self):
        self.tcp.close()
        if self.udp:
            self.udp.close()


def session_with(utp):
    return lt.session(
        {
            "listen_interfaces": "127.0.0.1:0",
            "enable_dht": False,
            "enable_lsd": False,
            "enable_upnp": False,
            "enable_natpmp": False,
            "enable_outgoing_utp": utp,
            "allow_multiple_connections_per_ip": True,
        }
    )


def torrent_in(session):
    parameters = lt.parse_magnet_uri("magnet:?xt=urn:btih:" + "ab" * 20)
    parameters.save_path = "/tmp"
    handle = session.add_torrent(parameters)
    time.sleep(1.0)
    return handle


def one(arm, utp):
    listener = Listener(arm)
    session = session_with(utp)
    try:
        handle = torrent_in(session)
        started = time.monotonic()
        handle.connect_peer(("127.0.0.1", listener.port))
        try:
            connection, _ = listener.tcp.accept()
        except socket.timeout:
            return None, listener.syns
        took = time.monotonic() - started
        connection.close()
        return took, listener.syns
    finally:
        listener.close()
        del session


def pinged(port):
    query = {b"t": b"aa", b"y": b"q", b"q": b"ping", b"a": {b"id": b"k" * 20}}
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as asker:
        asker.settimeout(2)
        asker.sendto(lt.bencode(query), ("127.0.0.1", port))
        try:
            return lt.bdecode(asker.recv(2048)).get(b"y") == b"r"
        except socket.timeout:
            return False


def arrived_at(port):
    """The far ends of every connection the client on [port] has been given, closed ones included."""
    ends, listening = set(), False
    for table in ("/proc/net/tcp", "/proc/net/tcp6"):
        with open(table) as rows:
            for row in list(rows)[1:]:
                local, remote, state = row.split()[1:4]
                if int(local.rsplit(":", 1)[1], 16) == port:
                    listening = listening or state == "0A"
                    if state != "0A":
                        ends.add(remote)
    if not listening:
        raise SystemExit("nobody listens on TCP port {0}".format(port))
    return ends


def against(port, rounds):
    taken, answered = [], 0
    for _ in range(rounds):
        answered += pinged(port)
        session = session_with(True)
        handle = torrent_in(session)
        before = arrived_at(port)
        started = time.monotonic()
        handle.connect_peer(("127.0.0.1", port))
        took = None
        while took is None and time.monotonic() - started < 40:
            time.sleep(0.005)
            if arrived_at(port) - before:
                took = time.monotonic() - started
        taken.append(took)
        print("  port {0} {1}".format(port, "never" if took is None else "%.3f s" % took))
        del session
    arrived = [t for t in taken if t is not None]
    middle = "%.3f s" % statistics.median(arrived) if arrived else "never"
    print("against {0} median {1} ({2} of {3}), DHT answered {4} of {3}".format(
        port, middle, len(arrived), rounds, answered))


def main():
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("--rounds", type=int, default=5)
    parser.add_argument("--against", type=int, metavar="PORT", help="dial a client running here instead")
    options = parser.parse_args()
    rounds = options.rounds
    print("libtorrent", lt.__version__)
    if options.against:
        against(options.against, rounds)
        return
    for utp in (True, False):
        times = {"closed": [], "silent": [], "reset": []}
        for _ in range(rounds):
            for arm, taken in times.items():
                took, syns = one(arm, utp)
                taken.append(took)
                print("  utp={0} {1:7} {2} syns={3}".format(utp, arm, "never" if took is None else "%.3f s" % took, syns))
        for arm, taken in times.items():
            arrived = [t for t in taken if t is not None]
            middle = "%.3f s" % statistics.median(arrived) if arrived else "never"
            print("outgoing utp={0} {1:7} median {2} ({3} of {4})".format(utp, arm, middle, len(arrived), rounds))


if __name__ == "__main__":
    main()
