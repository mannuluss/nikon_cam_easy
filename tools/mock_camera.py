#!/usr/bin/env python3
"""Tiny PTP/IP camera simulator (Nikon D5600-ish) for testing the NikonCamEasy client.

    python3 tools/mock_camera.py [--host 0.0.0.0] [--port 15740]
        [--access-denied] [--drop-after BYTES] [--new-photo-every SECONDS]
"""
import argparse
import socket
import struct
import threading
import time
import uuid

# Packet types
INIT_CMD_REQ, INIT_CMD_ACK, INIT_EVT_REQ, INIT_EVT_ACK, INIT_FAIL = 1, 2, 3, 4, 5
OP_REQ, OP_RESP, EVENT, START_DATA, DATA, CANCEL, END_DATA, PROBE_REQ, PROBE_RESP = 6, 7, 8, 9, 10, 11, 12, 13, 14

OK, GENERAL_ERROR, SESSION_NOT_OPEN, NOT_SUPPORTED, INVALID_HANDLE, ACCESS_DENIED = 0x2001, 0x2002, 0x2003, 0x2005, 0x2009, 0x200F
INVALID_PROP = 0x200A

STORAGE = 0x00010001
FOLDER_HANDLE = 0x10
DCIM_HANDLE = 0x11004000

# Smallest-ish valid JPEG (1x1 white pixel)
TINY_JPEG = bytes.fromhex(
    "ffd8ffe000104a46494600010100000100010000ffdb004300080606070605080707070909080a0c140d0c0b0b0c1912130f141d1a1f1e1d1a1c1c20242e2720"
    "222c231c1c2837292c30313434341f27393d38323c2e333432ffc0000b080001000101011100ffc4001f0000010501010101010100000000000000000102030405"
    "060708090a0bffc400b5100002010303020403050504040000017d01020300041105122131410613516107227114328191a1082342b1c11552d1f02433627282"
    "090a161718191a25262728292a3435363738393a434445464748494a535455565758595a636465666768696a737475767778797a838485868788898a92939495"
    "969798999aa2a3a4a5a6a7a8a9aab2b3b4b5b6b7b8b9bac2c3c4c5c6c7c8c9cad2d3d4d5d6d7d8d9dae1e2e3e4e5e6e7e8e9eaf1f2f3f4f5f6f7f8f9faffda0008"
    "010100003f00fbd3ffd9"
)

ARGS = None
LOCK = threading.Lock()
OBJECTS = {}  # handle -> dict
SESSIONS = {}  # conn_number -> {"cmd": sock, "evt": sock}
NEXT_CONN = [1]


def log(msg):
    print(time.strftime("%H:%M:%S"), msg, flush=True)


def ptp_str(s):
    if not s:
        return b"\x00"
    data = (s + "\x00").encode("utf-16-le")
    return bytes([len(s) + 1]) + data


def u16arr(vals):
    return struct.pack("<I", len(vals)) + b"".join(struct.pack("<H", v) for v in vals)


def u32arr(vals):
    return struct.pack("<I", len(vals)) + b"".join(struct.pack("<I", v) for v in vals)


def packet(ptype, payload=b""):
    return struct.pack("<II", 8 + len(payload), ptype) + payload


def recv_exact(sock, n):
    buf = bytearray()
    while len(buf) < n:
        chunk = sock.recv(n - len(buf))
        if not chunk:
            raise ConnectionError("cliente cerró")
        buf += chunk
    return bytes(buf)


def recv_packet(sock):
    length, ptype = struct.unpack("<II", recv_exact(sock, 8))
    return ptype, recv_exact(sock, length - 8)


def add_object(handle, name, size, date, fmt):
    OBJECTS[handle] = dict(handle=handle, name=name, size=size, date=date, fmt=fmt, parent=FOLDER_HANDLE)


