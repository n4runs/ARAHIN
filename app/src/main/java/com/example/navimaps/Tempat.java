package com.example.navimaps;

/** Model data satu tempat favorit (baris tabel "tempat"). */
public class Tempat {

    public static final String[] KATEGORI = {
            "Umum", "Rumah", "Kampus", "Kantor", "Makan", "Kopi", "Belanja",
            "Ibadah", "Kesehatan", "Wisata", "Parkir"};

    public long id;
    public String nama, kategori, alamat, catatan, telepon;
    public double lat, lon;
    public long dibuat;

    /** Ikon kecil per kategori (emoji supaya ringan, tanpa aset gambar tambahan). */
    public static String emoji(String kategori) {
        if (kategori == null) return "📍";
        switch (kategori) {
            case "Rumah": return "🏠";
            case "Kampus": return "🎓";
            case "Kantor": return "🏢";
            case "Makan": return "🍽";
            case "Kopi": return "☕";
            case "Belanja": return "🛒";
            case "Ibadah": return "🕌";
            case "Kesehatan": return "🏥";
            case "Wisata": return "🏞";
            case "Parkir": return "🅿";
            default: return "📍";
        }
    }
}
