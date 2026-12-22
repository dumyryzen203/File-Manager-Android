#!/usr/bin/env python3
"""Buat file pembaruan FileBebas untuk repo GitHub.

Format hemat data (bawaan): APK dikompres gzip tingkat 9, hasilnya
di-encode Base64 lalu dipecah jadi FileBebas.apk.gz.b64.000, .001, ...
Aplikasi >= 1.4.10 menggabungkan bagian-bagian itu, membuka gzip-nya,
lalu memeriksa SHA-256 APK asli sebelum memasang.

Format lama (--legacy): APK langsung di-Base64 tanpa gzip
(FileBebas.apk.b64.NNN), untuk aplikasi <= 1.4.9 yang belum bisa gzip.
Hanya dipakai untuk rilis peralihan 1.4.10.

Patch delta (mulai 1.4.14): tambahkan --old-apk APK_VERSI_LAMA
--old-version-code N. Alat ini membuat patch-<N>-ke-<baru>.patch.gz.b64.NNN
(NDP1, lihat tools/make_patch.py dan DeltaPatch.java), memverifikasi
patch menghasilkan APK baru persis, dan menambahkan field "delta" ke
update.json. Aplikasi versi lama mengabaikan field delta dan tetap
mengunduh utuh (fallback lompat versi). Field delta hanya dipakai
aplikasi yang versionCode-nya persis sama dengan fromVersionCode.

Contoh:
  python3 tools/make-update.py FileBebas.apk 23 1.4.11 "Catatan rilis" --out ../file-manager-android-repo
  python3 tools/make-update.py FileBebas.apk 27 1.4.15 "Catatan" --out ../file-manager-android-repo --old-apk FileBebas-1.4.14.apk --old-version-code 26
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
ap.add_argument("--old-apk", default="", help="APK versi sebelumnya untuk patch delta")
ap.add_argument("--old-version-code", type=int, default=0)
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
if args.old_apk and args.old_version_code:
    import sys
    sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
    import make_patch
    old_apk = pathlib.Path(args.old_apk).read_bytes()
    patch = make_patch.build_patch(old_apk, apk)
    assert make_patch.apply_patch(old_apk, patch) == apk, \
        "patch delta tidak menghasilkan APK baru"
    patch_gz = gzip.compress(patch, compresslevel=9, mtime=0)
    patch_b64 = base64.b64encode(patch_gz)
    patch_parts_count = max(1, (len(patch_b64) + 900_000 - 1) // 900_000)
    patch_size = (len(patch_b64) + patch_parts_count - 1) // patch_parts_count
    patch_size = (patch_size + 3) // 4 * 4
    patch_names = []
    for i in range(patch_parts_count):
        name = f"patch-{args.old_version_code}-ke-{args.version_code}.patch.gz.b64.{i:03d}"
        (out / name).write_bytes(patch_b64[i * patch_size:(i + 1) * patch_size])
        patch_names.append(name)
    joined_patch = b"".join((out / n).read_bytes() for n in patch_names)
    restored_patch = gzip.decompress(base64.b64decode(joined_patch))
    assert restored_patch == patch, "gabungan bagian patch tidak sama"
    assert make_patch.apply_patch(old_apk, restored_patch) == apk
    update["delta"] = {
        "fromVersionCode": args.old_version_code,
        "patchDownloadBytes": len(patch_b64),
        "patchSha256": hashlib.sha256(patch).hexdigest(),
        "patchParts": [
            f"https://raw.githubusercontent.com/dumyryzen203/File-Manager-Android/main/{n}"
            for n in patch_names
        ],
    }
    print(f"Patch delta {args.old_version_code}->{args.version_code}: "
          f"unduhan {len(patch_b64)} byte dalam {patch_parts_count} bagian "
          f"(utuh {len(b64)} byte)")
(out / "update.json").write_text(json.dumps(update, indent=2, ensure_ascii=False) + "\n")
print(f"APK {len(apk)} byte -> unduhan {len(b64)} byte dalam {parts} bagian "
      f"({'legacy' if args.legacy else 'gzip+base64'}), sha256 {update['sha256']}")
