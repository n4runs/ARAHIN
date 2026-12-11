package com.example.navimaps;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Satu aktivitas "Rekam Jalan" (tabel "aktivitas") beserta titik GPS-nya (tabel "titik").
 * Jarak dari GPS, langkah dari sensor langkah, durasi = waktu bergerak (tanpa saat dijeda).
 */
public class Aktivitas {
    public static final String REKAM = "rekam";     // sedang direkam (atau terputus sebelum selesai)
    public static final String SELESAI = "selesai";

    public long id;
    public String nama, status, sumberLangkah;
    public long mulai, selesai; // epoch ms
    public long durasi;         // detik bergerak
    public double jarak;        // meter
    public int langkah;
    /** Jejak ringkas untuk pratinjau daftar: "lat,lon;lat,lon;..." (maks. ~120 titik). */
    public String jejak;

    /** Satu titik GPS yang diterima saat merekam. */
    public static class Titik {
        public double lat, lon, alt;
        public long waktu;      // epoch ms
        public double jarak;    // jarak kumulatif sejak mulai (m)
        public long durasi;     // waktu bergerak kumulatif saat titik ini (detik)

        public Titik() {
        }

        public Titik(double lat, double lon, double alt, long waktu, double jarak, long durasi) {
            this.lat = lat;
            this.lon = lon;
            this.alt = alt;
            this.waktu = waktu;
            this.jarak = jarak;
            this.durasi = durasi;
        }
    }

    // ---------------------------------------------------------------- angka turunan

    /** Pace rata-rata dalam detik per km; 0 jika jarak terlalu pendek. */
    public long paceDetikPerKm() {
        return pace(durasi, jarak);
    }

    public static long pace(long detik, double meter) {
        return meter < 30 ? 0 : Math.round(detik / (meter / 1000.0));
    }

    /** Kadens: langkah per menit. */
    public int kadens() {
        return durasi < 10 ? 0 : Math.round(langkah * 60f / durasi);
    }

    /** Panjang langkah rata-rata (m). */
    public double panjangLangkah() {
        return langkah < 10 ? 0 : jarak / langkah;
    }

    public double kecepatanKmj() {
        return durasi <= 0 ? 0 : jarak / durasi * 3.6;
    }

    // ---------------------------------------------------------------- format

    private static final Locale ID = Locale.forLanguageTag("id-ID");

    /** "9:41" (menit:detik per km) atau "–" bila belum ada. */
    public static String formatPace(long detikPerKm) {
        if (detikPerKm <= 0 || detikPerKm > 99 * 60) return "–";
        return String.format(Locale.US, "%d:%02d", detikPerKm / 60, detikPerKm % 60);
    }

    /** "1:02:05" atau "12:05". */
    public static String formatWaktu(long detik) {
        long j = detik / 3600, m = (detik % 3600) / 60, s = detik % 60;
        return j > 0 ? String.format(Locale.US, "%d:%02d:%02d", j, m, s)
                : String.format(Locale.US, "%02d:%02d", m, s);
    }

    /** "1,24" (km, 2 desimal). */
    public static String formatKm(double meter) {
        return String.format(ID, "%.2f", meter / 1000.0);
    }

    /**
     * Nama otomatis dari jam mulai & gerakan, mis. "Jalan Pagi", "Lari Sore", "Bersepeda Malam".
     * Lari: pace di bawah 7 mnt/km. Sepeda: di atas 12 km/j dengan kadens langkah rendah.
     */
    public static String namaOtomatis(long mulai, double jarak, long durasi, int langkah) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(mulai);
        int h = c.get(Calendar.HOUR_OF_DAY);
        String waktu = h >= 4 && h < 10 ? "Pagi" : h < 15 && h >= 10 ? "Siang" : h >= 15 && h < 18 ? "Sore" : "Malam";
        double kmj = durasi <= 0 ? 0 : jarak / durasi * 3.6;
        float spm = durasi < 10 ? 0 : langkah * 60f / durasi;
        long pace = pace(durasi, jarak);
        String jenis = "Jalan";
        if (kmj > 12 && spm < 60) jenis = "Bersepeda";
        else if (pace > 0 && pace < 7 * 60) jenis = "Lari";
        return jenis + " " + waktu;
    }

    // ---------------------------------------------------------------- jejak ringkas

    /** Kurangi titik menjadi maks. {@code max} titik (diambil merata), lalu jadikan teks. */
    public static String encodeJejak(List<Titik> pts, int max) {
        StringBuilder sb = new StringBuilder();
        int n = pts.size(), m = Math.min(n, max);
        for (int k = 0; k < m; k++) {
            // indeks diambil merata dari titik pertama sampai titik terakhir
            int i = m == 1 ? 0 : (int) Math.round(k * (n - 1) / (double) (m - 1));
            Titik t = pts.get(i);
            if (sb.length() > 0) sb.append(';');
            sb.append(String.format(Locale.US, "%.5f,%.5f", t.lat, t.lon));
        }
        return sb.toString();
    }

    /** Kebalikan {@link #encodeJejak}: daftar {lat, lon}. */
    public static List<double[]> decodeJejak(String s) {
        List<double[]> out = new ArrayList<>();
        if (s == null || s.isEmpty()) return out;
        for (String p : s.split(";")) {
            int k = p.indexOf(',');
            if (k <= 0) continue;
            try {
                out.add(new double[]{Double.parseDouble(p.substring(0, k)), Double.parseDouble(p.substring(k + 1))});
            } catch (NumberFormatException ignored) {
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- split per km

    /** Satu split: jarak ruas (m) dan waktunya (detik). Ruas terakhir bisa kurang dari 1 km. */
    public static class Split {
        public final double meter;
        public final long detik;

        Split(double meter, long detik) {
            this.meter = meter;
            this.detik = detik;
        }

        public long pace() {
            return Aktivitas.pace(detik, meter);
        }
    }

    /** Hitung split per km dari titik (waktu persis tiap km diinterpolasi di antara dua titik). */
    public static List<Split> splits(List<Titik> pts) {
        List<Split> out = new ArrayList<>();
        if (pts.size() < 2) return out;
        double prevKmT = 0; // waktu bergerak saat km sebelumnya tercapai
        int km = 1;
        for (int i = 1; i < pts.size(); i++) {
            Titik a = pts.get(i - 1), b = pts.get(i);
            while (b.jarak >= km * 1000.0 && a.jarak < km * 1000.0 + 1e-9) {
                double f = b.jarak == a.jarak ? 1 : (km * 1000.0 - a.jarak) / (b.jarak - a.jarak);
                double t = a.durasi + f * (b.durasi - a.durasi);
                out.add(new Split(1000, Math.round(t - prevKmT)));
                prevKmT = t;
                km++;
            }
        }
        Titik end = pts.get(pts.size() - 1);
        double sisa = end.jarak - (km - 1) * 1000.0;
        if (sisa >= 50) out.add(new Split(sisa, Math.round(end.durasi - prevKmT)));
        return out;
    }
}
