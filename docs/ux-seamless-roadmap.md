# UX Seamless Roadmap

> Status: **terimplementasi penuh** · diperbarui 2026-12-13 (Fase 1–3 selesai; lihat "Status implementasi" di bawah)
> Tujuan: setiap perjalanan cukup **nol tap dari luar app, atau satu tap pada ring** — tanpa membuka app, mengecek prasyarat satu per satu, lalu menutup app secara manual.

## Status implementasi

Seluruh item Fase 1–3 selesai dikerjakan dan terverifikasi test:

- **1.1** Dedup `HomeScreen` (satu `StateRing`/handler, landscape ditukar, dead code `NEEDS_TAP`/`needsHotspotRestart` dibuang).
- **1.2** Kartu server Setup: sub-langkah dev-mode (label "hanya sekali — tetap aktif setelah restart") → start server terdeteksi otomatis via polling `isRunning()`.
- **1.3** `LanNetworkModeDetector` sebagai satu sumber kebenaran untuk UI, `LanLink`, dan siaga; Home menampilkan label mode pasif; `lan_mode` tidak lagi dipakai gating.
- **1.4** Panel Wi-Fi/hotspot dengan fallback layar penuh; Bluetooth tetap layar penuh dengan kelanjutan `flowInProgress`.
- **1.5** Pulse ring smooth ±1,2 dtk (`lerp` + `animateFloat`) plus skala tekan dan haptic.
- **2.1** QS Tile dengan permission `BIND_QUICK_SETTINGS_TILE`, disinkronkan dari `ConnectionStateHolder` lewat `requestListeningState` (state/subtitle: tidak aktif / siaga / mencari / terhubung + transport).
- **2.2** Deep-link `source` + `command` ditangkap di `onCreate`/`onNewIntent` dan divalidasi prasyaratnya di Home sebelum connect; notifikasi retry (aksi "Hubungkan ulang") hanya muncul setelah gagal/putus — termasuk kegagalan pencarian LAN — bukan persisten.
- **2.3** Auto-close sekali per launch pada transisi ke STREAMING untuk sumber mobil/QS/notifikasi; launch manual dan balik dari Recents tidak pernah tertutup.
- **3.1** Siaga QS toggle: `NetworkCallback` selama service hidup, cooldown persisten, pencocokan signature jaringan (mode+gateway) koneksi sukses terakhir, tidak ada search loop saat server mati (notifikasi pengingat ter-throttle), boot hanya memposting pengingat. Kegagalan pencarian dari siaga tidak mematikan siaga.
- **3.2** Jendela pencarian 90 detik dengan timer berjalan dan instruksi bertahap di Home.
- **3.3** Picker Settings inline (tanpa dialog); `SettingsActivity` legacy dimigrasi ke Compose termasuk pemicu `AaReconnectBus` dan dialog car profiles; developer tools kini layar Compose di dalam app (buka car preview/diagnostic activity tetap dari sana).
- **Metrik** diinstrumentasikan di `ConnectionMetrics` (tap-to-connected, waktu ke STREAMING per transport, first-attempt success rate, sukses siaga) dan ditampilkan di Developer Tools.

## Keputusan desain yang terkunci

Keputusan berikut disengaja dan menjadi batas rombakan. Jangan dibalik tanpa revamp yang memang direncanakan:

1. **Ring adalah tombol.** Ring status dimodelkan sebagai *engine start/stop button* Suzuki XL7 Alpha; men-tap ring tetap aksi utama (hubungkan / putuskan / coba lagi). Tidak ada tombol primer terpisah. String yang ada ("Ketuk ring untuk hubungkan nirkabel") sudah menjadi affordance-nya.
2. **4 tiles 2×2 dipertahankan** (Server AA, Hotspot, Bluetooth, Wi-Fi) setidaknya sampai revamp yang direncanakan. Tidak ada checklist prasyarat pengganti dalam roadmap ini.
3. **`NEEDS_TAP` dan `needsHotspotRestart` tidak dibutuhkan.** Auto-reconnect sudah terbukti tangguh menyambungkan ulang ke head unit, jadi state peringatan khusus itu tidak lagi memberi nilai. Keduanya dead code saat ini (`homeState()` tidak pernah menghasilkan `NEEDS_TAP`; `needsHotspotRestart` tidak pernah dirender) dan dibersihkan saat dedup HomeScreen — bukan diperbaiki.
4. **Warna ring dipertahankan** (merah/hijau ala tombol mesin). Yang berubah hanya kualitas geraknya: blink keras diganti pulse smooth ±1,2 detik. Tidak ada rombak semantik warna atau animasi transisi layar.
5. **Izin tetap batch.** Dialog izin sistem dipakai apa adanya; energi desain Setup difokuskan ke kartu dev-mode → server, satu-satunya rantai yang benar-benar sekali-seumur-hidup dan tidak bisa dideteksi programatik.
6. **Permukaan eksternal hanya QS Tile** untuk sekarang. Shortcut dan widget ditunda sampai ada permintaan nyata.
7. **Landscape: ring di kanan.** Susunan landscape ditukar dari kondisi sekarang — kolom kontrol di kiri, ring + judul di kanan. Portrait tidak berubah.
8. **Batasan platform diterima:** hotspot/Bluetooth/Wi-Fi tidak bisa dinyalakan secara programatik, server Android Auto tidak bisa dimulai tanpa tap di Gearhead, FGS dari background dibatasi Android 12+. "Otomatis" maksimal yang legal adalah siaga setelah satu aksi user.

