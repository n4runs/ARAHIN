package com.example.navimaps;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

/**
 * Klien minimal untuk Google Gemini API (REST generateContent).
 * API key diambil dari local.properties -> BuildConfig.GEMINI_API_KEY.
 * Semua method bersifat blocking: panggil dari background thread.
 */
final class GeminiClient {

    private static final String TAG = "GeminiClient";

    /** Model cadangan yang terakhir berhasil, dipakai lebih dulu selama {@link #preferredUntil}. */
    private static volatile String preferred;
    private static volatile long preferredUntil;

    private static final String ENDPOINT =
            "https://generativelanguage.googleapis.com/v1beta/models/%s:generateContent";

    /** Satu giliran percakapan. role = "user" atau "model". */
    static class Turn {
        final String role, text;

        Turn(String role, String text) {
            this.role = role;
            this.text = text;
        }
    }

    static class AiException extends Exception {
        AiException(String msg) {
            super(msg);
        }
    }

    private GeminiClient() {}

    static boolean isConfigured() {
        return !BuildConfig.GEMINI_API_KEY.trim().isEmpty();
    }

    /** Satu pertanyaan, jawaban teks biasa. */
    static String ask(String system, String prompt) throws AiException {
        return generate(system, Collections.singletonList(new Turn("user", prompt)), false);
    }

    /** Satu pertanyaan, jawaban dipaksa berformat JSON. */
    static JSONObject askJson(String system, String prompt) throws AiException {
        String raw = generate(system, Collections.singletonList(new Turn("user", prompt)), true);
        try {
            // jaga-jaga jika model membungkus dengan ```json ... ```
            int a = raw.indexOf('{'), b = raw.lastIndexOf('}');
            return new JSONObject(a >= 0 && b > a ? raw.substring(a, b + 1) : raw);
        } catch (Exception e) {
            throw new AiException("Jawaban AI tidak bisa dibaca");
        }
    }

    /** Percakapan multi-giliran (untuk fitur chat). */
    static String chat(String system, List<Turn> history) throws AiException {
        return generate(system, history, false);
    }

    private static String generate(String system, List<Turn> turns, boolean json) throws AiException {
        if (!isConfigured()) {
            throw new AiException("API key Gemini belum diisi. Tambahkan GEMINI_API_KEY di local.properties.");
        }
        try {
            JSONObject body = new JSONObject();
            if (system != null && !system.isEmpty()) {
                body.put("system_instruction", new JSONObject()
                        .put("parts", new JSONArray().put(new JSONObject().put("text", system))));
            }
            JSONArray contents = new JSONArray();
            for (Turn t : turns) {
                contents.put(new JSONObject()
                        .put("role", t.role)
                        .put("parts", new JSONArray().put(new JSONObject().put("text", t.text))));
            }
            body.put("contents", contents);
            JSONObject gen = new JSONObject().put("temperature", json ? 0.2 : 0.7);
            if (json) gen.put("responseMimeType", "application/json");
            body.put("generationConfig", gen);

            String res = postWithRetry(body.toString());

            JSONObject root = new JSONObject(res);
            JSONArray cands = root.optJSONArray("candidates");
            if (cands == null || cands.length() == 0) {
                throw new AiException("AI tidak memberi jawaban (mungkin diblokir filter keamanan)");
            }
            JSONArray parts = cands.getJSONObject(0).optJSONObject("content") != null
                    ? cands.getJSONObject(0).getJSONObject("content").optJSONArray("parts") : null;
            StringBuilder sb = new StringBuilder();
            if (parts != null) for (int i = 0; i < parts.length(); i++) {
                JSONObject p = parts.getJSONObject(i);
                if (p.optBoolean("thought", false)) continue; // lewati "pikiran" model
                sb.append(p.optString("text", ""));
            }
            String out = sb.toString().trim();
            if (out.isEmpty()) throw new AiException("Jawaban AI kosong");
            return out;
        } catch (AiException e) {
            throw e;
        } catch (Net.HttpException e) {
            if (e.code == 403 || (e.code == 400 && e.body != null && e.body.contains("API_KEY"))) {
                throw new AiException("API key Gemini tidak valid (HTTP " + e.code + ")");
            }
            if (e.code == 400) throw new AiException("Permintaan ke AI ditolak (HTTP 400)");
            if (e.code == 404) throw new AiException("Model Gemini tidak ditemukan: " + BuildConfig.GEMINI_MODEL);
            if (e.code == 429) throw new AiException("Kuota Gemini habis, coba lagi sebentar");
            if (e.code >= 500) throw new AiException("Server Gemini sedang sibuk (HTTP " + e.code + "). Coba lagi sebentar.");
            throw new AiException("Server AI error (HTTP " + e.code + ")");
        } catch (java.net.SocketTimeoutException e) {
            throw new AiException("Server Gemini lambat merespons (timeout). Coba lagi sebentar.");
        } catch (IOException e) {
            Log.w(TAG, "Gagal terhubung", e);
            throw new AiException("Tidak bisa terhubung ke AI. Periksa koneksi internet.");
        } catch (Exception e) {
            Log.w(TAG, "Gagal memproses jawaban", e);
            throw new AiException("Gagal memproses jawaban AI");
        }
    }

