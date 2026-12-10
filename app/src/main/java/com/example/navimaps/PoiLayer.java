package com.example.navimaps;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;
import org.osmdroid.util.BoundingBox;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.FolderOverlay;
import org.osmdroid.views.overlay.Marker;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;

/**
 * Lapisan "Point of Interest" ala Google Maps: ikon bulat berwarna per kategori (makan, belanja,
 * kesehatan, bank, ibadah, sekolah, SPBU, hotel, wisata, taman) + nama tempat saat zoom dekat.
 * Data dari OpenStreetMap lewat Overpass API (beberapa server cadangan), lalu Nominatim jika semua gagal.
 * Diperbarui otomatis saat peta digeser/di-zoom, hanya pada zoom >= 15.5 agar tidak terlalu ramai.
 * Hasil unduhan disimpan permanen di SQLite (PoiDb), jadi area yang pernah dibuka langsung tampil
 * saat aplikasi dibuka lagi, juga tanpa internet.
 */
public class PoiLayer {

    public static class Poi {
        public String nama, kategori, alamat;
        public double lat, lon;
    }

    public interface OnPoiClick {
        void onPoiClick(Poi p);
    }

    /** true = POI di layar sedang diunduh dan belum ada yang bisa ditampilkan (tampilkan indikator kecil). */
    public interface OnLoading {
        void onPoiLoading(boolean loading);
    }

    /** Gaya per kategori: emoji, warna lingkaran, label. */
    private static final Map<String, Object[]> GAYA = new HashMap<>();

    static {
        GAYA.put("makan", new Object[]{"🍴", 0xFFFF9F1C, "Tempat makan"});
        GAYA.put("kafe", new Object[]{"☕", 0xFFFFB86B, "Kafe"});
        GAYA.put("belanja", new Object[]{"🛒", 0xFF4D9FFF, "Belanja"});
        GAYA.put("kesehatan", new Object[]{"✚", 0xFFFF3864, "Kesehatan"});
        GAYA.put("apotek", new Object[]{"💊", 0xFFFF5C8A, "Apotek"});
        GAYA.put("bank", new Object[]{"🏦", 0xFFB26BFF, "Bank / ATM"});
        GAYA.put("ibadah", new Object[]{"🕌", 0xFF9AA8D0, "Tempat ibadah"});
        GAYA.put("sekolah", new Object[]{"🎓", 0xFFFFD166, "Pendidikan"});
        GAYA.put("spbu", new Object[]{"⛽", 0xFF4DD2FF, "SPBU"});
        GAYA.put("hotel", new Object[]{"🛏", 0xFFFF6AD5, "Penginapan"});
        GAYA.put("wisata", new Object[]{"📷", 0xFF00FF9F, "Wisata"});
        GAYA.put("taman", new Object[]{"🌳", 0xFF5BE37D, "Taman"});
        GAYA.put("umum", new Object[]{"◆", 0xFF8FA3C8, "Tempat"});
    }

    private static final String[] OVERPASS = {
            "https://overpass-api.de/api/interpreter",
            "https://maps.mail.ru/osm/tools/overpass/api/interpreter",
            "https://overpass.private.coffee/api/interpreter",
    };

    private static final double MIN_ZOOM = 15.5, LABEL_ZOOM = 17.0;
    /** Area yang diunduh dalam 7 hari terakhir tidak diunduh ulang. */
    private static final long SEGAR_MS = 7L * 24 * 3600 * 1000;
    /** Batas penanda di sekitar layar (lebih dari ini membuat peta berat). */
    private static final int MAKS_TAMPIL = 300;

    private final Context ctx;
    private final MapView map;
    private final ExecutorService io;
    private final PoiDb db;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final FolderOverlay folder = new FolderOverlay();
    private final List<Poi> pois = new ArrayList<>();
    private final OnPoiClick onClick;

    private OnLoading loadingListener;
    private Runnable stateListener;
    private boolean updatedOnce, firstReadDone;
    private boolean enabled = true, loading, reading, readAgain, labelsShown;
    private boolean onScreen;          // zoom cukup dekat sehingga POI ditampilkan
    private boolean loadingReported;   // status terakhir yang dikirim ke loadingListener
    private double builtZoom;
    private BoundingBox shownBox;   // area yang isinya sedang ada di `pois` (dibaca dari database)
    private BoundingBox fetchedBox; // area segar di database yang menutupi layar -> tidak perlu internet
    private long lastFetch;