def init_objects(extra=0):
    # Like the real D5600: only DCIM at the root, photos in DCIM/100D5600/.
    OBJECTS[DCIM_HANDLE] = dict(handle=DCIM_HANDLE, name="DCIM", size=0, date="20261201T090000", fmt=0x3001, parent=0)
    OBJECTS[FOLDER_HANDLE] = dict(handle=FOLDER_HANDLE, name="100D5600", size=0, date="20261201T090000", fmt=0x3001, parent=DCIM_HANDLE)
    h = 0x100
    for i in range(5):
        add_object(h, "DSC_%04d.JPG" % (1001 + i), 3_000_000 + i * 12345, "20261220T10%02d00" % i, 0x3801)
        h += 1
    add_object(h, "DSC_1006.NEF", 25_000_000, "20261220T110000", 0x3000); h += 1
    add_object(h, "DSC_1007.MOV", 40_000_000, "20261220T120000", 0x300D); h += 1
    # --extra N: older photos spread over extra DCF folders 101D5600.. (like a full card)
    for i in range(extra):
        folder = 0x20 + i // 999
        if folder not in OBJECTS:
            OBJECTS[folder] = dict(handle=folder, name="%dD5600" % (101 + folder - 0x20), size=0,
                                   date="20260101T000000", fmt=0x3001, parent=DCIM_HANDLE)
        OBJECTS[0x10000 + i] = dict(handle=0x10000 + i, name="DSC_%04d.JPG" % (i % 9999), size=2_000_000,
                                    date="20260101T%06d" % (i % 240000), fmt=0x3801, parent=folder)


def device_info():
    ops = list(range(0x1001, 0x100B)) + [0x101B, 0x1014, 0x1015, 0x9010, 0x90C4]
    events = [0x4002, 0x4003, 0x400A, 0x400C]
    props = [0x5001]
    return (struct.pack("<HIH", 100, 0x0A, 100) + ptp_str("microsoft.com: 1.0") + struct.pack("<H", 0)
            + u16arr(ops) + u16arr(events) + u16arr(props) + u16arr([]) + u16arr([0x3801, 0x3000])
            + ptp_str("Nikon Corporation") + ptp_str("D5600") + ptp_str("V1.02") + ptp_str("000000123456"))


def object_info(o):
    thumb = len(TINY_JPEG) if o["fmt"] != 0x3001 else 0
    return (struct.pack("<IHHIHI", STORAGE, o["fmt"], 0, o["size"], 0x3801 if thumb else 0, thumb)
            + struct.pack("<IIIII", 160, 120, 6000, 4000, 24)
            + struct.pack("<IHII", o["parent"], 1 if o["fmt"] == 0x3001 else 0, 0, 0)
            + ptp_str(o["name"]) + ptp_str(o["date"]) + ptp_str(o["date"]) + ptp_str(""))


def header(handle):
    """Fake file header carrying an XMP rating (0-5 by handle) like Nikon's embedded XMP packet."""
    return ('<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:Description xmp:Rating="%d"/></x:xmpmeta>'
            % (handle % 6)).encode()


