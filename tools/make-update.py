#!/usr/bin/env python3
"""Buat file pembaruan FileBebas untuk repo GitHub.

Format hemat data (bawaan): APK dikompres gzip tingkat 9, hasilnya
di-encode Base64 lalu dipecah jadi FileBebas.apk.gz.b64.000, .001, ...
Aplikasi >= 1.4.10 menggabungkan bagian-bagian itu, membuka gzip-nya,
lalu memeriksa SHA-256 APK asli sebelum memasang.

Format lama (--legacy): APK langsung di-Base64 tanpa gzip
(FileBebas.apk.b64.NNN), untuk aplikasi <= 1.4.9 yang belum bisa gzip.
Hanya dipakai untuk rilis peralihan 1.4.10.

Contoh:
  python3 tools/make-update.py FileBebas.apk 23 1.4.11 "Catatan rilis" --out ../file-manager-android-repo
"""
import argparse, base64, gzip, hashlib, json, pathlib

ap = argparse.ArgumentParser()
ap.add_argument("apk")
ap.add_argument("version_code", type=int)
ap.add_argument("version_name")
ap.add_argument("notes")
ap.add_argument("--out", default=".")
ap.add_argument("--legacy", action="store_true")
ap.add_argument("--parts", type=int, default=0, help="jumlah bagian (0 = otomatis ~0,9 MB/bagian)")
args = ap.parse_args()

apk = pathlib.Path(args.apk).read_bytes()
payload = apk if args.legacy else gzip.compress(apk, compresslevel=9, mtime=0)
b64 = base64.b64encode(payload)
parts = args.parts or max(1, (len(b64) + 900_000 - 1) // 900_000)
size = (len(b64) + parts - 1) // parts
# Ukuran bagian harus kelipatan 4 agar tiap bagian utuh sebagai Base64
# (decoder Android menolak bagian yang terpotong di tengah kelompok
# 4 karakter: "bad base-64").
size = (size + 3) // 4 * 4
out = pathlib.Path(args.out)
out.mkdir(parents=True, exist_ok=True)
stem = "FileBebas.apk.b64" if args.legacy else "FileBebas.apk.gz.b64"
names = []
for i in range(parts):
    name = f"{stem}.{i:03d}"
    (out / name).write_bytes(b64[i * size:(i + 1) * size])
    names.append(name)
# Verifikasi bolak-balik sebelum menulis update.json
joined = b"".join((out / n).read_bytes() for n in names)
decoded = base64.b64decode(joined)
restored = decoded if args.legacy else gzip.decompress(decoded)
assert restored == apk, "hasil gabungan tidak sama dengan APK asli"
update = {
    "versionCode": args.version_code,
    "versionName": args.version_name,
    "encoding": "base64" if args.legacy else "gzip+base64",
    "downloadBytes": len(b64),
    "apkParts": [
        f"https://raw.githubusercontent.com/dumyryzen203/File-Manager-Android/main/{n}"
        for n in names
    ],
    "sha256": hashlib.sha256(apk).hexdigest(),
    "notes": args.notes,
}
(out / "update.json").write_text(json.dumps(update, indent=2, ensure_ascii=False) + "\n")
print(f"APK {len(apk)} byte -> unduhan {len(b64)} byte dalam {parts} bagian "
      f"({'legacy' if args.legacy else 'gzip+base64'}), sha256 {update['sha256']}")