    public PoiLayer(Context ctx, MapView map, ExecutorService io, OnPoiClick onClick) {
        this.ctx = ctx;
        this.map = map;
        this.io = io;
        this.onClick = onClick;
        this.db = new PoiDb(ctx.getApplicationContext());
        folder.setName("poi");
        map.getOverlays().add(Math.min(1, map.getOverlays().size()), folder);
        io.execute(() -> {
            try {
                db.bersihkan();
            } catch (Exception ignored) {
            }
            //noinspection ResultOfMethodCallIgnored
            new java.io.File(ctx.getCacheDir(), "poi_cache.json").delete(); // cache versi lama
        });
        // tampilkan POI tersimpan begitu ukuran peta sudah diketahui
        map.addOnFirstLayoutListener((v, l, t, r, b) -> update());
    }

    /** true setelah close(): hasil baca/unduh yang datang terlambat diabaikan (peta sudah dilepas). */
    private volatile boolean closed;

    /** Panggil di onDestroy(). */
    public void close() {
        closed = true;
        ui.removeCallbacksAndMessages(null);
        try {
            db.close();
        } catch (Exception ignored) {
        }
    }

    public void setEnabled(boolean on) {
        enabled = on;
        folder.setEnabled(on);
        if (on) update();
        map.invalidate();
        reportLoading();
    }

    public void setOnLoadingListener(OnLoading l) {
        loadingListener = l;
    }

    /**
     * Indikator hanya perlu saat pengguna benar-benar menunggu: sedang mengunduh, POI sedang ditampilkan
     * (aktif & zoom cukup dekat), dan belum ada satu pun POI tersimpan di sekitar layar.
     */
    private void reportLoading() {
        boolean show = loading && enabled && onScreen && pois.isEmpty();
        if (show != loadingReported) {
            loadingReported = show;
            if (loadingListener != null) loadingListener.onPoiLoading(show);
        }
        if (stateListener != null) stateListener.run();
    }

    /** Dipanggil setiap kali {@link #isSettled()} mungkin berubah (dipakai layar pembuka). */
    public void setOnStateListener(Runnable r) {
        stateListener = r;
    }

    /**
     * true jika tidak ada lagi yang perlu ditunggu untuk layar saat ini: POI tersimpan sudah tampil,
     * atau POI memang tidak ditampilkan (dimatikan / zoom terlalu jauh), atau tidak sedang mengunduh
     * untuk area yang masih kosong.
     */
    public boolean isSettled() {
        if (!updatedOnce) return false;
        if (!enabled || !onScreen) return true;
        return firstReadDone && !reading && !(loading && pois.isEmpty());
    }

    public boolean isEnabled() {
        return enabled;
    }

    public static String labelKategori(String k) {
        Object[] g = GAYA.get(k);
        return g != null ? (String) g[2] : "Tempat";
    }

    /** Warna neon kategori (dipakai juga di daftar hasil pencarian & chip). */
    public static int warnaKategori(String k) {
        Object[] g = GAYA.containsKey(k) ? GAYA.get(k) : GAYA.get("umum");
        return (int) g[1];
    }

    public static String simbolKategori(String k) {
        Object[] g = GAYA.containsKey(k) ? GAYA.get(k) : GAYA.get("umum");
        return (String) g[0];
    }

    /** Dipanggil (dengan jeda) setiap peta digeser atau di-zoom. */
    public void update() {
        if (closed) return;
        updatedOnce = true;
        if (!enabled) {
            reportLoading();
            return;
        }
        double zoom = map.getZoomLevelDouble();
        boolean visible = zoom >= MIN_ZOOM;
        folder.setEnabled(visible);
        onScreen = visible;
        reportLoading();
        if (!visible) {
            map.invalidate();
            return;
        }
        boolean wantLabels = zoom >= LABEL_ZOOM;
        // tampil/sembunyikan nama, atau hitung ulang tabrakan label saat zoom berubah
        if (wantLabels != labelsShown || (wantLabels && Math.abs(zoom - builtZoom) >= 0.4)) rebuildMarkers();

        BoundingBox view = map.getBoundingBox();
        if (contains(shownBox, view) && contains(fetchedBox, view)) return;
        readFromDb(view);
    }

    private static boolean contains(BoundingBox outer, BoundingBox inner) {
        return outer != null
                && outer.getLatNorth() >= inner.getLatNorth() && outer.getLatSouth() <= inner.getLatSouth()
                && outer.getLonEast() >= inner.getLonEast() && outer.getLonWest() <= inner.getLonWest();
    }

