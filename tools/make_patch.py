#!/usr/bin/env python3
"""Generator patch delta FileBebas (format NDP1, lihat DeltaPatch.java).

Membuat patch COPY/INSERT dari APK lama ke APK baru, dikompres gzip
lalu Base64 sebagai berkas teks untuk GitHub. Potongan Base64 selalu
selaras kelipatan 4; aplikasi menggabungkan dulu sebelum decode.

Pakai:
  make_patch.py APK_LAMA APK_BARU PREFIX_KELUARAN
      -> PREFIX_KELUARAN.gz.b64 (atau .gz.b64.000, .001, ... bila besar)
  make_patch.py --full APK_BARU PREFIX_KELUARAN
      -> APK utuh gzip+Base64 (fallback lompat versi)
  make_patch.py --apply APK_LAMA BERKAS_PATCH... -o KELUARAN
      -> terapkan patch (untuk pengujian)

Keluarannya JSON: daftar berkas, downloadBytes, sha256 gabungan teks.
"""
import base64
import gzip
import hashlib
import json
import sys

# Jendela kecil: patch antarversi lebih hemat (format NDP1 tidak berubah,
# aplikasi versi lama tetap bisa menerapkan patch hasil generator ini).
WINDOW = 16
INDEX_STEP = 1
MIN_MATCH = 16
CHUNK_CHARS = 200_000  # kelipatan 4


def varint(v: int) -> bytes:
    out = bytearray()
    while True:
        b = v & 0x7F
        v >>= 7
        if v == 0:
            out.append(b)
            return bytes(out)
        out.append(b | 0x80)


def read_varint(data: bytes, pos: int):
    result = 0
    shift = 0
    while True:
        b = data[pos]
        pos += 1
        result |= (b & 0x7F) << shift
        if not (b & 0x80):
            return result, pos
        shift += 7


def make_ops(old: bytes, new: bytes):
    """Operasi (copy, offset, length) / (insert, start, length)."""
    index = {}
    for i in range(0, max(0, len(old) - WINDOW + 1), INDEX_STEP):
        index.setdefault(hash(old[i:i + WINDOW]), []).append(i)

    ops = []
    insert_start = 0
    i = 0
    while i + WINDOW <= len(new):
        candidates = index.get(hash(new[i:i + WINDOW]), [])
        best_off, best_len, best_back = -1, 0, 0
        for off in candidates:
            # perpanjang ke belakang ke dalam sisipan yang belum terkirim
            back = 0
            while (back < i - insert_start and off - back - 1 >= 0
                   and old[off - back - 1] == new[i - back - 1]):
                back += 1
            length = WINDOW
            while (off + length < len(old) and i + length < len(new)
                   and old[off + length] == new[i + length]):
                length += 1
            total = back + length
            if total > best_len + best_back:
                best_off, best_len, best_back = off, length, back
        if best_off >= 0 and best_len + best_back >= MIN_MATCH:
            start = i - best_back
            if start > insert_start:
                ops.append(("insert", insert_start, start - insert_start))
            ops.append(("copy", best_off - best_back, best_len + best_back))
            i += best_len
            insert_start = i
        else:
            i += 1
    if insert_start < len(new):
        ops.append(("insert", insert_start, len(new) - insert_start))

    # gabung operasi sejenis yang bersambungan
    merged = []
    for op in ops:
        if merged and op[0] == merged[-1][0]:
            prev = merged[-1]
            if op[0] == "insert" and prev[1] + prev[2] == op[1]:
                merged[-1] = ("insert", prev[1], prev[2] + op[2])
                continue
            if op[0] == "copy" and prev[1] + prev[2] == op[1]:
                merged[-1] = ("copy", prev[1], prev[2] + op[2])
                continue
        merged.append(op)
    return merged


def build_patch(old: bytes, new: bytes) -> bytes:
    ops = make_ops(old, new)
    out = bytearray(b"NDP1")
    out += varint(len(old)) + varint(len(new)) + varint(len(ops))
    for kind, start, length in ops:
        if kind == "copy":
            out.append(0)
            out += varint(start) + varint(length)
        else:
            out.append(1)
            out += varint(length)
            out += new[start:start + length]
    return bytes(out)


def apply_patch(old: bytes, patch: bytes) -> bytes:
    assert patch[:4] == b"NDP1", "magic salah"
    pos = 4
    old_size, pos = read_varint(patch, pos)
    new_size, pos = read_varint(patch, pos)
    op_count, pos = read_varint(patch, pos)
    assert old_size == len(old), "patch bukan untuk APK ini"
    out = bytearray()
    for _ in range(op_count):
        kind = patch[pos]
        pos += 1
        if kind == 0:
            offset, pos = read_varint(patch, pos)
            length, pos = read_varint(patch, pos)
            out += old[offset:offset + length]
        elif kind == 1:
            length, pos = read_varint(patch, pos)
            out += patch[pos:pos + length]
            pos += length
        else:
            raise ValueError(f"operasi tidak dikenal {kind}")
    assert len(out) == new_size, "ukuran hasil tidak cocok"
    assert pos == len(patch), "sisa byte di akhir patch"
    return bytes(out)


def write_b64_chunks(payload_gz: bytes, prefix: str):
    text = base64.b64encode(payload_gz).decode("ascii")
    chunks = [text[i:i + CHUNK_CHARS] for i in range(0, len(text), CHUNK_CHARS)] or [""]
    for c in chunks:
        assert len(c) % 4 == 0, "potongan tidak selaras kelipatan 4"
    files = []
    if len(chunks) == 1:
        name = prefix + ".gz.b64"
        with open(name, "w", encoding="ascii") as f:
            f.write(chunks[0])
        files.append(name)
    else:
        for idx, chunk in enumerate(chunks):
            name = f"{prefix}.gz.b64.{idx:03d}"
            with open(name, "w", encoding="ascii") as f:
                f.write(chunk)
            files.append(name)
    return {
        "files": files,
        "downloadBytes": sum(len(c) for c in chunks),
        "sha256": hashlib.sha256(text.encode("ascii")).hexdigest(),
        "gzipBytes": len(payload_gz),
    }


def main(argv):
    if argv and argv[0] == "--apply":
        old = open(argv[1], "rb").read()
        out_path = argv[argv.index("-o") + 1]
        patch_files = argv[2:argv.index("-o")]
        text = "".join(open(p, encoding="ascii").read() for p in patch_files)
        patch = gzip.decompress(base64.b64decode("".join(text.split())))
        result = apply_patch(old, patch)
        with open(out_path, "wb") as f:
            f.write(result)
        print(json.dumps({"applied": out_path, "size": len(result),
                          "sha256": hashlib.sha256(result).hexdigest()}))
        return 0

    if argv and argv[0] == "--full":
        new = open(argv[1], "rb").read()
        info = write_b64_chunks(gzip.compress(new, 9, mtime=0), argv[2])
        info["mode"] = "full"
        info["apkSize"] = len(new)
        print(json.dumps(info))
        return 0

    old = open(argv[0], "rb").read()
    new = open(argv[1], "rb").read()
    patch = build_patch(old, new)
    # buktikan sendiri sebelum menulis
    assert apply_patch(old, patch) == new, "patch tidak menghasilkan APK baru"
    info = write_b64_chunks(gzip.compress(patch, 9, mtime=0), argv[2])
    info.update({"mode": "patch", "oldSize": len(old), "newSize": len(new),
                 "patchRawBytes": len(patch),
                 "newSha256": hashlib.sha256(new).hexdigest()})
    print(json.dumps(info))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
