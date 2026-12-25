#!/usr/bin/env python3
"""
B-268: what kachok takes from one fast near peer, alone or among slow ones. Linux, needs
`pip install libtorrent` and an unprivileged user namespace with `tc netem`.

    ./gradlew :cli:installDist
    unshare -rnpf --kill-child --mount-proc python3 scripts/fast_peer.py \\
        --cli cli/build/install/cli/bin/cli --slow 40 --extra "--peers 50" --complete

`--peers 50` narrows the window of open pieces to ten of 4 MiB, which is what a swarm of hundreds
does to the default one, with a fifth of the processes. `--link 100` puts everybody behind one
100 Mbit/s line. `--kill-child` matters: a run cut short by a timeout otherwise leaves its client
running, and the next measurement is of a busy machine.

Every rate is the seeds' own payload counter, so a block delivered twice counts twice:
`delivered_all_MiB` over the size is the waste. Prints one JSON line.
"""
import argparse
import hashlib
import http.server
import json
import os
import re
import shutil
import signal
import socket
import struct
import subprocess
import sys
import tempfile
import threading
import time

import libtorrent as lt

p = argparse.ArgumentParser()
p.add_argument("--cli", required=True)
p.add_argument("--label", default="")
p.add_argument("--work", default="/tmp/kachok-fast-peer")   # the seeds' file is kept here between runs
p.add_argument("--slow", type=int, default=0)
p.add_argument("--slow-rate", type=int, default=300)      # KiB/s each
p.add_argument("--fast-rate", type=int, default=40960)    # KiB/s, 0 = no limit
p.add_argument("--piece", type=int, default=4096)         # KiB
p.add_argument("--size", type=int, default=512)           # MiB
p.add_argument("--delay", type=float, default=1)          # ms each way asked of netem
p.add_argument("--far", type=float, default=25)          # ms each way to a slow peer
p.add_argument("--link", type=int, default=0)          # Mbit/s everything shares, 0 = no limit
p.add_argument("--complete", action="store_true")       # run to the end and report the bytes that came twice
p.add_argument("--late", type=float, default=5)           # s the fast peer joins after the start
p.add_argument("--from", dest="start", type=float, default=1)
p.add_argument("--secs", type=float, default=12)
p.add_argument("--extra", default="")
p.add_argument("--kachok-seed", default="")   # this binary is the fast peer, with these options after it
a = p.parse_args()