## Kondisi saat ini (bukti titik gesek)

- Alur harian wireless: buka app → cek prasyarat → tap ring → pastikan head unit di halaman CarbitLink → tutup app manual.
- Auto-start ada, tapi `NetworkCallback`/receiver hotspot hanya terdaftar saat `HomeScreen` tampil (`DisposableEffect` di `HomeScreen.kt`, cooldown di `remember` yang reset tiap recreate), jadi mati begitu app ditutup — padahal README menyuruh user menutup app setelah terhubung.
- `HomeScreen.kt` menduplikasi blok portrait/landscape hampir seluruhnya (handler tap ring: 6 state × 2 orientasi), dan sudah divergen: `hotspotHint`/`MenuHint` hanya ada di portrait.
- `WorkflowStepper`/`Telltale` ada tapi tidak dipakai; `SetupScreen` menggambar StepCard 1, 2, 4 saja — step 3 (server berjalan) tidak punya kartu aktif, padahal itu momen ⋮ → Start head unit server yang paling butuh panduan.
- Discovery LAN sebenarnya sudah otomatis: `beginLan()` tidak membawa mode apa pun dan `LanLink.isHotspot()` mendeteksi hotspot sendiri. Yang masih manual adalah gating/panduan UI berdasarkan preference `lan_mode` (default "hotspot") — bisa mengarahkan user ke Settings yang salah.
- QS tile (Fase 2.1) sudah ada di manifest dan jadi toggle siaga; notifikasi FGS hanya punya aksi Stop. `notifyOpenToReconnect` yang ada hanya untuk kasus Wi-Fi Direct putus + fine location hilang, bukan jalur LAN utama.
- Jendela pencarian head unit hanya 30 detik (`SEARCH_TIMEOUT_MS`), padahal user masih harus menavigasi menu head unit ke halaman CarbitLink.
- Settings memakai 4 dialog picker (`AlertDialog` + "▼") dan dua sistem pengaturan (Compose + `SettingsActivity` legacy). Orientasi layar mobil bahkan ada di keduanya dengan key yang sama.

## Fase 1 — Fondasi (tanpa perubahan visual besar, kecuali landscape §7)

### 1.1 Dedup `HomeScreen.kt` portrait/landscape

- Strategi: **ekstrak composable bersama, dua shell layout tetap dipertahankan.** Satu `StateRing(state, onTap)` dengan handler tunggal dari parent `HomeScreen` (menggantikan 12 handler duplikat), plus section bersama (header, switcher/label mode, tiles, hint). Shell portrait/landscape hanya mengatur susunan.
- **Landscape ditukar:** kolom kontrol (mode + tiles + hint) di kiri, ring + judul/body di kanan. Portrait tidak berubah.
- Hapus sekalian dead code: branch `NEEDS_TAP` (enum, `bodyRes`, `workflowHint`, test terkait) dan `needsHotspotRestart`.
- Selain penukaran landscape, visual dan perilaku tidak berubah — ini refactor prasyarat fase berikutnya, bukan revamp.

Kriteria selesai: perilaku semua `HomeState` identik di kedua orientasi (terverifikasi via mock mode), `./gradlew test` hijau, tidak ada perubahan string.

### 1.2 Setup: kartu server dev-mode → start (izin tetap batch)

- Izin: tetap satu `requestPermissions` batch seperti sekarang. Hard gate step 1 dipertahankan.
- Kartu server menggabungkan step internal 2+3 saat ini secara tampilan, dengan dua sub-langkah berlabel umur yang berbeda:
  - **(a) Aktifkan mode developer** — ketuk "Versi" 10× di Android Auto. Label eksplisit: *"hanya sekali, tetap berlaku setelah restart"*.
  - **(b) Mulai server head unit** — ⋮ → Start head unit server, dengan `MenuHint`. Status terdeteksi dari polling `AndroidAutoServer.isRunning()`; begitu berjalan, kartu langsung selesai tanpa bergantung self-report "Saya sudah".
