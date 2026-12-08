package com.example.navimaps;

import java.util.Locale;

/**
 * Model satu side quest (baris tabel "quest").
 * Sebuah quest bisa punya sampai 3 syarat yang diverifikasi sensor:
 *  - tempat  : tiba dalam radius tertentu (GPS)
 *  - langkah : jumlah langkah minimal (sensor langkah)
 *  - arah    : menghadap arah tertentu beberapa detik (kompas)
 * lalu diklaim dengan menggoyang HP (akselerometer).
 */
public class Quest {

    public static final String DITAWARKAN = "ditawarkan"; // hasil generate, belum dipilih
    public static final String AKTIF = "aktif";
    public static final String SELESAI = "selesai";
    public static final String DILEWATI = "dilewati";

    public long id;
    public String judul, deskripsi, mood, tingkat;
    public String tempatNama, tempatAlamat;
    public boolean punyaTempat;
    public double lat, lon;
    public int radius = 40;          // meter
    public int targetLangkah;        // 0 = tanpa syarat langkah
    public int langkah;              // progres langkah tersimpan
    public float arah = -1;          // derajat 0-360, -1 = tanpa syarat arah
    public String arahLabel;         // mis. "Barat (arah sunset)"
    public int xp;
    public String status;
    public long dibuat, mulai, selesai;
    public String catatan;           // pesan AI setelah selesai

    public String emojiTingkat() {
        if ("legendaris".equals(tingkat)) return "🟣";
        if ("langka".equals(tingkat)) return "🔵";
        return "🟢";
    }

    /** Ringkasan syarat untuk ditampilkan di daftar. */
    public String ringkasSyarat() {
        StringBuilder sb = new StringBuilder();
        if (punyaTempat) sb.append("📍 ").append(tempatNama);
        if (targetLangkah > 0) {
            if (sb.length() > 0) sb.append("  •  ");
            sb.append("👣 ").append(String.format(Locale.forLanguageTag("id-ID"), "%,d", targetLangkah));
        }
        if (arah >= 0) {
            if (sb.length() > 0) sb.append("  •  ");
            sb.append("🧭 ").append(arahLabel != null && !arahLabel.isEmpty() ? arahLabel
                    : SensorActivity.namaArah(arah));
        }
        if (sb.length() > 0) sb.append("  •  ");
        sb.append("+").append(xp).append(" XP");
        return sb.toString();
    }
}
