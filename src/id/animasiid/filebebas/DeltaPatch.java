package id.animasiid.filebebas;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Patch delta biner sederhana buatan sendiri (tanpa dependensi Android,
 * bisa diuji di desktop). Generatornya ada di tools/make_patch.py dan
 * menghasilkan format yang persis sama. Format ini sama dengan
 * yang dipakai Ninja Desa (NDP1).
 *
 * Format (semua bilangan varint LEB128 tak bertanda):
 *   magic "NDP1"
 *   varint ukuran APK lama
 *   varint ukuran APK baru
 *   varint jumlah operasi
 *   operasi*:
 *     0x00 COPY   : varint offsetDiApkLama, varint panjang
 *     0x01 INSERT : varint panjang, byte literal sebanyak panjang
 *
 * Seluruh patch kemudian dikompres gzip dan di-Base64 untuk disimpan
 * sebagai berkas teks di GitHub. Penerapan patch selalu diverifikasi
 * SHA-256 hasil akhirnya oleh pemanggil; kelas ini juga menolak patch
 * yang rusak/berlebihan secara aman (IllegalArgumentException).
 */
public final class DeltaPatch {
    public static final int MAX_APK_BYTES = 64 * 1024 * 1024;
    public static final int MAX_OPS = 1_000_000;

    private DeltaPatch() {}

    public static final class Op {
        public final boolean copy;
        public final int offset;      // hanya untuk COPY
        public final byte[] literal;  // hanya untuk INSERT
        public final int length;

        private Op(boolean copy, int offset, byte[] literal, int length) {
            this.copy = copy;
            this.offset = offset;
            this.literal = literal;
            this.length = length;
        }

        public static Op copy(int offset, int length) {
            return new Op(true, offset, null, length);
        }

        public static Op insert(byte[] data, int off, int length) {
            byte[] lit = new byte[length];
            System.arraycopy(data, off, lit, 0, length);
            return new Op(false, 0, lit, length);
        }
    }

    /** Penulis varint, dipakai generator Java untuk pengujian. */
    public static void writeVarint(ByteArrayOutputStream out, long v) {
        if (v < 0) throw new IllegalArgumentException("varint negatif");
        while (true) {
            int b = (int) (v & 0x7F);
            v >>>= 7;
            if (v == 0) {
                out.write(b);
                return;
            }
            out.write(b | 0x80);
        }
    }

