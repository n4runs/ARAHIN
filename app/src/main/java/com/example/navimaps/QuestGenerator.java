package com.example.navimaps;

import android.location.Location;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Pembuat AI Side Quest.
 * 1. Cari tempat NYATA di sekitar GPS (Nominatim, sesuai mood) -> AI tidak mengarang tempat.
 * 2. Ambil cuaca saat ini (Open-Meteo, gratis tanpa API key).
 * 3. Gemini meracik 3 quest dalam JSON: judul, deskripsi, tempat (indeks kandidat), target langkah, arah kompas, XP.
 * Jika AI tidak tersedia, dibuat quest cadangan secara lokal supaya fitur tetap bisa dicoba.
 * Semua method blocking: panggil dari background thread.
 */
public final class QuestGenerator {

    public static final String[] MOOD = {"Santai", "Lapar", "Butuh healing", "Petualang", "Produktif"};
    public static final String[] DURASI = {"15 menit", "30 menit", "1 jam"};
    private static final int[] DURASI_MENIT = {15, 30, 60};

    private static final String SYSTEM =
            "Kamu game master aplikasi ARAHIN yang membuat 'side quest' dunia nyata untuk anak muda Indonesia. "
                    + "Buat TEPAT 3 quest yang seru, aman, dan bisa dilakukan sekarang berdasarkan data yang diberikan. "
                    + "Gaya bahasa santai kekinian (boleh sedikit bahasa gaul), sopan, tanpa emoji berlebihan.\n"
                    + "Aturan:\n"
                    + "- Setiap quest punya minimal satu syarat yang dicek sensor HP: tempat (tiba di lokasi), "
                    + "target_langkah (jumlah langkah), dan/atau arah (menghadap derajat kompas tertentu).\n"
                    + "- 'tempat' HANYA boleh indeks dari daftar kandidat tempat yang diberikan, atau -1 jika tanpa tempat. "
                    + "Jangan mengarang tempat.\n"
                    + "- Variasikan: satu quest ke tempat, satu quest langkah/eksplorasi bebas, satu quest yang memakai arah "
                    + "kompas (mis. menghadap barat untuk sunset jika sore, menghadap kiblat ±295°, atau menghadap utara "
                    + "untuk foto). Sesuaikan dengan jam & cuaca (hindari quest luar ruangan lama saat hujan).\n"
                    + "- target_langkah realistis untuk durasi (±80 langkah per menit jalan santai), 0 jika tidak perlu.\n"
                    + "- arah: angka 0-359 atau -1. arah_label: penjelasan singkat, mis. \"Barat — arah matahari terbenam\".\n"
                    + "- xp 20-120 sesuai tingkat kesulitan; tingkat: \"biasa\", \"langka\", atau \"legendaris\".\n"
                    + "- judul maksimal 40 karakter, deskripsi maksimal 150 karakter berisi apa yang harus dilakukan.\n"
                    + "Format jawaban JSON: {\"quests\":[{\"judul\":\"\",\"deskripsi\":\"\",\"tempat\":-1,"
                    + "\"target_langkah\":0,\"arah\":-1,\"arah_label\":\"\",\"xp\":50,\"tingkat\":\"biasa\"}]}";

    public static class Kandidat {
        String nama, jenis, alamat;
        double lat, lon;
        float jarak;
    }

    private QuestGenerator() {}

    public static int menit(int durasiIndex) {
        return DURASI_MENIT[Math.max(0, Math.min(DURASI_MENIT.length - 1, durasiIndex))];
    }

    /** Kategori tempat (kata kunci Nominatim) per mood. */
    private static String[] kategori(String mood) {
        switch (mood) {
            case "Lapar": return new String[]{"restaurant", "fast food"};
            case "Butuh healing": return new String[]{"park", "cafe"};
            case "Petualang": return new String[]{"museum", "park"};
            case "Produktif": return new String[]{"library", "cafe"};
            default: return new String[]{"cafe", "park"};
        }
    }