    /**
     * Kirim permintaan dengan percobaan ulang.
     * - 500/502/503/504 (server sibuk/overloaded): ulangi sampai 2x dengan jeda bertambah, lalu coba model cadangan.
     * - 404 (model tidak ada) / 429 (kuota model habis): langsung coba model cadangan (kuota tiap model terpisah).
     */
    private static String postWithRetry(String body) throws Exception {
        // Model cadangan (dicek Desember 2026: gemini-2.5-flash sudah tidak tersedia untuk pengguna baru)
        List<String> models = new java.util.ArrayList<>(java.util.Arrays.asList(
                BuildConfig.GEMINI_MODEL, "gemini-flash-lite-latest", "gemini-3.5-flash-lite"));
        // Model cadangan yang baru saja berhasil dicoba lebih dulu (10 menit), supaya tidak menunggu model yang sibuk lagi
        if (preferred != null && System.currentTimeMillis() < preferredUntil) {
            models.remove(preferred);
            models.add(0, preferred);
        }
        IOException last = null;
        for (String model : models) {
            if (model == null || model.isEmpty()) continue;
            String url = String.format(ENDPOINT, model);
            for (int attempt = 0; attempt < 2; attempt++) {
                try {
                    String res = Net.postJson(url,
                            Collections.singletonMap("x-goog-api-key", BuildConfig.GEMINI_API_KEY.trim()),
                            body, 20000);
                    boolean utama = model.equals(BuildConfig.GEMINI_MODEL);
                    preferred = utama ? null : model;
                    preferredUntil = utama ? 0 : System.currentTimeMillis() + 10 * 60 * 1000L;
                    return res;
                } catch (Net.HttpException e) {
                    last = e;
                    Log.w(TAG, model + " -> HTTP " + e.code);
                    boolean busy = e.code == 500 || e.code == 502 || e.code == 503 || e.code == 504;
                    if (busy && attempt < 1) {
                        Thread.sleep(1000L); // coba sekali lagi, lalu pindah model
                        continue;
                    }
                    if (busy || e.code == 404 || e.code == 429) break; // ganti ke model berikutnya
                    throw e; // 400/403 dll: bukan masalah sementara
                } catch (IOException e) {
                    // Saat server sangat sibuk, koneksi kadang menggantung lalu timeout/putus (bukan HTTP 503).
                    // Perlakukan sama seperti "sibuk": coba sekali lagi, lalu pindah ke model cadangan.
                    last = e;
                    Log.w(TAG, model + " -> " + e.getClass().getSimpleName() + ": " + e.getMessage());
                    break; // timeout/putus: langsung pindah ke model berikutnya
                }
            }
        }
        throw last != null ? last : new IOException("Tidak ada model Gemini yang bisa dipakai");
    }
}
