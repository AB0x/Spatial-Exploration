"""A pretend rtl_tcp receiver: three FM stations around whatever frequency is asked for. For testing without hardware."""
import math, socket, struct, threading, time
FS = 960000; N = FS // 4
def build(centre):
    out = bytearray(2 * N); ph = [0.0] * 3
    st = [(98.0e6, 0.45, 400), (97.8e6, 0.12, 800), (98.24e6, 0.07, 1200)]
    for k in range(N):
        i = q = 0.0
        for j, (f, a, tone) in enumerate(st):
            ph[j] += 2 * math.pi * ((f - centre) + 48000 * math.sin(2 * math.pi * tone * k / FS)) / FS
            i += a * math.cos(ph[j]); q += a * math.sin(ph[j])
        r = (k * 1103515245 + 12345) >> 8 & 7
        out[2 * k] = max(0, min(255, int(127.4 + 128 * i + r - 3))); out[2 * k + 1] = max(0, min(255, int(127.4 + 128 * q - r + 4)))
    return bytes(out)
s = socket.socket(); s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1); s.bind(("0.0.0.0", 1234)); s.listen(2); print("listening", flush=True)
while True:
    c, who = s.accept(); print("client", who, flush=True); c.sendall(b"RTL0" + struct.pack(">II", 5, 29)); state = {"f": 0, "buf": bytes([127]) * (2 * N)}
    def hear():
        d = b""
        while True:
            try: x = c.recv(64)
            except OSError: return
            if not x: return
            d += x
            while len(d) >= 5:
                op, v = struct.unpack(">BI", d[:5]); d = d[5:]; print("command", op, v, flush=True)
                if op == 1: state["buf"] = build(v)
    threading.Thread(target=hear, daemon=True).start()
    try:
        t = time.time()
        while True:
            b = state["buf"]
            for k in range(0, len(b), 76800): c.sendall(b[k:k + 76800])
            t += N / FS; time.sleep(max(0, t - time.time()))
    except OSError as e: print("gone", e, flush=True)
