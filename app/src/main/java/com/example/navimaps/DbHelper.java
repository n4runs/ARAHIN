package com.example.navimaps;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

/**
 * Database lokal ARAHIN (materi P04: SQLiteOpenHelper + CRUD).
 *  - tabel tempat     : tempat favorit yang disimpan pengguna
 *  - tabel perjalanan : riwayat navigasi (jarak tempuh GPS, durasi, jumlah langkah)
 *  - tabel quest      : AI Side Quest
 *  - tabel aktivitas  : "Rekam Jalan" (jarak GPS, langkah, waktu bergerak) + tabel titik (jejak GPS-nya)
 */
public class DbHelper extends SQLiteOpenHelper {

    private static final String DB_NAME = "db_arahin";
    private static final int DB_VERSION = 3; // v2: tabel quest, v3: aktivitas + titik (Rekam Jalan)

    public DbHelper(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
        // WAL: layar boleh membaca saat RekamService sedang menulis titik GPS di latar belakang
        setWriteAheadLoggingEnabled(true);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE tempat ("
                + "_id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "nama TEXT NOT NULL, "
                + "kategori TEXT, "
                + "alamat TEXT, "
                + "lat REAL NOT NULL, "
                + "lon REAL NOT NULL, "
                + "catatan TEXT, "
                + "telepon TEXT, "
                + "dibuat INTEGER)");
        db.execSQL("CREATE TABLE perjalanan ("
                + "_id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "tujuan TEXT, "
                + "alamat TEXT, "
                + "lat REAL, "
                + "lon REAL, "
                + "moda TEXT, "
                + "jarak_rute REAL, "
                + "jarak_tempuh REAL, "
                + "durasi INTEGER, "
                + "langkah INTEGER, "
                + "mulai INTEGER, "
                + "selesai INTEGER, "
                + "status TEXT)");
        createQuestTable(db);
        createAktivitasTables(db);
    }

    private static void createAktivitasTables(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS aktivitas ("
                + "_id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "nama TEXT, "
                + "mulai INTEGER, "
                + "selesai INTEGER, "
                + "durasi INTEGER, "
                + "jarak REAL, "
                + "langkah INTEGER, "
                + "sumber_langkah TEXT, "
                + "jejak TEXT, "
                + "status TEXT)");
        db.execSQL("CREATE TABLE IF NOT EXISTS titik ("
                + "_id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "aktivitas_id INTEGER NOT NULL, "
                + "lat REAL, "
                + "lon REAL, "
                + "alt REAL, "
                + "waktu INTEGER, "
                + "jarak REAL, "
                + "durasi INTEGER)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_titik_aktivitas ON titik(aktivitas_id)");
    }