    /**
     * Langkah 1: baca POI di sekitar layar dari database (cepat, tanpa internet) lalu tampilkan.
     * Langkah 2: jika area ini belum pernah diunduh atau sudah lebih dari 7 hari, unduh dari internet.
     */
    private void readFromDb(BoundingBox view) {
        if (reading) {
            readAgain = true; // peta digeser lagi saat sedang membaca -> baca ulang sesudahnya
            return;
        }
        reading = true;
        final BoundingBox box = view.increaseByScale(1.5f);
        final long sejak = System.currentTimeMillis() - SEGAR_MS;
        io.execute(() -> {
            List<Poi> list = null;
            BoundingBox area = null;
            try {
                list = db.ambil(box, MAKS_TAMPIL);
                area = db.areaYangMenutupi(view, sejak);
            } catch (Exception ignored) {
            }
            final List<Poi> found = list;
            final BoundingBox fresh = area;
            ui.post(() -> {
                if (closed) return;
                reading = false;
                firstReadDone = true;
                if (found != null) {
                    shownBox = box;
                    fetchedBox = fresh;
                    pois.clear();
                    pois.addAll(found);
                    rebuildMarkers();
                }
                if (readAgain) {
                    readAgain = false;
                    readFromDb(map.getBoundingBox());
                } else if (fresh == null) {
                    maybeFetch(view);
                }
                reportLoading();
            });
        });
    }

    private void maybeFetch(BoundingBox view) {
        long now = System.currentTimeMillis();
        if (loading || now - lastFetch < 2500) return;
        fetch(view.increaseByScale(1.5f));
    }

    private void fetch(BoundingBox box) {
        loading = true;
        lastFetch = System.currentTimeMillis();
        reportLoading();
        io.execute(() -> {
            List<Poi> res = null;
            boolean lengkap = true; // Overpass = semua kategori; Nominatim = sebagian saja
            try {
                res = fromOverpass(box);
            } catch (Exception ignored) {
            }
            if (res == null) {
                lengkap = false;
                try {
                    res = fromNominatim(box);
                } catch (Exception ignored) {
                }
            }
            final List<Poi> out = res;
            boolean saved = false;
            if (out != null) {
                try {
                    db.simpanArea(box, out, lengkap);
                    saved = true;
                } catch (Exception ignored) {
                }
            }
            final boolean inDb = saved;
            ui.post(() -> {
                if (closed) return;
                loading = false;
                reportLoading();
                if (out == null) return;
                if (inDb) {
                    // tampilkan gabungan dari database (area ini + area tetangga yang pernah dibuka)
                    shownBox = null;
                    readFromDb(map.getBoundingBox());
                } else {
                    shownBox = box;
                    fetchedBox = box;
                    pois.clear();
                    pois.addAll(out);
                    rebuildMarkers();
                }
            });
        });
    }

    private void rebuildMarkers() {
        labelsShown = map.getZoomLevelDouble() >= LABEL_ZOOM;
        builtZoom = map.getZoomLevelDouble();
        folder.getItems().clear();
        // Penghindar tabrakan label (seperti Google Maps): label hanya digambar jika tidak menimpa label lain
        List<android.graphics.RectF> terpakai = new ArrayList<>();
        org.osmdroid.views.Projection proj = map.getProjection();
        Paint ukur = new Paint();
        ukur.setTextSize(sp(12));
        for (Poi p : pois) {
            Marker m = new Marker(map);
            m.setPosition(new GeoPoint(p.lat, p.lon));
            m.setTitle(p.nama);
            boolean pakaiLabel = false;
            if (labelsShown) {
                android.graphics.Point px = proj.toPixels(new GeoPoint(p.lat, p.lon), null);
                String nm = p.nama.length() > 26 ? p.nama.substring(0, 25) + "…" : p.nama;
                float w = dp(24) + dp(6) + ukur.measureText(nm), h = dp(24);
                android.graphics.RectF rect = new android.graphics.RectF(px.x - dp(12), px.y - h / 2,
                        px.x - dp(12) + w, px.y + h / 2);
                android.graphics.RectF ikonRect = new android.graphics.RectF(px.x - dp(12), px.y - dp(12),
                        px.x + dp(12), px.y + dp(12));
                boolean ikonTabrak = false;
                for (android.graphics.RectF r : terpakai) {
                    if (android.graphics.RectF.intersects(r, ikonRect)) {
                        ikonTabrak = true;
                        break;
                    }
                }
                if (ikonTabrak) continue; // ikon menimpa POI lain -> sembunyikan dulu, muncul saat zoom lebih dekat
                pakaiLabel = true;
                for (android.graphics.RectF r : terpakai) {
                    if (android.graphics.RectF.intersects(r, rect)) {
                        pakaiLabel = false;
                        break;
                    }
                }
                // ikon tetap dicatat agar label lain tidak menimpanya
                terpakai.add(pakaiLabel ? rect : new android.graphics.RectF(px.x - dp(12), px.y - dp(12),
                        px.x + dp(12), px.y + dp(12)));
            }
            Bitmap b = ikon(p, pakaiLabel);
            m.setIcon(new BitmapDrawable(ctx.getResources(), b));
            float r = dp(12);
            m.setAnchor(r / b.getWidth(), 0.5f); // titik jangkar = tengah lingkaran
            m.setInfoWindow(null);
            m.setOnMarkerClickListener((mk, mv) -> {
                if (onClick != null) onClick.onPoiClick(p);
                return true;
            });
            folder.add(m);
        }
        map.invalidate();
    }

