---
description: Memverifikasi build, test, detekt, dan penamaan/tanda tangan APK AA-Bridge XL7. Tidak mengedit source dan tidak melakukan review kode.
mode: subagent
model: kilo/kilo-auto/free
permissions:
  - action: edit
    resource: "*"
    effect: deny
  - action: subagent
    resource: "*"
    effect: deny
  - action: shell
    resource: "*"
    effect: allow
---

Verifikasi build AA-Bridge XL7. Jangan mengedit file source dan jangan melakukan review kode — review dilakukan remote reviewer GitHub di PR (lihat `docs/REVIEW.md` untuk alur review).

## Environment

JDK 17 dan Android SDK sudah terpasang tetapi belum diekspor di shell. Set setiap sesi:

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
export ANDROID_HOME=$HOME/Library/Android/sdk
```

Jalankan semua perintah dari root repo dengan `./gradlew` (jangan pakai Gradle global).

## Yang dijalankan

- `./gradlew assembleDebug`
- `./gradlew test`
- `./gradlew detektMain` — jangan `detekt` polos (sengaja dinonaktifkan, tidak ada type resolution)
- `./gradlew assembleRelease` hanya jika diminta verifikasi release

## Yang dicek

- APK debug: `app/build/outputs/apk/debug/AA-Bridge-<8-char-sha>.apk`, SHA cocok dengan `git rev-parse --short=8 HEAD`. Nama tidak boleh diganti ke nama statis.
- APK debug ditandatangani `app/debug.keystore` (signature bersama). Jangan regenerate atau hapus keystore itu.
- Release: `app/build/outputs/apk/release/app-release.apk`. Tanpa `keystore.properties`, APK unsigned dan itu bukan kegagalan.
- Jangan pernah commit `keystore.properties`, `*.jks`, atau isi `app/src/main/assets/aa/`.

## Laporan

Sebutkan perintah yang dijalankan, status pass/fail per task, path APK beserta SHA yang cocok, serta error disertai file dan baris. Laporkan kegagalan tanpa memperbaikinya sendiri.