def content(handle, offset, length):
    """Deterministic synthetic bytes: byte i = (i*31 + handle) & 0xFF, with an XMP header at offset 4096."""
    base = bytes(((i * 31 + handle) & 0xFF) for i in range(256))
    start = offset % 256
    rep = bytearray((base[start:] + base * ((length // 256) + 2))[:length])
    h = header(handle)
    lo, hi = max(offset, 4096), min(offset + length, 4096 + len(h))
    if lo < hi:
        rep[lo - offset:hi - offset] = h[lo - 4096:hi - 4096]
    return bytes(rep)


class Dropped(Exception):
    pass


def send_data(sock, tid, total, chunks, sent_counter):
    """chunks: iterable of bytes. Sends StartData, Data..., EndData."""
    sock.sendall(packet(START_DATA, struct.pack("<IQ", tid, total)))
    parts = list(chunks) if total < 1_000_000 else None
    if parts is not None:
        payload = b"".join(parts)
        sock.sendall(packet(END_DATA, struct.pack("<I", tid) + payload))
        return
    # Large: one Data packet header for all but last 0 bytes, streamed in pieces.
    sock.sendall(struct.pack("<II", 8 + 4 + total, DATA) + struct.pack("<I", tid))
    for c in chunks:
        if ARGS.drop_after is not None and sent_counter[0] + len(c) > ARGS.drop_after:
            cut = max(0, ARGS.drop_after - sent_counter[0])
            sock.sendall(c[:cut])
            raise Dropped()
        sock.sendall(c)
        sent_counter[0] += len(c)
    sock.sendall(packet(END_DATA, struct.pack("<I", tid)))


def gen_content(handle, offset, length, piece=256 * 1024):
    pos = 0
    while pos < length:
        n = min(piece, length - pos)
        yield content(handle, offset + pos, n)
        pos += n


def respond(sock, code, tid, *params):
    sock.sendall(packet(OP_RESP, struct.pack("<HI", code, tid) + b"".join(struct.pack("<I", p) for p in params)))


def handle_cmd(sock, conn):
    session = None
    sent = [0]
    while True:
        ptype, body = recv_packet(sock)
        if ptype == PROBE_REQ:
            sock.sendall(packet(PROBE_RESP)); continue
        if ptype == PROBE_RESP:
            continue
        if ptype != OP_REQ:
            log(f"[cmd {conn}] paquete tipo {ptype} ignorado"); continue
        phase, op, tid = struct.unpack("<IHI", body[:10])
        params = [struct.unpack("<I", body[10 + i * 4:14 + i * 4])[0] for i in range((len(body) - 10) // 4)]
        log(f"[cmd {conn}] op=0x{op:04X} tid={tid} params={[hex(p) for p in params]}")

        def data(payload):
            send_data(sock, tid, len(payload), [payload], sent)

        with LOCK:
            objs = dict(OBJECTS)
        if op == 0x1001:
            data(device_info()); respond(sock, OK, tid)
        elif op == 0x1002:
            if session is not None:
                respond(sock, 0x201E, tid)
            else:
                session = params[0] if params else 1; respond(sock, OK, tid)
        elif session is None:
            respond(sock, SESSION_NOT_OPEN, tid)
        elif op == 0x1003:
            respond(sock, OK, tid); session = None
        elif op == 0x1004:
            data(u32arr([STORAGE])); respond(sock, OK, tid)
        elif op == 0x1007:
            sid = params[0] if params else 0xFFFFFFFF
            if sid not in (STORAGE, 0xFFFFFFFF):
                respond(sock, 0x2008, tid)
            else:
                # PTP: parent 0 = all objects, 0xFFFFFFFF = root only, else children of that folder.
                parent = params[2] if len(params) > 2 else 0
                if parent == 0:
                    hs = sorted(objs)
                else:
                    want = 0 if parent == 0xFFFFFFFF else parent
                    hs = sorted(h for h, o in objs.items() if o["parent"] == want)
                data(u32arr(hs)); respond(sock, OK, tid)
        elif op == 0x1008:
            o = objs.get(params[0] if params else -1)
            if not o:
                respond(sock, INVALID_HANDLE, tid)
            else:
                data(object_info(o)); respond(sock, OK, tid)
        elif op in (0x100A, 0x90C4):  # GetThumb / Nikon GetLargeThumb
            o = objs.get(params[0] if params else -1)
            if not o or o["fmt"] == 0x3001:
                respond(sock, INVALID_HANDLE, tid)
            else:
                data(TINY_JPEG); respond(sock, OK, tid)
        elif op in (0x1009, 0x101B):
            o = objs.get(params[0] if params else -1)
            if not o or o["fmt"] == 0x3001:
                respond(sock, INVALID_HANDLE, tid); continue
            if ARGS.access_denied:
                respond(sock, ACCESS_DENIED, tid); continue
            if op == 0x1009:
                off, n = 0, o["size"]
            else:
                off = params[1]
                n = max(0, min(params[2], o["size"] - off))
            send_data(sock, tid, n, gen_content(o["handle"], off, n), sent)
            if op == 0x101B:
                respond(sock, OK, tid, n)
            else:
                respond(sock, OK, tid)
        elif op == 0x1015:
            if params and params[0] == 0x5001:
                data(bytes([80])); respond(sock, OK, tid)
            else:
                respond(sock, INVALID_PROP, tid)
        else:
            respond(sock, NOT_SUPPORTED, tid)


def send_event(code, *params):
    with LOCK:
        socks = [s["evt"] for s in SESSIONS.values() if s.get("evt")]
    for s in socks:
        try:
            s.sendall(packet(EVENT, struct.pack("<HI", code, 0xFFFFFFFF) + b"".join(struct.pack("<I", p) for p in params)))
        except OSError:
            pass


def new_photo_loop(interval):
    n = 2000
    while True:
        time.sleep(interval)
        with LOCK:
            h = max(OBJECTS) + 1
            n += 1
            add_object(h, "DSC_%04d.JPG" % n, 2_500_000, time.strftime("%Y%m%dT%H%M%S"), 0x3801)
        log(f"Nueva foto simulada handle=0x{h:X} → ObjectAdded")
        send_event(0x4002, h)


def client_thread(sock, addr):
    conn = None
    kind = "?"
    try:
        ptype, body = recv_packet(sock)
        if ptype == INIT_CMD_REQ:
            kind = "cmd"
            name = body[16:-4].decode("utf-16-le", "replace").rstrip("\x00")
            with LOCK:
                conn = NEXT_CONN[0]; NEXT_CONN[0] += 1
                SESSIONS[conn] = {"cmd": sock}
            log(f"InitCommandRequest de {addr[0]} nombre='{name}' → conexión {conn}")
            sock.sendall(packet(INIT_CMD_ACK, struct.pack("<I", conn) + uuid.uuid4().bytes + ("D5600\x00").encode("utf-16-le") + struct.pack("<I", 0x00010000)))
            handle_cmd(sock, conn)
        elif ptype == INIT_EVT_REQ:
            kind = "evt"
            conn = struct.unpack("<I", body[:4])[0]
            with LOCK:
                ok = conn in SESSIONS
                if ok:
                    SESSIONS[conn]["evt"] = sock
            if not ok:
                log(f"InitEventRequest conexión {conn} desconocida → InitFail")
                sock.sendall(packet(INIT_FAIL, struct.pack("<I", 1))); return
            log(f"InitEventRequest conexión {conn} → Ack")
            sock.sendall(packet(INIT_EVT_ACK))
            while True:
                ptype, _ = recv_packet(sock)
                if ptype == PROBE_REQ:
                    sock.sendall(packet(PROBE_RESP))
        else:
            sock.sendall(packet(INIT_FAIL, struct.pack("<I", 1)))
    except Dropped:
        log(f"[{kind} {conn}] --drop-after alcanzado: corto la conexión")
    except (ConnectionError, OSError) as e:
        log(f"[{kind} {conn}] desconectado: {e}")
    finally:
        try:
            sock.shutdown(socket.SHUT_RDWR)
        except OSError:
            pass
        sock.close()
        if conn is not None and kind == "cmd":
            with LOCK:
                s = SESSIONS.pop(conn, {})
            evt = s.get("evt")
            if evt:
                try:
                    evt.shutdown(socket.SHUT_RDWR); evt.close()
                except OSError:
                    pass


def main():
    global ARGS
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--host", default="0.0.0.0")
    ap.add_argument("--port", type=int, default=15740)
    ap.add_argument("--access-denied", action="store_true", help="GetObject/GetPartialObject → 0x200F")
    ap.add_argument("--drop-after", type=int, default=None, metavar="BYTES", help="cortar socket tras BYTES de datos de archivo")
    ap.add_argument("--extra", type=int, default=0, metavar="N", help="añadir N fotos viejas (simular tarjeta llena)")
    ap.add_argument("--new-photo-every", type=float, default=None, metavar="SECONDS")
    ARGS = ap.parse_args()
    init_objects(ARGS.extra)
    srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    srv.bind((ARGS.host, ARGS.port))
    srv.listen(8)
    log(f"Mock D5600 escuchando en {ARGS.host}:{ARGS.port} ({len(OBJECTS)} objetos)")
    if ARGS.new_photo_every:
        threading.Thread(target=new_photo_loop, args=(ARGS.new_photo_every,), daemon=True).start()
    try:
        while True:
            s, addr = srv.accept()
            s.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
            threading.Thread(target=client_thread, args=(s, addr), daemon=True).start()
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