- Progress internal (`SetupProgress`) tidak diubah strukturnya pada tahap ini; yang berubah adalah pengelompokan tampilan dan copy-nya.

### 1.3 Auto-detect mode Hotspot vs Wi-Fi (resolver UI)

- Satu detector bersama yang **mencerminkan logika `LanLink.isHotspot()`** (interface wlan/ap punya IP + Wi-Fi bukan transport aktif) dipakai UI dan `LanLink` — satu sumber kebenaran. Bukan detector UI baru yang berdiri sendiri.
- Home menampilkan **label status pasif** (via Hotspot HP / via Wi-Fi), bukan switcher manual. Switcher kecil di Home dihapus.
- Gating tidak lagi mengikuti preference mode: `modeReady` = Wi-Fi tersambung **atau** hotspot aktif (`isLanReady()`), dan `flowInProgress` membuka Settings sesuai keadaan terdeteksi, bukan preference.
- Preference `lan_mode` berhenti dipakai untuk gating (diabaikan/dimigrasi). Discovery transport tidak berubah sama sekali karena memang tidak pernah bergantung padanya.

### 1.4 Settings Panel untuk Wi-Fi/hotspot, Bluetooth sebagai pengecualian

- Wi-Fi: `Settings.Panel.ACTION_WIFI` (overlay, kembali ke app tanpa lompatan konteks).
- Hotspot: pertahankan pola yang sudah ada di `openHotspotSettings` — coba `TETHER_SETTINGS`, fallback panel `ACTION_INTERNET_CONNECTIVITY` bila tidak ter-resolve.
- Bluetooth **tidak punya panel publik yang terdokumentasi**, jadi tetap halaman Settings penuh; alur `flowInProgress` yang melanjutkan otomatis saat kembali dipertahankan.
- Semua jalur panel wajib punya fallback ke intent Settings penuh bila OEM tidak menyediakan (resolveActivity null / exception).

### 1.5 Ring: pulse smooth ±1,2 detik + rasa tekan fisik

- Ganti toggle biner `pulse < 0.5f` di `DashParts.kt` dengan `lerp()` mengikuti `animateFloat` (periode penuh ±1,2 detik, easing halus) untuk SEARCHING (merah↔abu) dan CONNECTING (abu↔hijau). Warna ujung tidak berubah.
- Tambahkan affordance tekan ala engine button: scale ring menyusup sesaat saat ditekan + haptic click ringan. Label di dalam ring tidak berubah.
- Dot warning pada tiles dibiarkan berkedip seperti sekarang (itu alarm, bukan progress).

## Fase 2 — QS Tile, notifikasi retry, auto-close

Semua permukaan mendelegasikan ke aksi service yang sudah ada (`ACTION_START_LAN` / `ACTION_STOP`); status dibaca dari `ConnectionStateHolder`.

### 2.1 QS Tile saja (shortcut & widget ditunda)

- **QS Tile** `TileService` (manifest: `BIND_QUICK_SETTINGS_TILE`): state tile mengikuti snapshot koneksi (nonaktif / mencari / terhubung + transport), disinkronkan lewat `ConnectionStateHolder` listener + `requestListeningState`.
- Perilaku tap konsisten dengan ring: saat idle dan semua prasyarat siap → masuk standby (ACTION_STANDBY_ON, lihat §3.1) tanpa membuka activity; saat prasyarat kurang (mis. server AA mati) → buka `MainActivity` dengan `source=QS` ke flow panduan yang ada; saat searching/terhubung → stop seperti tap ring.
- Shortcut launcher dan widget 1×1 **ditunda** — dibangun hanya bila ada permintaan nyata. Bila kelak dibangun, keduanya wajib memakai kontrak deep-link yang sama (§2.2).

### 2.2 Deep-link & notifikasi retry

- Kontrak deep-link di `MainActivity`: extra `source` (qs/notif/…) + `command`. `MainActivity` (`singleTask`) menangani `onNewIntent` — sumber launch harus ditangkap di `onCreate`/`onNewIntent` dan disimpan (jangan mengandalkan `carLaunchPending` yang di-reset di `onResume`).
- **Tidak ada notifikasi persisten.** Notifikasi retry hanya muncul setelah gagal/putus, berisi aksi **Hubungkan ulang** (deep-link dengan validasi prasyarat, bukan start service membabi buta). Pola mengikuti `notifyOpenToReconnect` yang sudah ada.
- Notifikasi FGS mempertahankan aksi Stop selama sesi berjalan seperti sekarang.

### 2.3 Auto-close saat CONNECTED — berdasarkan cara app dibuka

