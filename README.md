# FileBebas — File Manager Android 14 Tanpa Root

Aplikasi file manager berbahasa Indonesia untuk membaca dan menulis file/folder,
termasuk folder yang dibatasi Android 14 (`Android/data` dan `Android/obb`),
**tanpa root dan tanpa komputer**.

## File yang diinstall

Install **`FileBebas.apk`** (Android 8.0 ke atas, dioptimalkan untuk Android 14).
Saat install, Android mungkin menampilkan peringatan aplikasi dari luar Play Store —
pilih "Tetap install / Install anyway". Itu normal untuk APK buatan sendiri.

## Mode akses

### 1. Mode Biasa — folder umum
Tekan tombol **Akses Semua File** sekali, aktifkan
"Izinkan akses untuk mengelola semua file", lalu kembali.
Semua folder umum (Download, DCIM, Documents, WhatsApp, dll) bisa
dibaca, ditulis, dibuat folder/file, diganti nama, dihapus, disalin/dipindah.

### 2. Mode Izin Folder (SAF)
Tekan **Izin Folder**, pilih folder lewat pemilih sistem, tekan Izinkan.
Izinnya diingat permanen (tetap berlaku setelah aplikasi ditutup / HP direstart).
Catatan: Android 14 menolak memilih `Android/data` dan `Android/obb`
di pemilih folder ini — untuk folder itu gunakan mode Shizuku.

### 3. Mode ADB Langsung — folder terbatas, tanpa root, TANPA Shizuku
Ini mode untuk `Android/data` dan `Android/obb`. Sejak Android 11, aplikasi
biasa dilarang masuk ke folder milik aplikasi lain di sana, bahkan dengan izin
"Akses semua file". FileBebas membawa klien ADB sendiri (libadb-android), jadi
**tidak perlu install Shizuku dan tidak perlu komputer**.

Yang tetap wajib (aturan Android, tidak bisa di-bypass aplikasi mana pun):
Wi-Fi menyala, Wireless Debugging dinyalakan, dan kode pairing 6 digit
dimasukkan sekali sebagai persetujuan pemilik HP.

Langkahnya:
1. Aktifkan Opsi Pengembang: Pengaturan > Tentang ponsel > ketuk
   "Nomor bentukan / Build number" 7 kali.
2. Di FileBebas tekan **ADB Langsung** > **Pairing lewat notifikasi**.
   Pengaturan terbuka dan notifikasi FileBebas muncul.
3. Nyalakan **Wireless debugging**, ketuk
   "Pasangkan perangkat dengan kode pemasangan". Muncul kode 6 digit.
4. **Jangan tutup dialog kode itu.** Tarik panel notifikasi ke bawah,
   ketuk "Masukkan kode" pada notifikasi FileBebas, ketik kodenya, kirim.
5. Tunggu notifikasi "Pairing berhasil", ketuk untuk kembali ke FileBebas.

Pairing hanya sekali; kunci FileBebas diingat HP. Setelah HP direstart,
cukup nyalakan lagi Wireless Debugging lalu **ADB Langsung > Hubungkan**
(tanpa kode lagi). Ada juga pairing manual (port + kode, layar belah)
dan hubungkan manual (port) bila pencarian otomatis gagal.

### 4. Mode Shizuku — alternatif bila sudah punya
Langkah menyalakan (sekali, tanpa komputer):

1. Install aplikasi **Shizuku** dari Play Store.
2. Aktifkan Opsi Pengembang: Pengaturan > Tentang ponsel > ketuk
   "Nomor bentukan / Build number" 7 kali.
3. Pengaturan > Sistem > Opsi pengembang > nyalakan
   **Debugging nirkabel / Wireless debugging**.
4. Buka Shizuku > "Mulai lewat Wireless debugging" > "Pairing / Pasangkan".
   Muncul notifikasi untuk memasukkan kode.
5. Di Pengaturan > Wireless debugging > "Pasangkan perangkat dengan kode
   pemasangan", lihat kode 6 digit, masukkan ke notifikasi Shizuku.
6. Kembali ke Shizuku, tekan **Mulai / Start** sampai statusnya berjalan.
7. Kembali ke FileBebas, tekan tombol **Shizuku (tanpa root)** atau
   **Android/data**, lalu pilih **Izinkan**.

Setelah HP direstart, Wireless Debugging/Shizuku perlu dinyalakan lagi;
pairing tidak perlu diulang. Itu aturan Android untuk mode tanpa root.

## Batasan yang jujur

- **`/data/data` milik aplikasi lain tetap tidak bisa dibuka tanpa root.**
  Itu data privat internal yang dikunci Android; tidak ada aplikasi yang bisa
  membukanya tanpa root. Yang bisa dibuka tanpa root adalah folder terbatas
  di penyimpanan bersama: `Android/data` dan `Android/obb` (lewat Shizuku).
- Hati-hati menghapus isi `Android/data` aplikasi lain: data game/aplikasi
  bisa hilang. FileBebas memblokir penghapusan folder akarnya, tetapi isi
  di dalamnya tanggung jawab Anda.
- Membuka file dari folder terbatas dengan aplikasi lain: FileBebas menyalinnya
  dulu ke `Download/FileBebas`, karena aplikasi lain tidak diizinkan Android
  membaca langsung dari sana.

## Fitur

- Jelajah folder, cari nama di folder, urut folder dulu
- Buat folder & file (dengan isi), edit file teks langsung (maks. 512 KB)
- Ganti nama, hapus (termasuk folder beserta isinya, dengan konfirmasi)
- Salin / potong / tempel, termasuk dari folder terbatas ke folder umum
  dan sebaliknya
- Salin file besar (50 MB ke atas) ditawari **Salin di Background**: proses
  berjalan di latar belakang dengan notifikasi progres dan tombol Batal,
  pengguna bebas melakukan hal lain; hasil ditulis ke file sementara dulu
  agar tidak ada file setengah jadi
- Salin Langsung Ke Tujuan (pilih folder tujuan, lalu tombol Salin Disini di bawah), info file, buka file dengan aplikasi lain
- Tekan lama file/folder langsung mode pilih; ikon tiga titik di bawah membuka menu lengkap satu file
- Menu Terbaru hanya menampilkan file yang jelas (ekstensi dikenal, bukan cache/tersembunyi aplikasi)

## Pembaruan dalam aplikasi

Periksa pembaruan mengunduh dari repo ini. Mulai 1.4.14 aplikasi
mendukung **patch delta**: bila versi terpasang persis versi sebelumnya,
yang diunduh hanya bagian APK yang berubah (biasanya ratusan KB, bukan
5,4 MB utuh). APK baru disusun di HP dari APK terpasang, lalu diverifikasi
SHA-256, nama paket, versi, dan tanda tangan sebelum ditawarkan untuk
dipasang; patch yang gagal/rusak dibatalkan aman dan aplikasi menawarkan
unduhan utuh sebagai cadangan. Lompat versi tetap memakai unduhan utuh
gzip. Agar patch kecil, dex disimpan tanpa kompresi sehingga aplikasi
terpasang sekitar 10 MB.

## Membangun ulang dari sumber

`./build.sh` — butuh JDK 17 dan Android SDK platform 34 + build-tools 35 (d8 di build-tools 34 crash pada kelas libadb-android)
(atur `JAVA_HOME` / `ANDROID_HOME` bila lokasinya beda). Tanpa Gradle.
`filebebas.keystore` adalah kunci tanda tangan APK ini; simpan baik-baik agar
versi berikutnya bisa diinstall menimpa versi lama.