def sh(c): subprocess.run(c, shell=True, check=True)
sh("ip link set lo up")
# Two distances: everything a.delay each way, and the slow peers, on ports 0x4f00-0x4fff, a.far each way.
if a.link: sh(f"tc qdisc add dev lo root handle 9: tbf rate {a.link}mbit burst 256k latency 300ms")
sh(f"tc qdisc add dev lo {'parent 9:1' if a.link else 'root'} handle 1: prio bands 3 priomap 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0")
sh(f"tc qdisc add dev lo parent 1:1 netem delay {a.delay}ms limit 100000")
sh(f"tc qdisc add dev lo parent 1:3 netem delay {a.far}ms limit 100000")
for side in ("sport", "dport"): sh(f"tc filter add dev lo parent 1: protocol ip u32 match ip protocol 6 0xff match ip {side} 0x4f00 0xff00 flowid 1:3")
os.makedirs(a.work, exist_ok=True)
work = tempfile.mkdtemp(prefix="lan-", dir=a.work)
proc = kseed = None
try:
    # One byte repeated, and not zeroes: a fresh sparse file already matches those.
    seed = f"{a.work}/seed-{a.size}"
    os.makedirs(seed, exist_ok=True)
    if not os.path.exists(f"{seed}/payload.bin"):
        with open(f"{work}/payload.bin", "wb") as f:
            for _ in range(a.size): f.write(b"\x5a" * (1 << 20))
        os.rename(f"{work}/payload.bin", f"{seed}/payload.bin")
    fs = lt.file_storage(); fs.add_file("payload.bin", a.size << 20)
    ct = lt.create_torrent(fs, a.piece << 10, lt.create_torrent.v1_only)
    peers = []
    class T(http.server.BaseHTTPRequestHandler):
        def do_GET(self):
            body = lt.bencode({b"interval": 2, b"min interval": 2, b"peers": b"".join(
                socket.inet_aton(h) + struct.pack(">H", q) for h, q in peers)})
            self.send_response(200); self.send_header("Content-Length", str(len(body))); self.end_headers(); self.wfile.write(body)
        def log_message(self, *_): pass
    srv = http.server.ThreadingHTTPServer(("127.0.0.1", 0), T)
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    h = hashlib.sha1(b"\x5a" * (a.piece << 10)).digest()
    for i in range(ct.num_pieces()): ct.set_hash(i, h)
    blob = lt.bencode(ct.generate())            # the seeds get no tracker: they must not find each other
    ct.add_tracker(f"http://127.0.0.1:{srv.server_port}/announce")
    open(f"{work}/t.torrent", "wb").write(lt.bencode(ct.generate()))
    sessions = []; SLOW = 0x4f00 - 20000
    def add(rate, n):
        s = lt.session({"listen_interfaces": f"127.0.0.1:{20000+n}", "enable_dht": False, "enable_lsd": False,
            "enable_upnp": False, "enable_natpmp": False, "aio_threads": 2, "hashing_threads": 1,
            "enable_outgoing_utp": False, "enable_incoming_utp": False, "alert_mask": 0, "allow_multiple_connections_per_ip": True, "max_queued_disk_bytes": 1<<26,
            # A slow peer keeps libtorrent's own buffer, half a second of what it sends: with a large one
            # every request is on its way out at once and a cancel finds nothing left to cancel.
            **({"send_buffer_watermark": 4 << 20, "send_buffer_low_watermark": 1 << 20} if n == 0 else {})})
        q = lt.add_torrent_params(); q.ti = lt.torrent_info(lt.bdecode(blob)); q.trackers = []
        q.save_path = seed; q.flags = lt.torrent_flags.seed_mode
        t = s.add_torrent(q)
        if rate: t.set_upload_limit(rate << 10)
        sessions.append((s, t)); return s, t
    for i in range(a.slow):
        add(a.slow_rate, SLOW + i); peers.append(("127.0.0.1", 20000 + SLOW + i))
    if a.kachok_seed:
        open(f"{work}/bare.torrent", "wb").write(blob)
        os.makedirs(f"{work}/ks"); os.link(f"{seed}/payload.bin", f"{work}/ks/payload.bin")
        c = a.kachok_seed.split()
        kseed = subprocess.Popen([c[0], "download", f"{work}/bare.torrent", "--dir", f"{work}/ks", "--no-dht", "--port", "20000", "--seed", *c[1:]],
            stdout=open(f"{work}/klog", "w"), stderr=subprocess.STDOUT, preexec_fn=os.setsid)
        for _ in range(60):
            if "listening" in open(f"{work}/klog").read() and "complete" in open(f"{work}/klog").read(): break
            time.sleep(0.5)
        fast = None; peers.append(("127.0.0.1", 20000))
    else:
        fast = add(a.fast_rate, 0)
        if not a.slow: peers.append(("127.0.0.1", 20000))
    time.sleep(1.5)
    out = open(f"{work}/log", "w")
    began = time.time()
    proc = subprocess.Popen([a.cli, "download", f"{work}/t.torrent", "--dir", f"{work}/got", "--no-dht", "--port", "19999",
        "--encryption", "plaintext", *a.extra.split()], stdout=out, stderr=out, preexec_fn=os.setsid)
    if a.slow and fast:
        time.sleep(a.late)
        # it comes to us, as a neighbour found by local discovery may
        while not fast[1].get_peer_info() and time.time() - began < 60:    # it may not be listening yet
            fast[1].connect_peer(("127.0.0.1", 19999)); time.sleep(2)
    def acked():      # the kernel's count of what the kachok seed's connection has delivered
        o = subprocess.run("ss -tniH sport = :20000", shell=True, capture_output=True, text=True).stdout
        return sum(int(x) for x in re.findall(r"bytes_acked:(\d+)", o))
    def total(ts): return acked() if ts == [None] else sum(t.status().total_payload_upload for _, t in ts)
    slow = sessions[:a.slow]
    everyone = slow + ([fast] if fast else [])
    while time.time() - began < 60 and not all(t.status().total_payload_upload for _, t in everyone): time.sleep(0.5)
    time.sleep(a.start)       # counted from when every peer has given something
    f0, s0, t0 = total([fast]), total(slow), time.time()
    series, queues, last = [], [], f0
    while time.time() - t0 < a.secs:
        time.sleep(1); n = total([fast]); series.append(round((n - last) / 1048576, 1)); last = n
        pi = fast[1].get_peer_info() if fast else None; queues.append(pi[0].upload_queue_length if pi else None)
    f1, s1, t1 = total([fast]), total(slow), time.time()
    seconds = None
    if a.complete:
        while time.time() - began < 100 and f"{ct.num_pieces()}/{ct.num_pieces()} pieces" not in open(f"{work}/log").read(): time.sleep(0.25)
        seconds = round(time.time() - began, 1); time.sleep(1); f1, s1 = total([fast]), total(slow)
    cpu = None
    for d in os.listdir("/proc"):
        if d.isdigit():
            try:
                if os.getpgid(int(d)) == proc.pid:
                    x = open(f"/proc/{d}/stat").read().rsplit(")", 1)[1].split(); cpu = max(cpu or 0, (int(x[11]) + int(x[12])) / 100)
            except OSError: pass
    st = [len(t.get_peer_info()) for _, t in slow]
    print(json.dumps({"label": a.label, "slow": a.slow, "piece_kib": a.piece, "delay": a.delay, "fast_cap_MiBs": a.fast_rate / 1024,
        "fast_MiBs": round((f1 - f0) / (t1 - t0) / 1048576, 2), "slow_sum_MiBs": round((s1 - s0) / (t1 - t0) / 1048576, 2),
        "slow_connected": sum(1 for x in st if x), "fast_queue": queues, "fast_series": series,
        "delivered_all_MiB": (f1 + s1) >> 20, "size": a.size, "seconds": seconds, "cpu_s": cpu, "alive": proc.poll() is None}))
except BaseException:
    import traceback; traceback.print_exc()
finally:
    if proc and proc.poll() is None:
        os.killpg(proc.pid, signal.SIGKILL); proc.wait()
    if kseed: os.killpg(kseed.pid, signal.SIGKILL); kseed.wait()
    if os.environ.get("KEEPLOG"): print(open(f"{work}/log").read()[-1500:], file=sys.stderr)
    shutil.rmtree(work, ignore_errors=True)
    sys.stdout.flush(); sys.stderr.flush(); os._exit(0)
