#!/usr/bin/env python3
"""
Windows-Patch für Sunflix: nur geänderte Dateien des Programmordners.
  winpatch.py manifest <Programmordner> <manifest.json>
  winpatch.py zip <Programmordner> <altes-manifest.json> <patch.zip>
"""
import hashlib, json, os, sys, zipfile

def manifest(root):
    out = {}
    for d, _, files in os.walk(root):
        for f in files:
            p = os.path.join(d, f)
            rel = os.path.relpath(p, root).replace(os.sep, "/")
            h = hashlib.sha256()
            with open(p, "rb") as fh:
                for chunk in iter(lambda: fh.read(1 << 20), b""): h.update(chunk)
            out[rel] = h.hexdigest()
    return out

if __name__ == "__main__":
    cmd, root = sys.argv[1], sys.argv[2]
    if cmd == "manifest":
        json.dump(manifest(root), open(sys.argv[3], "w"), indent=0)
    elif cmd == "zip":
        new = manifest(root)
        old = json.load(open(sys.argv[3]))
        changed = [p for p, h in new.items() if old.get(p) != h]
        deleted = [p for p in old if p not in new]
        size = sum(os.path.getsize(os.path.join(root, p)) for p in changed)
        total = sum(os.path.getsize(os.path.join(root, p)) for p in new)
        if size > 0.6 * total:
            print("Patch lohnt nicht – übersprungen"); sys.exit(0)
        with zipfile.ZipFile(sys.argv[4], "w", zipfile.ZIP_DEFLATED) as z:
            for p in changed: z.write(os.path.join(root, p), p)
            z.writestr("_delete.txt", "\r\n".join(p.replace("/", "\\") for p in deleted))
        print(f"{len(changed)} Dateien, {os.path.getsize(sys.argv[4])/1e6:.1f} MB, {len(deleted)} gelöscht")
