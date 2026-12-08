package com.example.navimaps;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Pengaturan aplikasi lewat SharedPreferences (materi P04).
 * Semua key dikumpulkan di sini supaya tidak salah ketik antar Activity.
 */
public final class Prefs {

    public static final String FILE = "PengaturanArahin";

    public static final String NAMA = "nama_pengguna";
    public static final String LAYER = "layer";
    public static final String MUTED = "muted";
    public static final String KOMPAS_PUTAR_PETA = "kompas_putar_peta";
    public static final String SHAKE_AKTIF = "shake_aktif";
    public static final String SHAKE_AKSI = "shake_aksi";       // 0 = simpan lokasi, 1 = buka asisten AI
    public static final String TARGET_LANGKAH = "target_langkah";
    public static final String MODA_DEFAULT = "moda_default";   // routed-car / routed-bike / routed-foot
    public static final String PENCARIAN_TERAKHIR = "pencarian_terakhir";
    public static final String POI = "tampilkan_poi";
    // posisi peta terakhir: aplikasi dibuka lagi di tempat yang sama (POI tersimpan langsung tampil)
    public static final String PETA_LAT = "peta_lat";
    public static final String PETA_LON = "peta_lon";
    public static final String PETA_ZOOM = "peta_zoom";

    public static final int SHAKE_SIMPAN = 0, SHAKE_AI = 1;

    // gamifikasi side quest
    public static final String XP = "xp_total";
    public static final String STREAK = "streak_hari";
    public static final String HARI_TERAKHIR = "hari_quest_terakhir"; // yyyyMMdd

    public static final int XP_PER_LEVEL = 150;

    private Prefs() {}

    public static SharedPreferences get(Context c) {
        return c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static int level(int xp) {
        return 1 + xp / XP_PER_LEVEL;
    }

    /** Julukan level ala game. */
    public static String gelar(int level) {
        String[] g = {"Anak Rumahan", "Penjelajah Gang", "Pemburu Senja", "Petualang Kota",
                "Legenda Lokal", "Main Character"};
        return g[Math.min(g.length - 1, level - 1)];
    }

    /**
     * Tambah XP & perbarui streak harian (hari berturut-turut menyelesaikan quest).
     * @return {xpTotal, streak, naikLevel(0/1)}
     */
    public static int[] tambahXp(Context c, int xp) {
        SharedPreferences p = get(c);
        int lama = p.getInt(XP, 0);
        int baru = lama + xp;

        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US);
        java.util.Calendar cal = java.util.Calendar.getInstance();
        String hariIni = f.format(cal.getTime());
        cal.add(java.util.Calendar.DAY_OF_YEAR, -1);
        String kemarin = f.format(cal.getTime());
        String terakhir = p.getString(HARI_TERAKHIR, "");
        int streak = p.getInt(STREAK, 0);
        if (!hariIni.equals(terakhir)) streak = kemarin.equals(terakhir) ? streak + 1 : 1;

        p.edit().putInt(XP, baru).putInt(STREAK, streak).putString(HARI_TERAKHIR, hariIni).apply();
        return new int[]{baru, streak, level(baru) > level(lama) ? 1 : 0};
    }

    /** Streak tetap berlaku jika quest terakhir hari ini atau kemarin. */
    public static int streakAktif(Context c) {
        SharedPreferences p = get(c);
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US);
        java.util.Calendar cal = java.util.Calendar.getInstance();
        String hariIni = f.format(cal.getTime());
        cal.add(java.util.Calendar.DAY_OF_YEAR, -1);
        String terakhir = p.getString(HARI_TERAKHIR, "");
        return terakhir.equals(hariIni) || terakhir.equals(f.format(cal.getTime())) ? p.getInt(STREAK, 0) : 0;
    }
}