    private static void createQuestTable(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS quest ("
                + "_id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "judul TEXT, "
                + "deskripsi TEXT, "
                + "mood TEXT, "
                + "tingkat TEXT, "
                + "punya_tempat INTEGER, "
                + "tempat_nama TEXT, "
                + "tempat_alamat TEXT, "
                + "lat REAL, "
                + "lon REAL, "
                + "radius INTEGER, "
                + "target_langkah INTEGER, "
                + "langkah INTEGER, "
                + "arah REAL, "
                + "arah_label TEXT, "
                + "xp INTEGER, "
                + "status TEXT, "
                + "dibuat INTEGER, "
                + "mulai INTEGER, "
                + "selesai INTEGER, "
                + "catatan TEXT)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // Upgrade tanpa menghapus data lama: cukup tambahkan tabel yang belum ada
        if (oldVersion < 2) createQuestTable(db);
        if (oldVersion < 3) createAktivitasTables(db);
    }

    // ================================================================ AKTIVITAS (Rekam Jalan)

    public long insertAktivitas(Aktivitas a) {
        return getWritableDatabase().insert("aktivitas", null, toValues(a));
    }

    public void updateAktivitas(Aktivitas a) {
        getWritableDatabase().update("aktivitas", toValues(a), "_id = ?", new String[]{String.valueOf(a.id)});
    }

    /** Hapus aktivitas beserta semua titik GPS-nya. */
    public void deleteAktivitas(long id) {
        SQLiteDatabase w = getWritableDatabase();
        w.beginTransaction();
        try {
            w.delete("titik", "aktivitas_id = ?", new String[]{String.valueOf(id)});
            w.delete("aktivitas", "_id = ?", new String[]{String.valueOf(id)});
            w.setTransactionSuccessful();
        } finally {
            w.endTransaction();
        }
    }

    /** Hapus semua aktivitas yang sudah selesai (rekaman yang sedang berjalan tidak ikut terhapus). */
    public void deleteAllAktivitas() {
        SQLiteDatabase w = getWritableDatabase();
        w.beginTransaction();
        try {
            w.delete("titik", "aktivitas_id IN (SELECT _id FROM aktivitas WHERE status = ?)",
                    new String[]{Aktivitas.SELESAI});
            w.delete("aktivitas", "status = ?", new String[]{Aktivitas.SELESAI});
            w.setTransactionSuccessful();
        } finally {
            w.endTransaction();
        }
    }

    /** Simpan sekumpulan titik sekaligus (satu transaksi = cepat & hemat baterai). */
    public void insertTitik(long aktivitasId, List<Aktivitas.Titik> pts) {
        if (pts.isEmpty()) return;
        SQLiteDatabase w = getWritableDatabase();
        w.beginTransaction();
        try {
            ContentValues v = new ContentValues();
            for (Aktivitas.Titik t : pts) {
                v.clear();
                v.put("aktivitas_id", aktivitasId);
                v.put("lat", t.lat);
                v.put("lon", t.lon);
                v.put("alt", t.alt);
                v.put("waktu", t.waktu);
                v.put("jarak", t.jarak);
                v.put("durasi", t.durasi);
                w.insert("titik", null, v);
            }
            w.setTransactionSuccessful();
        } finally {
            w.endTransaction();
        }
    }

    public List<Aktivitas.Titik> getTitik(long aktivitasId) {
        List<Aktivitas.Titik> list = new ArrayList<>();
        try (Cursor c = getReadableDatabase().query("titik", new String[]{"lat", "lon", "alt", "waktu", "jarak", "durasi"},
                "aktivitas_id = ?", new String[]{String.valueOf(aktivitasId)}, null, null, "_id")) {
            while (c.moveToNext()) {
                list.add(new Aktivitas.Titik(c.getDouble(0), c.getDouble(1), c.getDouble(2),
                        c.getLong(3), c.getDouble(4), c.getLong(5)));
            }
        }
        return list;
    }

    public Aktivitas getAktivitas(long id) {
        try (Cursor c = getReadableDatabase().query("aktivitas", null, "_id = ?",
                new String[]{String.valueOf(id)}, null, null, null)) {
            return c.moveToFirst() ? readAktivitas(c) : null;
        }
    }

    /** Aktivitas yang sudah selesai, terbaru dulu. */
    public List<Aktivitas> getAllAktivitas() {
        List<Aktivitas> list = new ArrayList<>();
        try (Cursor c = getReadableDatabase().query("aktivitas", null, "status = ?",
                new String[]{Aktivitas.SELESAI}, null, null, "mulai DESC")) {
            while (c.moveToNext()) list.add(readAktivitas(c));
        }
        return list;
    }

    /**
     * Rekaman yang terputus (aplikasi dimatikan sistem / HP mati saat merekam) disimpan dengan data
     * terakhir yang sempat tertulis. Rekaman tanpa gerakan berarti dibuang. Mengembalikan jumlah yang dipulihkan.
     */
    public int finalizeOrphanAktivitas() {
        List<Aktivitas> orphans = new ArrayList<>();
        try (Cursor c = getReadableDatabase().query("aktivitas", null, "status = ?",
                new String[]{Aktivitas.REKAM}, null, null, null)) {
            while (c.moveToNext()) orphans.add(readAktivitas(c));
        }
        int n = 0;
        for (Aktivitas a : orphans) {
            List<Aktivitas.Titik> pts = getTitik(a.id);
            if (pts.size() < 2) {
                deleteAktivitas(a.id);
                continue;
            }
            Aktivitas.Titik last = pts.get(pts.size() - 1);
            a.jarak = Math.max(a.jarak, last.jarak);
            a.durasi = Math.max(a.durasi, last.durasi);
            a.selesai = Math.max(a.selesai, last.waktu);
            a.jejak = Aktivitas.encodeJejak(pts, 120);
            a.nama = Aktivitas.namaOtomatis(a.mulai, a.jarak, a.durasi, a.langkah);
            a.status = Aktivitas.SELESAI;
            updateAktivitas(a);
            n++;
        }
        return n;
    }

    private static ContentValues toValues(Aktivitas a) {
        ContentValues v = new ContentValues();
        v.put("nama", a.nama);
        v.put("mulai", a.mulai);
        v.put("selesai", a.selesai);
        v.put("durasi", a.durasi);
        v.put("jarak", a.jarak);
        v.put("langkah", a.langkah);
        v.put("sumber_langkah", a.sumberLangkah);
        v.put("jejak", a.jejak);
        v.put("status", a.status);
        return v;
    }

    private static Aktivitas readAktivitas(Cursor c) {
        Aktivitas a = new Aktivitas();
        a.id = c.getLong(c.getColumnIndexOrThrow("_id"));
        a.nama = c.getString(c.getColumnIndexOrThrow("nama"));
        a.mulai = c.getLong(c.getColumnIndexOrThrow("mulai"));
        a.selesai = c.getLong(c.getColumnIndexOrThrow("selesai"));
        a.durasi = c.getLong(c.getColumnIndexOrThrow("durasi"));
        a.jarak = c.getDouble(c.getColumnIndexOrThrow("jarak"));
        a.langkah = c.getInt(c.getColumnIndexOrThrow("langkah"));
        a.sumberLangkah = c.getString(c.getColumnIndexOrThrow("sumber_langkah"));
        a.jejak = c.getString(c.getColumnIndexOrThrow("jejak"));
        a.status = c.getString(c.getColumnIndexOrThrow("status"));
        return a;
    }

    // ================================================================ QUEST (CRUD)

    public long insertQuest(Quest q) {
        return getWritableDatabase().insert("quest", null, toValues(q));
    }

    public void updateQuest(Quest q) {
        getWritableDatabase().update("quest", toValues(q), "_id = ?", new String[]{String.valueOf(q.id)});
    }

    public void deleteQuest(long id) {
        getWritableDatabase().delete("quest", "_id = ?", new String[]{String.valueOf(id)});
    }

    /** Hapus quest tawaran yang tidak dipilih. */
    public void deleteOfferedQuests() {
        getWritableDatabase().delete("quest", "status = ?", new String[]{Quest.DITAWARKAN});
    }

    public Quest getQuest(long id) {
        try (Cursor c = getReadableDatabase().query("quest", null, "_id = ?",
                new String[]{String.valueOf(id)}, null, null, null)) {
            return c.moveToFirst() ? readQuest(c) : null;
        }
    }

    public Quest getActiveQuest() {
        try (Cursor c = getReadableDatabase().query("quest", null, "status = ?",
                new String[]{Quest.AKTIF}, null, null, "mulai DESC", "1")) {
            return c.moveToFirst() ? readQuest(c) : null;
        }
    }

    /** Jurnal quest: semua yang pernah diambil (aktif, selesai, dilewati), terbaru dulu. */
    public List<Quest> getQuestJournal() {
        List<Quest> list = new ArrayList<>();
        try (Cursor c = getReadableDatabase().query("quest", null, "status != ?",
                new String[]{Quest.DITAWARKAN}, null, null, "dibuat DESC")) {
            while (c.moveToNext()) list.add(readQuest(c));
        }
        return list;
    }

    public int countQuestSelesai() {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM quest WHERE status = ?", new String[]{Quest.SELESAI})) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    private static ContentValues toValues(Quest q) {
        ContentValues v = new ContentValues();
        v.put("judul", q.judul);
        v.put("deskripsi", q.deskripsi);
        v.put("mood", q.mood);
        v.put("tingkat", q.tingkat);
        v.put("punya_tempat", q.punyaTempat ? 1 : 0);
        v.put("tempat_nama", q.tempatNama);
        v.put("tempat_alamat", q.tempatAlamat);
        v.put("lat", q.lat);
        v.put("lon", q.lon);
        v.put("radius", q.radius);
        v.put("target_langkah", q.targetLangkah);
        v.put("langkah", q.langkah);
        v.put("arah", q.arah);
        v.put("arah_label", q.arahLabel);
        v.put("xp", q.xp);
        v.put("status", q.status);
        v.put("dibuat", q.dibuat);
        v.put("mulai", q.mulai);
        v.put("selesai", q.selesai);
        v.put("catatan", q.catatan);
        return v;
    }

    private static Quest readQuest(Cursor c) {
        Quest q = new Quest();
        q.id = c.getLong(c.getColumnIndexOrThrow("_id"));
        q.judul = c.getString(c.getColumnIndexOrThrow("judul"));
        q.deskripsi = c.getString(c.getColumnIndexOrThrow("deskripsi"));
        q.mood = c.getString(c.getColumnIndexOrThrow("mood"));
        q.tingkat = c.getString(c.getColumnIndexOrThrow("tingkat"));
        q.punyaTempat = c.getInt(c.getColumnIndexOrThrow("punya_tempat")) == 1;
        q.tempatNama = c.getString(c.getColumnIndexOrThrow("tempat_nama"));
        q.tempatAlamat = c.getString(c.getColumnIndexOrThrow("tempat_alamat"));
        q.lat = c.getDouble(c.getColumnIndexOrThrow("lat"));
        q.lon = c.getDouble(c.getColumnIndexOrThrow("lon"));
        q.radius = c.getInt(c.getColumnIndexOrThrow("radius"));
        q.targetLangkah = c.getInt(c.getColumnIndexOrThrow("target_langkah"));
        q.langkah = c.getInt(c.getColumnIndexOrThrow("langkah"));
        q.arah = c.getFloat(c.getColumnIndexOrThrow("arah"));
        q.arahLabel = c.getString(c.getColumnIndexOrThrow("arah_label"));
        q.xp = c.getInt(c.getColumnIndexOrThrow("xp"));
        q.status = c.getString(c.getColumnIndexOrThrow("status"));
        q.dibuat = c.getLong(c.getColumnIndexOrThrow("dibuat"));
        q.mulai = c.getLong(c.getColumnIndexOrThrow("mulai"));
        q.selesai = c.getLong(c.getColumnIndexOrThrow("selesai"));
        q.catatan = c.getString(c.getColumnIndexOrThrow("catatan"));
        return q;
    }

    // ================================================================ TEMPAT (CRUD)

    public long insertTempat(Tempat t) {
        return getWritableDatabase().insert("tempat", null, toValues(t));
    }

    public int updateTempat(Tempat t) {
        return getWritableDatabase().update("tempat", toValues(t), "_id = ?",
                new String[]{String.valueOf(t.id)});
    }

    public int deleteTempat(long id) {
        return getWritableDatabase().delete("tempat", "_id = ?", new String[]{String.valueOf(id)});
    }

    public Tempat getTempat(long id) {
        try (Cursor c = getReadableDatabase().query("tempat", null, "_id = ?",
                new String[]{String.valueOf(id)}, null, null, null)) {
            return c.moveToFirst() ? readTempat(c) : null;
        }
    }

    /** Semua tempat, terbaru dulu. Jika keyword tidak kosong, saring nama/kategori/alamat. */
    public List<Tempat> getAllTempat(String keyword) {
        List<Tempat> list = new ArrayList<>();
        String where = null;
        String[] args = null;
        if (keyword != null && !keyword.trim().isEmpty()) {
            String k = "%" + keyword.trim() + "%";
            where = "nama LIKE ? OR kategori LIKE ? OR alamat LIKE ?";
            args = new String[]{k, k, k};
        }
        try (Cursor c = getReadableDatabase().query("tempat", null, where, args, null, null, "dibuat DESC")) {
            while (c.moveToNext()) list.add(readTempat(c));
        }
        return list;
    }

    public int countTempat() {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM tempat", null)) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    private static ContentValues toValues(Tempat t) {
        ContentValues v = new ContentValues();
        v.put("nama", t.nama);
        v.put("kategori", t.kategori);
        v.put("alamat", t.alamat);
        v.put("lat", t.lat);
        v.put("lon", t.lon);
        v.put("catatan", t.catatan);
        v.put("telepon", t.telepon);
        v.put("dibuat", t.dibuat == 0 ? System.currentTimeMillis() : t.dibuat);
        return v;
    }

    private static Tempat readTempat(Cursor c) {
        Tempat t = new Tempat();
        t.id = c.getLong(c.getColumnIndexOrThrow("_id"));
        t.nama = c.getString(c.getColumnIndexOrThrow("nama"));
        t.kategori = c.getString(c.getColumnIndexOrThrow("kategori"));
        t.alamat = c.getString(c.getColumnIndexOrThrow("alamat"));
        t.lat = c.getDouble(c.getColumnIndexOrThrow("lat"));
        t.lon = c.getDouble(c.getColumnIndexOrThrow("lon"));
        t.catatan = c.getString(c.getColumnIndexOrThrow("catatan"));
        t.telepon = c.getString(c.getColumnIndexOrThrow("telepon"));
        t.dibuat = c.getLong(c.getColumnIndexOrThrow("dibuat"));
        return t;
    }

    // ================================================================ PERJALANAN

    public long insertPerjalanan(Perjalanan p) {
        return getWritableDatabase().insert("perjalanan", null, toValues(p));
    }

    public void updatePerjalanan(Perjalanan p) {
        getWritableDatabase().update("perjalanan", toValues(p), "_id = ?", new String[]{String.valueOf(p.id)});
    }

    public int deletePerjalanan(long id) {
        return getWritableDatabase().delete("perjalanan", "_id = ?", new String[]{String.valueOf(id)});
    }

    public void deleteAllPerjalanan() {
        getWritableDatabase().delete("perjalanan", null, null);
    }

    public List<Perjalanan> getAllPerjalanan() {
        List<Perjalanan> list = new ArrayList<>();
        try (Cursor c = getReadableDatabase().query("perjalanan", null, null, null, null, null, "mulai DESC")) {
            while (c.moveToNext()) {
                Perjalanan p = new Perjalanan();
                p.id = c.getLong(c.getColumnIndexOrThrow("_id"));
                p.tujuan = c.getString(c.getColumnIndexOrThrow("tujuan"));
                p.alamat = c.getString(c.getColumnIndexOrThrow("alamat"));
                p.lat = c.getDouble(c.getColumnIndexOrThrow("lat"));
                p.lon = c.getDouble(c.getColumnIndexOrThrow("lon"));
                p.moda = c.getString(c.getColumnIndexOrThrow("moda"));
                p.jarakRute = c.getDouble(c.getColumnIndexOrThrow("jarak_rute"));
                p.jarakTempuh = c.getDouble(c.getColumnIndexOrThrow("jarak_tempuh"));
                p.durasi = c.getLong(c.getColumnIndexOrThrow("durasi"));
                p.langkah = c.getInt(c.getColumnIndexOrThrow("langkah"));
                p.mulai = c.getLong(c.getColumnIndexOrThrow("mulai"));
                p.selesai = c.getLong(c.getColumnIndexOrThrow("selesai"));
                p.status = c.getString(c.getColumnIndexOrThrow("status"));
                list.add(p);
            }
        }
        return list;
    }

    private static ContentValues toValues(Perjalanan p) {
        ContentValues v = new ContentValues();
        v.put("tujuan", p.tujuan);
        v.put("alamat", p.alamat);
        v.put("lat", p.lat);
        v.put("lon", p.lon);
        v.put("moda", p.moda);
        v.put("jarak_rute", p.jarakRute);
        v.put("jarak_tempuh", p.jarakTempuh);
        v.put("durasi", p.durasi);
        v.put("langkah", p.langkah);
        v.put("mulai", p.mulai);
        v.put("selesai", p.selesai);
        v.put("status", p.status);
        return v;
    }
}
