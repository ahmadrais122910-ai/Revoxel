# GPU LOD Lite (Fabric, MC 26.1.2)

LOD chunk jarak jauh berbasis GPU. Universal secara default; otomatis memakai profil Adreno 600/700/800
dan sinkron dengan Adrium (v1.2.0) bila terdeteksi.

## Cara build (tanpa PC, lewat GitHub)
1. Buat repo GitHub baru, upload isi folder ini (termasuk folder `.github`).
2. Tab **Actions** -> workflow **build** -> tunggu hijau -> unduh artifact `gpulod-jar`.
3. Taruh `gpulod-0.1.0.jar` di folder mods bersama Fabric API, Sodium, Iris, Adrium, Mod Menu.
Jika build merah: salin log error bagian akhir dan kirim ke Claude untuk diperbaiki.

## Cara kerja
- Chunk yang dimuat klien disampel (warna + tinggi, 4x4 sel/chunk) dan disimpan di cache memori.
- Chunk di luar render distance (sampai +N chunk, min 4) digambar sekali per frame dengan
  instanced draw; geometri kotak dibangkitkan di vertex shader (tanpa VBO geometri).
- Profil GPU dari GL_RENDERER: Universal / Adreno 600 (tier detail >= sedang, upload 4/tick) /
  700 / 800. Bisa di-override di Mod Menu.
- Adrium: dibaca lewat refleksi (`AdriumConfigManager`). Saat shader Iris aktif dan Adrium
  memperkecil render distance, LOD mulai dari jarak yang sudah diperkecil itu (tidak ada celah).
- Defensif: mixin `require = 0`, `defaultRequire: 0`; semua jembatan mod lain via try-catch;
  error GL 3x berturut -> renderer mati sendiri, game tetap jalan.

## Batasan v0.1 (jujur)
- Belum ada cache disk (cache hilang saat ganti dunia/keluar game).
- LOD hanya dari chunk yang pernah dimuat klien, bukan dari data server.
- Belum menyatu dengan fog/warna shader Iris (Fase 2); tidak digambar ke shadow pass.
- Config: `config/gpulod.json`.