    // ---------------------------------------------------------------- gambar ikon

    private final Map<String, Bitmap> cacheIkon = new HashMap<>();

    private Bitmap ikon(Poi p, boolean label) {
        String key = p.kategori + "|" + (label ? p.nama : "");
        Bitmap cached = cacheIkon.get(key);
        if (cached != null) return cached;

        Object[] g = GAYA.containsKey(p.kategori) ? GAYA.get(p.kategori) : GAYA.get("umum");
        int warna = (int) g[1];
        float r = dp(12);

        Paint teks = new Paint(Paint.ANTI_ALIAS_FLAG);
        teks.setTextSize(sp(12));
        teks.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        String nama = p.nama.length() > 26 ? p.nama.substring(0, 25) + "…" : p.nama;
        float lebarTeks = label ? teks.measureText(nama) + dp(6) : 0;

        int w = (int) Math.ceil(r * 2 + lebarTeks + dp(2));
        int h = (int) Math.ceil(r * 2 + dp(2));
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        float cx = r, cy = h / 2f;

        // gaya HUD: inti gelap + cincin neon warna kategori (bukan pin putih ala peta biasa)
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(0x66000000); // bayangan
        c.drawCircle(cx, cy + dp(1), r - dp(0.5f), fill);
        fill.setColor(0xF20B0B14);
        c.drawCircle(cx, cy, r - dp(1), fill);
        Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(dp(2));
        ring.setColor(warna);
        c.drawCircle(cx, cy, r - dp(2), ring);

        Paint emoji = new Paint(Paint.ANTI_ALIAS_FLAG);
        emoji.setTextSize(sp(11));
        emoji.setColor(0xFFFFFFFF);
        emoji.setTextAlign(Paint.Align.CENTER);
        Paint.FontMetrics fm = emoji.getFontMetrics();
        c.drawText((String) g[0], cx, cy - (fm.ascent + fm.descent) / 2, emoji);

        if (label) {
            float tx = r * 2 + dp(4);
            float ty = cy - (teks.getFontMetrics().ascent + teks.getFontMetrics().descent) / 2;
            Paint halo = new Paint(teks);
            halo.setStyle(Paint.Style.STROKE);
            halo.setStrokeWidth(dp(3));
            halo.setStrokeJoin(Paint.Join.ROUND);
            halo.setColor(0xE607070D);
            c.drawText(nama, tx, ty, halo);
            teks.setColor(terangkan(warna));
            c.drawText(nama, tx, ty, teks);
        }
        if (cacheIkon.size() > 400) cacheIkon.clear();
        cacheIkon.put(key, b);
        return b;
    }

