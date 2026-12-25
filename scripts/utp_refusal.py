#!/usr/bin/env python3
"""
B-261: what a libtorrent peer pays, dialling a client that has no µTP. Needs `pip install libtorrent`.

    python3 scripts/utp_refusal.py --rounds 5

The listener here is the shape of this client: a TCP port that accepts, and beside it the UDP port
of the same number in one of three states —

    closed   nothing bound: the kernel answers ICMP port unreachable (the DHT off)
    silent   bound, and a µTP SYN is read and dropped (the DHT on, since B-143)
    reset    bound, and a µTP SYN is answered with ST_RESET

What is timed is `connect_peer` to `accept`. Arms are interleaved. The control turns µTP off in
libtorrent, and then the three have to be the same.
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


def one(arm, utp):
    listener = Listener(arm)
    session = lt.session(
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
    try:
        parameters = lt.parse_magnet_uri("magnet:?xt=urn:btih:" + "ab" * 20)
        parameters.save_path = "/tmp"
        handle = session.add_torrent(parameters)
        time.sleep(1.0)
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


def main():
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("--rounds", type=int, default=5)
    rounds = parser.parse_args().rounds
    print("libtorrent", lt.__version__)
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
