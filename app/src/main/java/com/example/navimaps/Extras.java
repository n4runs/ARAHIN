package com.example.navimaps;

import android.content.Context;
import android.content.Intent;
import android.location.Location;

/**
 * Key putExtra/getExtra yang dipakai antar Activity (materi P03).
 * Disimpan sebagai konstanta agar key pengirim & penerima selalu sama persis.
 */
public final class Extras {

    public static final String TEMPAT_ID = "TEMPAT_ID";
    public static final String MY_LAT = "MY_LAT";
    public static final String MY_LON = "MY_LON";

    // dikirim balik ke MainActivity untuk memulai rute ke suatu titik
    public static final String NAV_LAT = "NAV_LAT";
    public static final String NAV_LON = "NAV_LON";
    public static final String NAV_NAMA = "NAV_NAMA";
    public static final String NAV_ALAMAT = "NAV_ALAMAT";

    // untuk layar kompas: arah ke tujuan
    public static final String TUJUAN_LAT = "TUJUAN_LAT";
    public static final String TUJUAN_LON = "TUJUAN_LON";
    public static final String TUJUAN_NAMA = "TUJUAN_NAMA";

    // dikirim ke MainActivity saat quest baru dimulai (peta menampilkan HUD & rute quest)
    public static final String QUEST_ID = "QUEST_ID";

    // layar ringkasan Rekam Jalan
    public static final String AKTIVITAS_ID = "AKTIVITAS_ID";

    private Extras() {}

    /** Intent eksplisit kembali ke peta untuk menjalankan quest. */
    public static Intent startQuest(Context c, long questId) {
        Intent i = new Intent(c, MainActivity.class);
        i.putExtra(QUEST_ID, questId);
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return i;
    }

    /** Baca posisi pengguna yang dititipkan lewat putExtra, null jika tidak ada. */
    public static Location myLocation(Intent i) {
        if (i == null || !i.hasExtra(MY_LAT)) return null;
        Location l = new Location("gps");
        l.setLatitude(i.getDoubleExtra(MY_LAT, 0));
        l.setLongitude(i.getDoubleExtra(MY_LON, 0));
        return l;
    }

    /** Intent eksplisit kembali ke peta untuk navigasi ke suatu tempat. */
    public static Intent navigateTo(Context c, double lat, double lon, String nama, String alamat) {
        Intent i = new Intent(c, MainActivity.class);
        i.putExtra(NAV_LAT, lat);
        i.putExtra(NAV_LON, lon);
        i.putExtra(NAV_NAMA, nama);
        i.putExtra(NAV_ALAMAT, alamat);
        // pakai MainActivity yang sudah ada di back stack (onNewIntent), bukan membuat yang baru
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return i;
    }
}
