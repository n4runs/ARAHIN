package com.example.navimaps;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Helper HTTP sederhana (dipanggil dari background thread). */
final class Net {

    // GANTI dengan nama aplikasi unik + emailmu (wajib untuk kebijakan OSM / Nominatim)
    static final String USER_AGENT = "ARAHIN-KampusProject/1.0 (narunavpg@gmail.com)";

    private Net() {}

    static String get(String url) throws IOException {
        return request("GET", url, null, null, 15000);
    }

    static String get(String url, int readTimeoutMs) throws IOException {
        return request("GET", url, null, null, readTimeoutMs);
    }

    static String postJson(String url, Map<String, String> headers, String body, int readTimeoutMs)
            throws IOException {
        return request("POST", url, headers, body, readTimeoutMs);
    }

    private static String request(String method, String u, Map<String, String> headers, String body,
                                  int readTimeoutMs) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
        c.setRequestMethod(method);
        c.setRequestProperty("User-Agent", USER_AGENT);
        c.setRequestProperty("Accept-Language", "id");
        c.setConnectTimeout(10000);
        c.setReadTimeout(readTimeoutMs);
        if (headers != null) for (Map.Entry<String, String> h : headers.entrySet()) {
            c.setRequestProperty(h.getKey(), h.getValue());
        }
        try {
            if (body != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                try (OutputStream os = c.getOutputStream()) {
                    os.write(body.getBytes(StandardCharsets.UTF_8));
                }
            }
            int code = c.getResponseCode();
            if (code >= 400) {
                String err = read(c.getErrorStream());
                throw new HttpException(code, err);
            }
            return read(c.getInputStream());
        } finally {
            c.disconnect();
        }
    }

    private static String read(InputStream in) throws IOException {
        if (in == null) return "";
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line).append('\n');
            return sb.toString();
        }
    }

    static class HttpException extends IOException {
        final int code;
        final String body;

        HttpException(int code, String body) {
            super("HTTP " + code);
            this.code = code;
            this.body = body;
        }
    }
}
