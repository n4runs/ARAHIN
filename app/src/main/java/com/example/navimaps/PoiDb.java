package com.example.navimaps;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import org.osmdroid.util.BoundingBox;

import java.util.ArrayList;
import java.util.List;

/**
 * Simpanan POI permanen (SQLite) supaya penanda tempat langsung tampil saat aplikasi dibuka,
 * tanpa menunggu internet. Terpisah dari db_arahin karena isinya hanya salinan data OpenStreetMap
 * (boleh dihapus kapan saja), sedangkan db_arahin berisi data milik pengguna.
 *  - tabel poi      : semua tempat yang pernah diunduh, dari semua area yang pernah dibuka
 *  - tabel poi_area : kotak area yang sudah diunduh + waktunya, untuk tahu kapan perlu unduh ulang
 * Semua method dipanggil dari thread latar (jangan dari UI thread).
 */
public class PoiDb extends SQLiteOpenHelper {

    private static final String DB_NAME = "db_poi";
    private static final int DB_VERSION = 1;

    /** Data yang lebih tua dari ini dibuang saat aplikasi dibuka. */
    private static final long SIMPAN_MAKS_MS = 60L * 24 * 3600 * 1000;

    public PoiDb(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE poi ("
                + "_id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "nama TEXT NOT NULL, "
                + "kategori TEXT, "
                + "alamat TEXT, "
                + "lat REAL NOT NULL, "
                + "lon REAL NOT NULL, "
                + "diambil INTEGER, "
                + "UNIQUE(nama, lat, lon) ON CONFLICT REPLACE)");
        db.execSQL("CREATE INDEX idx_poi_latlon ON poi(lat, lon)");
        db.execSQL("CREATE TABLE poi_area ("
                + "_id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "n REAL, s REAL, e REAL, w REAL, "
                + "diambil INTEGER)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // hanya cache: aman dibuat ulang
        db.execSQL("DROP TABLE IF EXISTS poi");
        db.execSQL("DROP TABLE IF EXISTS poi_area");
        onCreate(db);
    }

    /**
     * Simpan hasil unduhan satu area.
     * @param lengkap true jika hasilnya mencakup semua kategori (Overpass): POI lama di kotak itu dihapus
     *                dulu (tempat yang sudah tutup ikut hilang) dan area dicatat sebagai sudah diunduh.
     *                false untuk hasil sebagian (Nominatim): hanya ditambahkan, area tetap dicoba lagi nanti.
     */
    public void simpanArea(BoundingBox b, List<PoiLayer.Poi> list, boolean lengkap) {
        SQLiteDatabase db = getWritableDatabase();
        long now = System.currentTimeMillis();
        db.beginTransaction();
        try {
            if (lengkap) db.delete("poi", "lat <= ? AND lat >= ? AND lon <= ? AND lon >= ?", kotak(b));
            ContentValues v = new ContentValues();
            for (PoiLayer.Poi p : list) {
                v.clear();
                v.put("nama", p.nama);
                v.put("kategori", p.kategori);
                v.put("alamat", p.alamat);
                v.put("lat", p.lat);
                v.put("lon", p.lon);
                v.put("diambil", now);
                db.insert("poi", null, v);
            }
            if (lengkap) {
                v.clear();
                v.put("n", b.getLatNorth());
                v.put("s", b.getLatSouth());
                v.put("e", b.getLonEast());
                v.put("w", b.getLonWest());
                v.put("diambil", now);
                db.insert("poi_area", null, v);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /** POI di dalam kotak, paling banyak {@code limit}. */
    public List<PoiLayer.Poi> ambil(BoundingBox b, int limit) {
        List<PoiLayer.Poi> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().query("poi",
                new String[]{"nama", "kategori", "alamat", "lat", "lon"},
                "lat <= ? AND lat >= ? AND lon <= ? AND lon >= ?", kotak(b),
                null, null, null, String.valueOf(limit))) {
            while (c.moveToNext()) {
                PoiLayer.Poi p = new PoiLayer.Poi();
                p.nama = c.getString(0);
                p.kategori = c.getString(1);
                p.alamat = c.getString(2);
                p.lat = c.getDouble(3);
                p.lon = c.getDouble(4);
                out.add(p);
            }
        }
        return out;
    }

    /**
     * Kotak area tersimpan yang menutupi seluruh {@code view} dan diunduh setelah {@code sejak},
     * atau null jika belum ada (artinya perlu unduh dari internet).
     */
    public BoundingBox areaYangMenutupi(BoundingBox view, long sejak) {
        try (Cursor c = getReadableDatabase().query("poi_area",
                new String[]{"n", "s", "e", "w"},
                "n >= ? AND s <= ? AND e >= ? AND w <= ? AND diambil >= ?",
                new String[]{String.valueOf(view.getLatNorth()), String.valueOf(view.getLatSouth()),
                        String.valueOf(view.getLonEast()), String.valueOf(view.getLonWest()),
                        String.valueOf(sejak)},
                null, null, "diambil DESC", "1")) {
            if (!c.moveToFirst()) return null;
            return new BoundingBox(c.getDouble(0), c.getDouble(2), c.getDouble(1), c.getDouble(3));
        }
    }

    /** Buang data yang sudah terlalu lama. */
    public void bersihkan() {
        String batas = String.valueOf(System.currentTimeMillis() - SIMPAN_MAKS_MS);
        SQLiteDatabase db = getWritableDatabase();
        db.delete("poi", "diambil < ?", new String[]{batas});
        db.delete("poi_area", "diambil < ?", new String[]{batas});
    }

    private static String[] kotak(BoundingBox b) {
        return new String[]{String.valueOf(b.getLatNorth()), String.valueOf(b.getLatSouth()),
                String.valueOf(b.getLonEast()), String.valueOf(b.getLonWest())};
    }
}
