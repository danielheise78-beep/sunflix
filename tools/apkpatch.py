#!/usr/bin/env python3
"""
Sunflix-Patch: baut aus alter + neuer APK eine kleine Differenzdatei.
Unveränderte Dateien in der APK werden aus der installierten alten APK kopiert,
nur Geändertes steckt im Patch. Das Ergebnis ist Byte für Byte die neue APK
(geprüft per SHA-256), daher bleibt die Signatur gültig.

  apkpatch.py make  alt.apk neu.apk patch.sfxp
  apkpatch.py apply alt.apk patch.sfxp ergebnis.apk
"""
import gzip, hashlib, struct, sys

MAGIC = b"SFXPATCH1"

def entries(data):
    """Zentrales Verzeichnis lesen → {name: (local_off, method, crc, csize)}"""
    eocd = data.rfind(b"PK\x05\x06")
    if eocd < 0: raise SystemExit("keine ZIP-Datei")
    count = struct.unpack_from("<H", data, eocd + 10)[0]
    cd_off = struct.unpack_from("<I", data, eocd + 16)[0]
    out, p = {}, cd_off
    for _ in range(count):
        if data[p:p+4] != b"PK\x01\x02": break
        method, = struct.unpack_from("<H", data, p + 10)
        crc, csize = struct.unpack_from("<II", data, p + 16)
        nlen, xlen, clen = struct.unpack_from("<HHH", data, p + 28)
        loff, = struct.unpack_from("<I", data, p + 42)
        name = data[p+46:p+46+nlen]
        out[name] = (loff, method, crc, csize)
        p += 46 + nlen + xlen + clen
    return out

def data_start(data, loff):
    nlen, xlen = struct.unpack_from("<HH", data, loff + 26)
    return loff + 30 + nlen + xlen

def make(old, new):
    oe, ne = entries(old), entries(new)
    ops, cur = [], 0
    def lit(a, b):
        if b > a: ops.append(("L", a, b))
    for name, (loff, method, crc, csize) in sorted(ne.items(), key=lambda kv: kv[1][0]):
        ds = data_start(new, loff)
        o = oe.get(name)
        if o and o[1] == method and o[2] == crc and o[3] == csize and csize > 256:
            ods = data_start(old, o[0])
            if old[ods:ods+csize] == new[ds:ds+csize]:
                lit(cur, ds)
                ops.append(("C", ods, csize))
                cur = ds + csize
    lit(cur, len(new))
    buf = bytearray(MAGIC)
    buf += hashlib.sha256(old).digest() + hashlib.sha256(new).digest() + struct.pack(">Q", len(new))
    for op in ops:
        if op[0] == "C":
            buf += b"C" + struct.pack(">QQ", op[1], op[2])
        else:
            a, b = op[1], op[2]
            buf += b"L" + struct.pack(">Q", b - a) + new[a:b]
    buf += b"E"
    return gzip.compress(bytes(buf), 9)

def apply(old, patch):
    p = gzip.decompress(patch)
    assert p[:9] == MAGIC
    want = p[41:73]
    i, out = 81, bytearray()
    while True:
        t = p[i:i+1]; i += 1
        if t == b"E": break
        if t == b"C":
            off, ln = struct.unpack_from(">QQ", p, i); i += 16
            out += old[off:off+ln]
        else:
            ln, = struct.unpack_from(">Q", p, i); i += 8
            out += p[i:i+ln]; i += ln
    if hashlib.sha256(out).digest() != want: raise SystemExit("Prüfsumme falsch")
    return bytes(out)

if __name__ == "__main__":
    cmd = sys.argv[1]
    if cmd == "make":
        old = open(sys.argv[2], "rb").read(); new = open(sys.argv[3], "rb").read()
        patch = make(old, new)
        assert apply(old, patch) == new
        if len(patch) > 0.7 * len(new):
            print(f"Patch lohnt nicht ({len(patch)/1e6:.1f} MB) – übersprungen"); sys.exit(0)
        open(sys.argv[4], "wb").write(patch)
        print(f"Patch {len(patch)/1e6:.1f} MB statt {len(new)/1e6:.1f} MB")
    elif cmd == "apply":
        open(sys.argv[4], "wb").write(apply(open(sys.argv[2], "rb").read(), open(sys.argv[3], "rb").read()))
