# libs/

Berkas biner pustaka pihak ketiga tidak disertakan di repo ini (batasan
unggahan). Unduh dari Maven Central / Google Maven lalu simpan di folder ini
dengan nama persis berikut sebelum menjalankan `build.sh`:

*Third-party library binaries are not included in this repo (upload limit).
Download them from Maven Central / Google Maven and save them in this folder
with exactly these names before running `build.sh`:*

| Berkas / File | Artefak / Artifact |
|---|---|
| `shizuku-api.aar`, `shizuku-aidl.aar`, `shizuku-provider.aar`, `shizuku-shared.aar` | `dev.rikka.shizuku:api`, `:aidl`, `:provider`, `:shared` |
| `libadb-android.aar` | `io.github.muntashirakon:libadb-android` |
| `spake2-android.aar` | `io.github.muntashirakon:spake2-android` |
| `conscrypt-android.aar` | `org.conscrypt:conscrypt-android:2.5.3` |
| `bcprov.jar`, `bcpkix.jar`, `bcutil.jar` | `org.bouncycastle:bcprov-jdk18on:1.81`, `:bcpkix-jdk18on:1.81`, `:bcutil-jdk18on:1.81` |
| `annotation.jar` | `androidx.annotation:annotation` |

Lisensi masing-masing pustaka tercantum di berkas `NOTICE` di root repo.
*Each library's license is listed in the `NOTICE` file at the repo root.*