    public static List<Quest> buat(Location me, String mood, int durasiIndex, String namaUser) throws Exception {
        int menit = menit(durasiIndex);
        int radius = Math.max(500, Math.min(3000, menit * 40)); // sekali jalan ≈ separuh durasi

        List<Kandidat> kandidat = cariTempat(me, kategori(mood), radius);
        String cuaca = cuaca(me);
        String jam = new SimpleDateFormat("EEEE HH.mm", Locale.forLanguageTag("id-ID")).format(new Date());

        if (!GeminiClient.isConfigured()) return cadangan(kandidat, mood, menit);

        StringBuilder p = new StringBuilder();
        p.append("Mood pengguna: ").append(mood).append('\n')
                .append("Waktu luang: ").append(menit).append(" menit\n")
                .append("Hari & jam sekarang: ").append(jam).append('\n')
                .append("Cuaca: ").append(cuaca).append('\n');
        if (namaUser != null && !namaUser.isEmpty()) p.append("Nama pengguna: ").append(namaUser).append('\n');
        p.append("Kandidat tempat di sekitar (indeks. nama — jenis — jarak):\n");
        if (kandidat.isEmpty()) p.append("(tidak ada; buat quest tanpa tempat, tempat = -1)\n");
        for (int i = 0; i < kandidat.size(); i++) {
            Kandidat k = kandidat.get(i);
            p.append(i).append(". ").append(k.nama).append(" — ").append(k.jenis).append(" — ")
                    .append(TempatAdapter.formatJarak(k.jarak)).append('\n');
        }

        JSONObject ai;
        try {
            ai = GeminiClient.askJson(SYSTEM, p.toString());
        } catch (GeminiClient.AiException e) {
            List<Quest> fb = cadangan(kandidat, mood, menit);
            for (Quest q : fb) q.catatan = "AI sedang tidak tersedia (" + e.getMessage() + "), ini quest cadangan.";
            return fb;
        }

        JSONArray arr = ai.optJSONArray("quests");
        List<Quest> out = new ArrayList<>();
        for (int i = 0; arr != null && i < arr.length() && out.size() < 3; i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Quest q = baru(mood);
            q.judul = potong(o.optString("judul", "Side Quest"), 48);
            q.deskripsi = potong(o.optString("deskripsi", ""), 180);
            int idx = o.optInt("tempat", -1);
            if (idx >= 0 && idx < kandidat.size()) pasangTempat(q, kandidat.get(idx));
            q.targetLangkah = Math.max(0, Math.min(8000, o.optInt("target_langkah", 0)));
            double arah = o.optDouble("arah", -1);
            if (!Double.isNaN(arah) && arah >= 0 && arah < 360) {
                q.arah = (float) arah;
                q.arahLabel = potong(o.optString("arah_label", SensorActivity.namaArah(q.arah)), 40);
            }
            q.xp = Math.max(20, Math.min(120, o.optInt("xp", 50)));
            String t = o.optString("tingkat", "biasa");
            q.tingkat = t.equals("langka") || t.equals("legendaris") ? t : "biasa";
            if (!q.punyaTempat && q.targetLangkah == 0 && q.arah < 0) q.targetLangkah = 500; // wajib ada syarat
            out.add(q);
        }
        return out.isEmpty() ? cadangan(kandidat, mood, menit) : out;
    }

    /** Pesan selamat singkat dari AI setelah quest selesai. */
    public static String ucapanSelesai(Quest q, int streak) {
        String fallback = "Quest \"" + q.judul + "\" beres! +" + q.xp + " XP. Lanjut quest berikutnya? 🔥";
        if (!GeminiClient.isConfigured()) return fallback;
        try {
            return GeminiClient.ask(
                    "Kamu game master ARAHIN. Tulis ucapan selamat singkat (maks 2 kalimat, bahasa santai kekinian, "
                            + "satu emoji) untuk pemain yang baru menyelesaikan side quest. Tanpa markdown.",
                    "Quest: " + q.judul + "\nDeskripsi: " + q.deskripsi + "\nLangkah: " + q.langkah
                            + "\nXP: " + q.xp + "\nStreak harian: " + streak + " hari");
        } catch (GeminiClient.AiException e) {
            return fallback;
        }
    }

    // ---------------------------------------------------------------- data pendukung

