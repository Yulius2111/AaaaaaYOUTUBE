#!/usr/bin/env python3
"""Ambil hasil build mlkit-pack -> bahan untuk patch (dex, .so, daftar service manifest).
Dijalankan dari folder proyek utama. Env AAPT2 = path aapt2."""
import glob, os, re, subprocess, sys, zipfile

apk = "mlkit-pack/app/build/outputs/apk/release/app-release-unsigned.apk"
raw = "patches/src/main/resources/youtube/learnmode/raw"
frag = "patches/src/main/resources/youtube/learnmode/mlkit"
os.makedirs(raw, exist_ok=True)
os.makedirs(frag, exist_ok=True)

z = zipfile.ZipFile(apk)
dex = sorted(n for n in z.namelist() if re.fullmatch(r"classes\d*\.dex", n))
so = sorted(n for n in z.namelist() if n.startswith("lib/arm64-v8a/") and n.endswith(".so"))
if not dex:
    sys.exit("tidak ada dex di apk pack")

with zipfile.ZipFile(raw + "/morphe_ml_pack.jar", "w", zipfile.ZIP_STORED) as o:
    for n in dex:
        o.writestr(n, z.read(n))
with zipfile.ZipFile(raw + "/morphe_ml_libs.zip", "w", zipfile.ZIP_STORED) as o:
    for n in so:
        o.writestr(os.path.basename(n), z.read(n))
print("dex:", dex)
print("so :", so)

# Daftar service (dan meta-data-nya) dari manifest gabungan.
aapt2 = os.environ.get("AAPT2", "aapt2")
out = subprocess.run([aapt2, "dump", "xmltree", "--file", "AndroidManifest.xml", apk],
                     capture_output=True, text=True, check=True).stdout
lines = out.splitlines()
res = []
cur = None
meta = None
comps = []
for ln in lines:
    m = re.match(r"^(\s*)E: (\S+)", ln)
    if m:
        ind = len(m.group(1))
        tag = m.group(2)
        if tag in ("service", "provider", "receiver", "activity", "uses-permission"):
            cur = {"tag": tag, "ind": ind, "name": None, "exported": None, "meta": []}
            comps.append(cur)
            meta = None
        elif tag == "meta-data" and cur is not None and ind > cur["ind"]:
            meta = {"name": None, "value": None}
            cur["meta"].append(meta)
        elif cur is not None and ind <= cur["ind"]:
            cur = None
            meta = None
        continue
    a = re.match(r'^\s*A: (?:\S*:)?([\w-]+)\([^)]*\)="([^"]*)"', ln)
    if a and cur is not None:
        k, v = a.group(1), a.group(2)
        target = meta if (cur["meta"] and meta is not None and cur["meta"][-1] is meta) else cur
        if k == "name" and target.get("name") is None:
            target["name"] = v
        elif k == "value" and target is meta:
            meta["value"] = v
        elif k == "exported" and target is cur:
            cur["exported"] = v

print("Komponen manifest pack:")
for c in comps:
    print(" ", c["tag"], c["name"], c["exported"], [(m["name"], m["value"]) for m in c["meta"]])

with open(frag + "/manifest-services.txt", "w") as f:
    # Izin bawaan library ML Kit (mis. DOWNLOAD_WITHOUT_NOTIFICATION) ikut dibawa ke manifest YouTube.
    for c in comps:
        if c["tag"] == "uses-permission" and c["name"] and c["name"].startswith("android."):
            f.write("P %s\n" % c["name"])
    for c in comps:
        if c["tag"] != "service" or not c["name"]:
            continue
        f.write("S %s\n" % c["name"])
        for m in c["meta"]:
            if m["name"] and m["value"] is not None:
                f.write("M %s %s\n" % (m["name"], m["value"]))
print(open(frag + "/manifest-services.txt").read())