| Cara app terbuka | Sumber | Auto-close? |
|---|---|---|
| Dipicu mobil | USB accessory attach (`launchedByCar()`) | Ya |
| Aksi cepat | Tap QS Tile (bila membuka activity) / aksi notifikasi retry | Ya |
| Manual | Ikon launcher / balik dari Recents | Tidak |

- Mekanisme: activity mengamati transisi snapshot ke STREAMING sekali per launch, haptic sukses, lalu `moveTaskToBack()` setelah ±1 detik (sempat melihat ring penuh).
- Rotate/recreate tidak boleh memicu ulang; launch manual yang sudah terhubung tidak pernah tertutup.
- Bila QS tile langsung memulai service tanpa activity, tidak ada yang perlu ditutup dan app tidak boleh tampil sendiri saat tersambung.

## Fase 3 — Otomatisasi penuh

### 3.1 Siaga background via QS toggle

- QS tile menjadi toggle siaga: tap saat nonaktif → service siaga hidup (mencatat keinginan siaga di preference) dan langsung mencoba satu kali bila jaringan cocok; tap saat siaga/mencari/terhubung → berhenti. Di dalam siaga, `NetworkCallback` terdaftar selama service hidup.
- Pemicu konservatif (pelajaran session churn yang membuat auto-connect dulu dinonaktifkan): jaringan/gateway cocok dengan koneksi sukses terakhir, server AA + Bluetooth siap, cooldown persisten, dan batas percobaan/backoff yang sudah ada di service. Server mati → tidak ada search loop, cukup notifikasi retry.
- Default **nonaktif**; siaga adalah opt-in eksplisit user. Boot receiver hanya memposting pengingat bila siaga diinginkan tapi proses mati — tidak memulai service dari boot.

### 3.2 Sinkronisasi halaman head unit

- Jendela pencarian efektif diperpanjang dari 30 detik menjadi **±90 detik** lewat siklus retry internal yang sudah ada, dengan deadline keseluruhan di service agar tidak ada siklus yatim. Tap ring/QS tetap membatalkan semuanya.
- Selama SEARCHING, Home menampilkan timer berjalan dan instruksi bertahap (buka CarbitLink di layar mobil sekarang → tetap di halaman itu). HP tidak bisa memerintahkan layar mobil sebelum terhubung — ini murni toleransi waktu manusia.

### 3.3 Settings: migrasi bertahap

- Tahap 1: ganti 4 dialog picker (mode koneksi, rute audio, orientasi layar mobil, orientasi UI) dengan segmented control inline di Settings Compose. Override mode LAN dari §1.3 juga ditempatkan di sini bila masih dibutuhkan.
- Tahap 2: migrasi `SettingsActivity` legacy (video, car profiles, developer tools) ke Compose **setelah** perilaku key terbukti sama — wajib mereplikasi pemicu `AaReconnectBus` saat pengaturan video berubah dan dialog car profiles, atau reconnect-nya hilang. Sekaligus hilangkan duplikasi orientasi layar mobil di dua permukaan.

## Dependensi & urutan

```
1.1 Dedup Home ──┬─► 1.4 Panel ──────┐
                 ├─► 1.5 Ring pulse   ├─► Fase 2 (QS tile, notif retry, auto-close)
1.3 Resolver mode ┴─► 3.1 Siaga QS toggle
1.2 Setup (bebas, bisa paralel)
3.3 Settings bertahap (bebas; tahap 1 setelah 1.3)
```

## Metrik keberhasilan

Instrumentasikan dari transisi state yang sudah dilog (`ConnectionStateHolder`):

- **Tap-to-connected:** jumlah tap dari app dibuka sampai STREAMING (target Fase 2: 0 dari QS tile).
- **Waktu sampai STREAMING** per transport (kabel vs hotspot vs Wi-Fi).
- **First-attempt success rate** per mode — regresi di sini adalah sinyal untuk membuka lagi keputusan terkunci poin 3.
- **Siaga (§3.1):** berapa kali siaga memicu koneksi sukses tanpa tap sama sekali.

## Di luar cakupan roadmap ini

- Checklist prasyarat menggantikan tiles 2×2, dan tombol primer terpisah dari ring — keduanya hanya jika revamp nanti membatalkan keputusan terkunci di atas.
- Menghidupkan `NEEDS_TAP`/`needsHotspotRestart`, izin per item — ditolak dalam diskusi.
- Shortcut launcher & widget — ditunda (keputusan: QS tile saja).
- Notifikasi persisten saat idle — ditolak; hanya notifikasi retry saat gagal/putus.
- Rombak semantik warna ring dan animasi transisi layar — ditolak, hanya pulse smooth yang diambil.
- Memulai server AA/hotspot/Bluetooth secara programatik — tidak mungkin di platform Android.
