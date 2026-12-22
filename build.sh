#!/usr/bin/env bash
# Build FileBebas.apk tanpa Gradle/Android Studio.
# Butuh: JDK 17 + Android SDK platform 34 & build-tools 34.
# Atur JAVA_HOME / ANDROID_HOME bila lokasinya beda.
set -euo pipefail
cd "$(dirname "$0")"

JAVA_HOME="${JAVA_HOME:-$HOME/workspace/tools/jdk}"
ANDROID_HOME="${ANDROID_HOME:-$HOME/workspace/tools/android-sdk}"
# d8 build-tools 34 crash (NPE) pada kelas libadb-android; 35 memperbaikinya.
if [ -d "$ANDROID_HOME/build-tools/35.0.0" ]; then
  BT="$ANDROID_HOME/build-tools/35.0.0"
else
  BT="$ANDROID_HOME/build-tools/34.0.0"
fi
ANDROID_JAR="$ANDROID_HOME/platforms/android-34/android.jar"
export JAVA_HOME PATH="$JAVA_HOME/bin:$PATH"

rm -rf build
mkdir -p build/gen build/classes build/dex build/libs

# 1) AIDL -> Java
"$BT/aidl" -Isrc -obuild/gen src/id/animasiid/filebebas/IFileService.aidl

# 2) Library Shizuku (AAR -> classes.jar)
# PENTING: api bergantung pada aidl + shared (biasanya terbawa otomatis oleh
# Gradle). Tanpa keduanya aplikasi crash seketika saat dibuka
# (NoClassDefFoundError: moe/shizuku/server/...).
for aar in libs/shizuku-api.aar libs/shizuku-provider.aar \
           libs/shizuku-aidl.aar libs/shizuku-shared.aar \
           libs/libadb-android.aar libs/spake2-android.aar \
           libs/conscrypt-android.aar; do
  name="$(basename "$aar" .aar)"
  mkdir -p "build/libs/$name"
  (cd "build/libs/$name" && unzip -q -o "../../../$aar" classes.jar)
done

# 3) Resource + manifest -> APK dasar
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -o build/app-unsigned.apk \
  -I "$ANDROID_JAR" \
  --manifest AndroidManifest.xml \
  --java build/gen \
  build/res.zip

# 4) Kompilasi Java
find src build/gen -name '*.java' > build/sources.txt
# Catatan: -bootclasspath android.jar membuat lambda gagal (stub LambdaMetafactory),
# jadi android.jar ditaruh di classpath biasa. Kode hanya memakai API Java
# yang tersedia di Android 8+ (minSdk 26).
javac -source 11 -target 11 -encoding UTF-8 \
  -classpath "$ANDROID_JAR:build/libs/shizuku-api/classes.jar:build/libs/shizuku-provider/classes.jar:build/libs/shizuku-aidl/classes.jar:build/libs/shizuku-shared/classes.jar:build/libs/libadb-android/classes.jar:build/libs/spake2-android/classes.jar:build/libs/conscrypt-android/classes.jar:libs/annotation.jar:libs/bcprov.jar:libs/bcpkix.jar:libs/bcutil.jar" \
  -d build/classes @build/sources.txt
jar cf build/classes.jar -C build/classes .

# 5) Dex
# BouncyCastle besar, jadi d8 menghasilkan multidex (classes.dex, classes2.dex, ...)
"$BT/d8" --lib "$ANDROID_JAR" --min-api 26 --output build/dex \
  build/classes.jar \
  build/libs/shizuku-api/classes.jar \
  build/libs/shizuku-provider/classes.jar \
  build/libs/shizuku-aidl/classes.jar \
  build/libs/shizuku-shared/classes.jar \
  build/libs/libadb-android/classes.jar \
  build/libs/spake2-android/classes.jar \
  build/libs/conscrypt-android/classes.jar \
  libs/annotation.jar \
  libs/bcprov.jar \
  libs/bcpkix.jar \
  libs/bcutil.jar
# Dex disimpan TANPA kompresi (zip -0): syarat patch delta antarversi
# kecil (dex terkompresi berubah hampir di semua tempat). Konsekuensinya
# APK terpasang lebih besar (~10 MB), unduhan utuh gzip tetap ~5,4 MB.
(cd build/dex && zip -q -0 ../app-unsigned.apk classes*.dex)

# Library native untuk pairing ADB (SPAKE2 + Conscrypt), ARM saja agar APK ramping
mkdir -p build/native/lib/arm64-v8a build/native/lib/armeabi-v7a
for abi in arm64-v8a armeabi-v7a; do
  unzip -q -o libs/spake2-android.aar "jni/$abi/libspake2.so" -d build/native-tmp
  cp "build/native-tmp/jni/$abi/libspake2.so" "build/native/lib/$abi/"
  unzip -q -o libs/conscrypt-android.aar "jni/$abi/libconscrypt_jni.so" -d build/native-tmp
  cp "build/native-tmp/jni/$abi/libconscrypt_jni.so" "build/native/lib/$abi/"
done
(cd build/native && zip -q -0 -r ../app-unsigned.apk lib)

# 6) Zipalign + tanda tangan
"$BT/zipalign" -f -p 4 build/app-unsigned.apk build/app-aligned.apk
if [ ! -f filebebas.keystore ]; then
  keytool -genkeypair -keystore filebebas.keystore -alias filebebas \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass filebebas -keypass filebebas \
    -dname "CN=FileBebas, O=AnimasiID, C=ID"
fi
"$BT/apksigner" sign --ks filebebas.keystore \
  --ks-pass pass:filebebas --key-pass pass:filebebas \
  --out FileBebas.apk build/app-aligned.apk
"$BT/apksigner" verify --verbose FileBebas.apk
"$BT/aapt2" dump badging FileBebas.apk | head -5
ls -lh FileBebas.apk
echo "Selesai: FileBebas.apk"
