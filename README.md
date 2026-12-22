# FileBebas — File Manager Android Tanpa Root / No-Root Android File Manager

**File Manager Free No Ads.** Aplikasi file manager dwibahasa (Bahasa Indonesia /
English) untuk Android 8.0+ (dioptimalkan Android 14), termasuk membaca dan
menulis folder terbatas `Android/data` dan `Android/obb` **tanpa root dan
tanpa komputer**, lewat klien ADB bawaan (pairing Wireless Debugging sekali).

*A bilingual (Indonesian / English) file manager for Android 8.0+ (optimized
for Android 14), including read/write access to the restricted `Android/data`
and `Android/obb` folders **without root and without a computer**, via a
built-in ADB client (one-time Wireless Debugging pairing).*

## Fitur / Features

- Jelajah folder tampilan daftar/grid, thumbnail gambar/video & ikon APK asli
  *(list/grid browsing, real image/video thumbnails & APK icons)*
- Buat folder/file, edit teks, ganti nama, hapus, salin/potong/tempel,
  bagikan, pilih banyak file *(create, edit text, rename, delete,
  copy/cut/paste, share, multi-select)*
- Mode ADB Langsung untuk `Android/data` & `Android/obb` tanpa Shizuku
  *(built-in ADB mode for restricted folders, no Shizuku needed)*
- Pengaturan: analisis penyimpanan, folder aman PIN, sampah dengan pulihkan,
  tema terang/gelap, Bahasa Indonesia/English *(settings: storage analysis,
  PIN-protected safe folder, trash with restore, light/dark theme, ID/EN)*
- Pembaruan dalam aplikasi dari repo ini (Periksa pembaruan), diverifikasi
  SHA-256 + tanda tangan sebelum dipasang *(in-app updates from this repo,
  SHA-256 + signature verified before install)*

## Batasan / Limitations

- `/data/data` milik aplikasi lain tetap tidak bisa dibuka tanpa root — itu
  aturan Android. *(Other apps' private `/data/data` stays inaccessible
  without root — an Android rule.)*
- Pairing Wireless Debugging sekali adalah persetujuan pemilik HP yang wajib
  menurut Android; tidak ada aplikasi yang bisa melewatinya. *(The one-time
  Wireless Debugging pairing is Android's required owner consent; no app can
  bypass it.)*

## Membangun / Building

Butuh JDK 17 + Android SDK platform 34 & build-tools 35. Tanpa Gradle:

*Requires JDK 17 + Android SDK platform 34 & build-tools 35. No Gradle:*

```sh
KS_PASS='kata-sandi-keystore-anda' ./build.sh
```

Bila `filebebas.keystore` belum ada, build.sh membuatnya dengan kata sandi
`KS_PASS`. Keystore resmi FileBebas **tidak** disertakan di repo ini, jadi APK
hasil build Anda ditandatangani kunci Anda sendiri dan tidak bisa dipasang
menimpa versi resmi (dan sebaliknya).

*If `filebebas.keystore` does not exist, build.sh creates one with the
`KS_PASS` password. The official FileBebas keystore is **not** included in
this repo, so your build is signed with your own key and cannot be installed
over the official version (or vice versa).*

## Lisensi / License

Copyright 2026 AnimasiID.

Dilisensikan di bawah **Apache License 2.0** — lihat berkas `LICENSE`.
Anda bebas memakai, mengubah, mengembangkan, dan menyebarkan aplikasi ini
sesuai syarat lisensi tersebut, termasuk mencantumkan pemberitahuan hak
cipta dan lisensi. Nama "FileBebas" dan "AnimasiID" adalah merek pemiliknya
dan tidak dilisensikan.

*Licensed under the **Apache License 2.0** — see the `LICENSE` file. You may
use, modify, develop, and distribute this app under that license, including
keeping the copyright and license notices. The names "FileBebas" and
"AnimasiID" are trademarks of their owner and are not licensed.*

### Penafian / Disclaimer

Aplikasi ini disediakan **"SEBAGAIMANA ADANYA" ("AS IS"), TANPA GARANSI APA
PUN**, baik tersurat maupun tersirat. Pemilik dan kontributor **tidak
bertanggung jawab** atas kerusakan, kehilangan data, atau kerugian apa pun
yang timbul dari penggunaan aplikasi ini, termasuk akibat error/bug.
Gunakan dengan risiko Anda sendiri dan selalu cadangkan data penting.

*This app is provided **"AS IS", WITHOUT WARRANTY OF ANY KIND**, express or
implied. The owner and contributors are **not liable** for any damage, data
loss, or other liability arising from its use, including from errors/bugs.
Use at your own risk and always back up important data.*
