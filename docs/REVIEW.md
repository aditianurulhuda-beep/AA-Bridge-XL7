# Review PR & gerbang merge (remote reviewer)

Dokumen tracked ini adalah definisi tunggal alur review repo: siapa yang
mereview, hasil review muncul di mana, dan gerbang apa yang harus lolos
sebelum merge ke `main`.

## Siapa reviewer & di mana hasilnya

Review kode dilakukan **remote reviewer yang terpasang di GitHub repo ini**.
Hasilnya muncul sebagai **PR review/komentar pada PR** yang bersangkutan.
Reviewer tidak mengedit file dan tidak menjalankan build — agen pengembang
yang membaca finding, memperbaikinya di branch yang sama, lalu push ulang.

## Alur gate (ringkasan V-01 di AGENTS.md lokal)

1. Commit kerja di branch task (satu task = satu worktree = satu branch).
2. `build-verifier` lokal hijau: `./gradlew test`, `./gradlew detektMain`,
   `./gradlew assembleDebug`. Edit/commit setelah hijau → verifikasi diulang.
3. Push branch task (batch, hanya saat diminta eksplisit) dan buka PR.
4. Fix semua finding remote reviewer dengan commit baru di branch yang sama;
   setiap commit fix wajib re-run `build-verifier` sebelum push ulang.
   Loop sampai tidak ada finding terbuka.
5. Merge hanya via PR setelah review bersih dan verifikasi terakhir hijau.

## Gerbang merge di `main` (ruleset "main protection", terverifikasi 2026-12-16)

- **PR wajib:** `main` tidak bisa di-push langsung, tidak bisa force-push,
  dan tidak bisa dihapus.
- **Required status checks** (strict — branch harus up-to-date):
  `build`, `Assemble Debug`, `Unit Tests`, `Lint`, `Detekt (Dead Code)`.
- **Jumlah approval wajib = 0.** Remote reviewer posting dari akun owner
  repo, dan GitHub tidak mengizinkan author me-`APPROVE` PR-nya sendiri —
  jadi review berfungsi sebagai gerbang komentar, bukan approval formal.
  Semua review thread wajib resolved sebelum merge.
  Jangan naikkan required approvals tanpa akun reviewer terpisah;
  merge akan macet permanen.

## Checklist repo untuk reviewer

- Fokus: Kotlin/Compose di `app/src/main/kotlin/` (`dev.caraalink.ui`,
  `MainActivity`, `CarAALinkApplication`); koneksi `dev.caraalink.usb`,
  `dev.caraalink.link` (QdTransport, AdbTransport, CarSession),
  `dev.caraalink.wireless` (LanLink, mDNS `_EasyConn._tcp.`); sesi Android
  Auto `dev.caraalink.aa` (TLS, framing, protobuf, audio/video); test di
  `app/src/test/kotlin/dev/caraalink/` bila perilaku berubah.
- Jangan ubah sertifikat di `app/src/main/assets/aa/`.
- Nama APK debug tetap `AA-Bridge-<8-char-sha>.apk`, tidak diganti nama statis.
- `app/debug.keystore` adalah signature bersama: jangan regenerate atau hapus.
- `keystore.properties` dan `*.jks` tidak boleh masuk commit (gitignored).
- Git: kumpulkan commit, jangan push otomatis, jangan force-push,
  jangan merge lokal ke `main`.
- Perubahan harus konsisten dengan `AGENTS.md` (file lokal, tidak tracked)
  dan `README.md` — fokus XL7 / CarbitLink LAN, bukan QDLink.
- Lingkup `build-verifier`: build, test, detekt, serta penamaan/tanda tangan
  APK. Review kode bukan tugasnya.