    /** Susun patch dari daftar operasi (dipakai pengujian; rilis memakai Python). */
    public static byte[] build(int oldSize, int newSize, List<Op> ops) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write('N'); out.write('D'); out.write('P'); out.write('1');
        writeVarint(out, oldSize);
        writeVarint(out, newSize);
        writeVarint(out, ops.size());
        for (Op op : ops) {
            if (op.copy) {
                out.write(0);
                writeVarint(out, op.offset);
                writeVarint(out, op.length);
            } else {
                out.write(1);
                writeVarint(out, op.length);
                out.write(op.literal, 0, op.literal.length);
            }
        }
        return out.toByteArray();
    }

    private static final class Reader {
        final byte[] data;
        int pos;

        Reader(byte[] data) { this.data = data; }

        int readByte() {
            if (pos >= data.length) throw new IllegalArgumentException("patch terpotong");
            return data[pos++] & 0xFF;
        }

        long readVarint() {
            long result = 0;
            int shift = 0;
            while (true) {
                if (shift > 63) throw new IllegalArgumentException("varint terlalu panjang");
                int b = readByte();
                result |= (long) (b & 0x7F) << shift;
                if ((b & 0x80) == 0) return result;
                shift += 7;
                if (shift >= 64) throw new IllegalArgumentException("varint terlalu panjang");
            }
        }

        int readSize(String what) {
            long v = readVarint();
            if (v < 0 || v > MAX_APK_BYTES)
                throw new IllegalArgumentException(what + " di luar batas wajar");
            return (int) v;
        }
    }

    /**
     * Terapkan patch ke APK lama. Mengembalikan APK baru persis byte-nya.
     * Melempar IllegalArgumentException untuk patch rusak/tidak cocok.
     */
    public static byte[] apply(byte[] oldApk, byte[] patch) {
        if (oldApk == null || patch == null) throw new IllegalArgumentException("data kosong");
        if (oldApk.length > MAX_APK_BYTES) throw new IllegalArgumentException("APK lama terlalu besar");
        Reader r = new Reader(patch);
        if (r.readByte() != 'N' || r.readByte() != 'D' || r.readByte() != 'P' || r.readByte() != '1')
            throw new IllegalArgumentException("magic patch tidak dikenal");
        int oldSize = r.readSize("ukuran APK lama");
        int newSize = r.readSize("ukuran APK baru");
        if (oldSize != oldApk.length)
            throw new IllegalArgumentException("patch bukan untuk versi APK ini");
        long opCount = r.readVarint();
        if (opCount < 0 || opCount > MAX_OPS)
            throw new IllegalArgumentException("jumlah operasi tidak wajar");

        byte[] out = new byte[newSize];
        int outPos = 0;
        for (long i = 0; i < opCount; i++) {
            int type = r.readByte();
            if (type == 0) { // COPY
                int offset = r.readSize("offset salin");
                int length = r.readSize("panjang salin");
                if (length == 0) throw new IllegalArgumentException("salin kosong");
                if (offset > oldApk.length - length)
                    throw new IllegalArgumentException("salin melewati APK lama");
                if (length > newSize - outPos)
                    throw new IllegalArgumentException("hasil patch melewati ukuran baru");
                System.arraycopy(oldApk, offset, out, outPos, length);
                outPos += length;
            } else if (type == 1) { // INSERT
                int length = r.readSize("panjang sisipan");
                if (length == 0) throw new IllegalArgumentException("sisipan kosong");
                if (length > patch.length - r.pos)
                    throw new IllegalArgumentException("sisipan terpotong");
                if (length > newSize - outPos)
                    throw new IllegalArgumentException("hasil patch melewati ukuran baru");
                System.arraycopy(patch, r.pos, out, outPos, length);
                r.pos += length;
                outPos += length;
            } else {
                throw new IllegalArgumentException("jenis operasi tidak dikenal: " + type);
            }
        }
        if (outPos != newSize)
            throw new IllegalArgumentException("hasil patch tidak lengkap");
        if (r.pos != patch.length)
            throw new IllegalArgumentException("ada sisa byte di akhir patch");
        return out;
    }

    /** Daftar operasi dari patch (untuk laporan/uji). */
    public static List<Op> parseOps(byte[] patch) {
        Reader r = new Reader(patch);
        if (r.readByte() != 'N' || r.readByte() != 'D' || r.readByte() != 'P' || r.readByte() != '1')
            throw new IllegalArgumentException("magic patch tidak dikenal");
        r.readSize("ukuran APK lama");
        r.readSize("ukuran APK baru");
        long opCount = r.readVarint();
        if (opCount < 0 || opCount > MAX_OPS)
            throw new IllegalArgumentException("jumlah operasi tidak wajar");
        List<Op> ops = new ArrayList<>();
        for (long i = 0; i < opCount; i++) {
            int type = r.readByte();
            if (type == 0) {
                int offset = r.readSize("offset salin");
                int length = r.readSize("panjang salin");
                ops.add(Op.copy(offset, length));
            } else if (type == 1) {
                int length = r.readSize("panjang sisipan");
                if (length > patch.length - r.pos)
                    throw new IllegalArgumentException("sisipan terpotong");
                ops.add(Op.insert(patch, r.pos, length));
                r.pos += length;
            } else {
                throw new IllegalArgumentException("jenis operasi tidak dikenal: " + type);
            }
        }
        return ops;
    }
}