    private static List<Kandidat> cariTempat(Location me, String[] kat, int radius) {
        List<Kandidat> out = new ArrayList<>();
        double dLat = radius / 111320.0;
        double dLon = radius / (111320.0 * Math.cos(Math.toRadians(me.getLatitude())));
        for (int i = 0; i < kat.length; i++) {
            try {
                if (i > 0) Thread.sleep(1100); // kebijakan Nominatim: maks 1 permintaan/detik
                String url = "https://nominatim.openstreetmap.org/search?format=jsonv2&limit=15&bounded=1"
                        + "&accept-language=id"
                        + String.format(Locale.US, "&viewbox=%.5f,%.5f,%.5f,%.5f",
                        me.getLongitude() - dLon, me.getLatitude() + dLat,
                        me.getLongitude() + dLon, me.getLatitude() - dLat)
                        + "&q=" + URLEncoder.encode(kat[i], "UTF-8");
                JSONArray arr = new JSONArray(Net.get(url));
                for (int j = 0; j < arr.length(); j++) {
                    JSONObject o = arr.getJSONObject(j);
                    String nama = o.optString("name", "");
                    if (nama.isEmpty()) continue;
                    Kandidat k = new Kandidat();
                    k.nama = nama;
                    k.jenis = o.optString("type", kat[i]).replace('_', ' ');
                    k.alamat = o.optString("display_name", "");
                    k.lat = Double.parseDouble(o.getString("lat"));
                    k.lon = Double.parseDouble(o.getString("lon"));
                    float[] d = new float[1];
                    Location.distanceBetween(me.getLatitude(), me.getLongitude(), k.lat, k.lon, d);
                    k.jarak = d[0];
                    boolean dup = false;
                    for (Kandidat x : out) if (x.nama.equals(k.nama)) dup = true;
                    if (!dup && k.jarak > 30) out.add(k); // abaikan tempat yang sudah di posisi pengguna
                }
            } catch (Exception ignored) {
                // satu kategori gagal tidak masalah
            }
        }
        out.sort((a, b) -> Float.compare(a.jarak, b.jarak));
        return out.size() > 10 ? new ArrayList<>(out.subList(0, 10)) : out;
    }

    /** Cuaca saat ini dari Open-Meteo. */
    public static String cuaca(Location me) {
        try {
            String url = String.format(Locale.US, "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f"
                    + "&current=temperature_2m,weather_code,is_day&timezone=auto", me.getLatitude(), me.getLongitude());
            JSONObject cur = new JSONObject(Net.get(url, 10000)).getJSONObject("current");
            int code = cur.optInt("weather_code", 0);
            String desk;
            if (code == 0) desk = "cerah";
            else if (code <= 3) desk = "berawan";
            else if (code <= 48) desk = "berkabut";
            else if (code <= 67) desk = "hujan";
            else if (code <= 82) desk = "hujan deras";
            else desk = "badai petir";
            return String.format(Locale.US, "%.0f°C, %s, %s", cur.optDouble("temperature_2m", 0), desk,
                    cur.optInt("is_day", 1) == 1 ? "siang" : "malam");
        } catch (Exception e) {
            return "tidak diketahui";
        }
    }

    private static Quest baru(String mood) {
        Quest q = new Quest();
        q.mood = mood;
        q.status = Quest.DITAWARKAN;
        q.dibuat = System.currentTimeMillis();
        q.tingkat = "biasa";
        return q;
    }

    private static void pasangTempat(Quest q, Kandidat k) {
        q.punyaTempat = true;
        q.tempatNama = k.nama;
        q.tempatAlamat = k.alamat;
        q.lat = k.lat;
        q.lon = k.lon;
        q.radius = k.jenis.contains("park") || k.jenis.contains("taman") ? 80 : 45;
    }

    /** Quest lokal tanpa AI (dipakai saat API key kosong / AI gagal). */
    private static List<Quest> cadangan(List<Kandidat> kandidat, String mood, int menit) {
        List<Quest> out = new ArrayList<>();
        if (!kandidat.isEmpty()) {
            Quest a = baru(mood);
            Kandidat k = kandidat.get(0);
            pasangTempat(a, k);
            a.judul = "Mampir Bentar ke " + potong(k.nama, 24);
            a.deskripsi = "Jalan ke " + k.nama + " (" + TempatAdapter.formatJarak(k.jarak)
                    + "), check-in di sana, lalu goyang HP buat klaim.";
            a.xp = 60;
            out.add(a);
        }
        Quest b = baru(mood);
        b.judul = "Langkah Healing";
        b.targetLangkah = Math.max(500, Math.min(4000, menit * 50));
        b.deskripsi = "Jalan santai " + b.targetLangkah + " langkah ke mana pun kakimu mau. Lihat sekitar, jangan lihat HP terus.";
        b.xp = 40;
        out.add(b);

        Quest c = baru(mood);
        c.judul = "Main Character Moment";
        c.arah = 270;
        c.arahLabel = "Barat — arah matahari terbenam";
        c.targetLangkah = 300;
        c.deskripsi = "Jalan 300 langkah, lalu berdiri menghadap barat 3 detik. Ambil foto langitnya.";
        c.xp = 50;
        c.tingkat = "langka";
        out.add(c);
        return out;
    }

    private static String potong(String s, int max) {
        s = s == null ? "" : s.trim();
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }
}
