package com.fandi.homebackrecent

enum class GestureAction(val label: String) {
    NONE("Tidak ada"),
    HOME("Home"),
    BACK("Kembali (Back)"),
    RECENTS("Recent gaya iOS"),
    SYSTEM_RECENTS("Recent bawaan sistem"),
    PREVIOUS_APP("Aplikasi sebelumnya"),
    NOTIFICATIONS("Panel notifikasi"),
    QUICK_SETTINGS("Pengaturan cepat"),
    LOCK_SCREEN("Kunci layar"),
    SCREENSHOT("Tangkapan layar"),
    POWER_DIALOG("Menu daya"),
    SPLIT_SCREEN("Layar terpisah"),
    KILL_CURRENT("Tutup aplikasi saat ini")
}

enum class Gesture(val label: String, val default: GestureAction) {
    SWIPE_UP("Swipe ke atas", GestureAction.HOME),
    SWIPE_UP_HOLD("Swipe ke atas lalu tahan", GestureAction.RECENTS),
    SWIPE_LEFT("Swipe ke kiri", GestureAction.BACK),
    SWIPE_RIGHT("Swipe ke kanan", GestureAction.PREVIOUS_APP),
    SWIPE_DOWN("Swipe ke bawah", GestureAction.NOTIFICATIONS),
    DOUBLE_TAP("Ketuk dua kali", GestureAction.NONE),
    LONG_PRESS("Tekan lama", GestureAction.NONE)
}
