"""Minimal Source RCON client, just enough to drive a Paper server for testing.

Reads connection details from the environment so the test scripts stay portable:
    PINTLAND_RCON_HOST     (default 127.0.0.1)
    PINTLAND_RCON_PORT     (default 25585)
    PINTLAND_RCON_PASSWORD (default pintlandtest)
"""
import os
import re
import socket
import struct
import sys
import time

HOST = os.environ.get("PINTLAND_RCON_HOST", "127.0.0.1")
PORT = int(os.environ.get("PINTLAND_RCON_PORT", "25585"))
PASSWORD = os.environ.get("PINTLAND_RCON_PASSWORD", "pintlandtest")

SERVERDATA_AUTH = 3
SERVERDATA_EXECCOMMAND = 2


class Rcon:
    def __init__(self, host=HOST, port=PORT, password=PASSWORD, timeout=15):
        self.sock = socket.create_connection((host, port), timeout=timeout)
        self.sock.settimeout(timeout)
        self._id = 0
        self._send(SERVERDATA_AUTH, password)
        rid, _, _ = self._recv()
        if rid == -1:
            raise RuntimeError("RCON auth failed -- check rcon.password in server.properties")

    def _send(self, kind, body):
        self._id += 1
        payload = struct.pack("<ii", self._id, kind) + body.encode("utf8") + b"\x00\x00"
        self.sock.sendall(struct.pack("<i", len(payload)) + payload)
        return self._id

    def _read_exact(self, n):
        buf = b""
        while len(buf) < n:
            chunk = self.sock.recv(n - len(buf))
            if not chunk:
                raise RuntimeError("connection closed by server")
            buf += chunk
        return buf

    def _recv(self):
        (length,) = struct.unpack("<i", self._read_exact(4))
        data = self._read_exact(length)
        rid, kind = struct.unpack("<ii", data[:8])
        return rid, kind, data[8:-2].decode("utf8", "replace")

    def cmd(self, command):
        self._send(SERVERDATA_EXECCOMMAND, command)
        _, _, body = self._recv()
        return body.strip()

    def close(self):
        try:
            self.sock.close()
        except OSError:
            pass


def connect_with_retry(attempts=40, delay=2.0):
    """Waits for the server to finish starting up."""
    last = None
    for _ in range(attempts):
        try:
            return Rcon()
        except (OSError, RuntimeError) as exc:
            last = exc
            time.sleep(delay)
    raise SystemExit(f"could not reach RCON on {HOST}:{PORT}: {last}")


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    r = connect_with_retry()
    for c in sys.argv[1:]:
        print(f"> {c}")
        print(re.sub("§.", "", r.cmd(c)))
    r.close()