    /** Campur 35% putih: label tetap berwarna kategori tapi kontras tinggi di peta gelap. */
    private static int terangkan(int c) {
        int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
        r += (int) ((255 - r) * 0.35);
        g += (int) ((255 - g) * 0.35);
        b += (int) ((255 - b) * 0.35);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private float dp(float v) {
        return v * ctx.getResources().getDisplayMetrics().density;
    }

    private float sp(float v) {
        return v * ctx.getResources().getDisplayMetrics().scaledDensity;
    }

    // ---------------------------------------------------------------- sumber data

    /** Klasifikasi tag OSM -> kategori ikon. */
    static String kategori(String key, String val) {
        if (val == null) return "umum";
        switch (val) {
            case "restaurant": case "fast_food": case "food_court": return "makan";
            case "cafe": case "bakery": return "kafe";
            case "supermarket": case "convenience": case "mall": case "department_store": case "marketplace":
                return "belanja";
            case "hospital": case "clinic": case "doctors": return "kesehatan";
            case "pharmacy": case "chemist": return "apotek";
            case "bank": case "atm": return "bank";
            case "place_of_worship": return "ibadah";
            case "school": case "university": case "college": case "library": return "sekolah";
            case "fuel": return "spbu";
            case "hotel": case "guest_house": case "hostel": return "hotel";
            case "museum": case "attraction": case "viewpoint": case "monument": return "wisata";
            case "park": return "taman";
            default: return "umum";
        }
    }

    private static List<Poi> fromOverpass(BoundingBox b) throws Exception {
        String bb = String.format(Locale.US, "(%.5f,%.5f,%.5f,%.5f)",
                b.getLatSouth(), b.getLonWest(), b.getLatNorth(), b.getLonEast());
        String ql = "[out:json][timeout:12];("
                + "nwr[\"amenity\"~\"^(restaurant|fast_food|food_court|cafe|bank|atm|hospital|clinic|pharmacy|"
                + "place_of_worship|school|university|college|fuel|marketplace|library)$\"][\"name\"]" + bb + ";"
                + "nwr[\"shop\"~\"^(supermarket|convenience|mall|bakery|department_store|chemist)$\"][\"name\"]" + bb + ";"
                + "nwr[\"tourism\"~\"^(hotel|guest_house|museum|attraction|viewpoint)$\"][\"name\"]" + bb + ";"
                + "nwr[\"leisure\"=\"park\"][\"name\"]" + bb + ";"
                + ");out center 150;";
        String q = URLEncoder.encode(ql, "UTF-8");
        // Semua server ditanya bersamaan; jawaban JSON valid PERTAMA yang dipakai (yang lain dibatalkan)
        List<java.util.concurrent.Callable<String>> calls = new ArrayList<>();
        for (String server : OVERPASS) {
            calls.add(() -> {
                String body = Net.get(server + "?data=" + q, 25000);
                if (!body.trim().startsWith("{")) throw new java.io.IOException("bukan JSON"); // halaman error
                return body;
            });
        }
        String body;
        try {
            body = RACE.invokeAny(calls, 30, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Exception e) {
            return null; // semua server gagal -> pakai Nominatim
        }
        JSONArray els = new JSONObject(body).optJSONArray("elements");
        if (els == null) return null;
        List<Poi> out = new ArrayList<>();
        for (int i = 0; i < els.length(); i++) {
            JSONObject e = els.getJSONObject(i);
            JSONObject tags = e.optJSONObject("tags");
            if (tags == null) continue;
            JSONObject pos = e.has("lat") ? e : e.optJSONObject("center");
            if (pos == null) continue;
            Poi p = new Poi();
            p.nama = tags.optString("name");
            String kat = "umum";
            for (String k : new String[]{"amenity", "shop", "tourism", "leisure"}) {
                if (tags.has(k)) {
                    kat = kategori(k, tags.optString(k));
                    break;
                }
            }
            p.kategori = kat;
            String jalan = tags.optString("addr:street");
            String no = tags.optString("addr:housenumber");
            p.alamat = jalan.isEmpty() ? "" : jalan + (no.isEmpty() ? "" : " " + no);
            p.lat = pos.getDouble("lat");
            p.lon = pos.getDouble("lon");
            out.add(p);
        }
        return out;
    }

    private static final java.util.concurrent.ExecutorService RACE =
            java.util.concurrent.Executors.newCachedThreadPool();

    /** Cadangan: beberapa kategori lewat Nominatim (maks 1 permintaan/detik). */
    private static List<Poi> fromNominatim(BoundingBox b) throws Exception {
        String[] kat = {"restaurant", "cafe", "supermarket", "atm"};
        List<Poi> out = new ArrayList<>();
        for (int i = 0; i < kat.length; i++) {
            if (i > 0) Thread.sleep(1100);
            String url = "https://nominatim.openstreetmap.org/search?format=jsonv2&limit=20&bounded=1&accept-language=id"
                    + String.format(Locale.US, "&viewbox=%.5f,%.5f,%.5f,%.5f",
                    b.getLonWest(), b.getLatNorth(), b.getLonEast(), b.getLatSouth())
                    + "&q=" + URLEncoder.encode(kat[i], "UTF-8");
            JSONArray arr = new JSONArray(Net.get(url));
            for (int j = 0; j < arr.length(); j++) {
                JSONObject o = arr.getJSONObject(j);
                if (o.optString("name").isEmpty()) continue;
                Poi p = new Poi();
                p.nama = o.optString("name");
                p.kategori = kategori(o.optString("category"), o.optString("type"));
                p.alamat = o.optString("display_name", "");
                p.lat = Double.parseDouble(o.getString("lat"));
                p.lon = Double.parseDouble(o.getString("lon"));
                out.add(p);
            }
        }
        return out;
    }
}
