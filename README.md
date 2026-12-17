# Home Back Recent

Bar navigasi **Home / Back / Recent gaya iOS** untuk Android, dengan layar **Recent berbentuk kartu** seperti iPhone.
Bisa berjalan lewat **Aksesibilitas**, **Shizuku**, atau **Root**. APK dibangun otomatis oleh **GitHub Actions**.

## Fitur

- Bar gestur (home indicator) di bawah layar
  - Swipe ke atas → **Home**
  - Swipe ke atas lalu tahan → **Recent**
  - Swipe ke kiri → **Back**
  - Swipe ke kanan → **aplikasi sebelumnya**
- Recent gaya iOS
  - Kartu horizontal dengan cuplikan layar tiap aplikasi (Android 11+ lewat Aksesibilitas, atau `screencap` lewat Root/Shizuku)
  - Tap kartu untuk membuka, **swipe kartu ke atas untuk menutup** aplikasi (force-stop jika ada Root/Shizuku)
  - Tombol "Hapus semua", latar blur (Android 12+)
  - Bisa diganti ke Recent bawaan sistem
- Mode eksekusi: Otomatis, Aksesibilitas, Shizuku, Root
- Tombol "Beri semua izin otomatis" (Root/Shizuku): akses penggunaan, tampil di atas aplikasi, notifikasi, dan mengaktifkan Aksesibilitas

## Unduh APK

- **Releases → `latest`**: APK terbaru dari branch `main`
- Atau **Actions → Build APK → run terakhir → Artifacts**

## Cara pasang

1. Pasang `HomeBackRecent.apk`.
2. Buka aplikasi, lalu pilih salah satu:
   - **Aksesibilitas**: tekan *Aktifkan Aksesibilitas* → pilih *Home Back Recent* → aktifkan.
     Di Android 13+, kalau tombolnya abu-abu: *Info aplikasi → ⋮ → Izinkan setelan terbatas*.
   - **Shizuku**: jalankan Shizuku, tekan *Minta izin Shizuku*, lalu *Beri semua izin otomatis*.
   - **Root**: tekan *Cek akses Root* (setujui di Magisk/KernelSU), lalu *Beri semua izin otomatis*.
3. Izinkan **Akses penggunaan** supaya daftar Recent lebih lengkap.
4. Kalau memakai Root/Shizuku tanpa Aksesibilitas, tekan *Jalankan bar (Root/Shizuku)*.

Tips: aktifkan "navigasi gestur" bawaan Android atau sembunyikan bar navigasi sistem agar tampilannya mirip iPhone.

## Build lokal

```bash
gradle :app:assembleDebug   # Gradle 8.9, JDK 17, Android SDK 34
```

## Catatan

- APK ditandatangani dengan kunci debug yang dibuat ulang tiap build, jadi untuk update mungkin perlu uninstall dulu.
- Cuplikan layar hanya disimpan di memori HP dan tidak dikirim ke mana pun.
