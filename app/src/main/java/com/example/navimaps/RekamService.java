package com.example.navimaps;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * "Rekam Jalan": foreground service yang merekam aktivitas meski layar mati / aplikasi ditutup.
 *  - GPS (LocationManager): jejak rute & jarak; titik yang akurasinya buruk atau melompat dibuang
 *  - Sensor langkah: step counter (dihitung chip sensor, tidak hilang saat HP tidur), atau step detector,
 *    atau puncak akselerometer jika keduanya tidak ada / izin aktivitas fisik ditolak
 *  - Waktu bergerak: tidak bertambah saat dijeda
 * Titik GPS ditulis ke SQLite bertahap, jadi data tetap aman bila proses dihentikan sistem.
 * Semua callback berjalan di main thread; layar membaca status lewat {@link #get()}.
 */
public class RekamService extends Service implements SensorEventListener, LocationListener {

    private static final String TAG = "RekamService";
    public static final String ACT_MULAI = "com.example.navimaps.rekam.MULAI";
    public static final String ACT_JEDA = "com.example.navimaps.rekam.JEDA";
    public static final String ACT_LANJUT = "com.example.navimaps.rekam.LANJUT";

    private static final String CHANNEL = "rekam_jalan";
    private static final int NOTIF_ID = 4201;

    /** Batas mutu titik GPS. */
    private static final float MAX_AKURASI = 30f;   // m: titik lebih kabur dari ini dibuang
    private static final float MIN_GERAK = 4f;      // m: gerak lebih kecil = getaran GPS saat diam
    private static final float MAX_KECEPATAN = 45f; // m/s: lompatan lebih cepat = titik GPS salah

    private static RekamService instance;

    /** Service yang sedang merekam, atau null. Hanya dipanggil dari main thread. */
    public static RekamService get() {
        return instance != null && instance.aktivitas != null ? instance : null;
    }

    public static boolean isRecording() {
        return get() != null;
    }

    private final Handler ui = new Handler(Looper.getMainLooper());
    private DbHelper db;
    private SensorManager sm;
    private LocationManager lm;

    private Aktivitas aktivitas;
    private boolean paused;
    private long activeMs, resumedAt;     // waktu bergerak (elapsedRealtime)
    private double jarak;
    private int langkah;
    private String sumberLangkah;
    private Location last, lastFix;
    private int lompatan;                  // titik "melompat" berturut-turut yang dibuang
    private final List<Aktivitas.Titik> semua = new ArrayList<>();
    private final List<Aktivitas.Titik> buffer = new ArrayList<>();

    // sensor langkah
    private float lastCounter = -1;
    private boolean aboveStep;
    private long lastStepAt;

    // ---------------------------------------------------------------- API untuk layar

    public boolean isPaused() {
        return paused;
    }

    public long getAktivitasId() {
        return aktivitas.id;
    }

    public long getMulai() {
        return aktivitas.mulai;
    }

    /** Waktu bergerak (detik), tidak termasuk saat dijeda. */
    public long getDurasi() {
        long ms = activeMs + (paused ? 0 : SystemClock.elapsedRealtime() - resumedAt);
        return ms / 1000;
    }

    public double getJarak() {
        return jarak;
    }

    public int getLangkah() {
        return langkah;
    }

    public String getSumberLangkah() {
        return sumberLangkah;
    }

    /** Akurasi GPS terakhir (m), -1 jika belum ada fix. */
    public float getAkurasi() {
        return lastFix != null && lastFix.hasAccuracy() ? lastFix.getAccuracy() : -1;
    }

    /** Titik yang sudah diterima (jangan diubah). */
    public List<Aktivitas.Titik> getTitik() {
        return Collections.unmodifiableList(semua);
    }

    /** Pace saat ini (detik/km) dari ±200 m terakhir; 0 jika belum cukup data. */
    public long getPaceSekarang() {
        int n = semua.size();
        if (n < 2) return 0;
        Aktivitas.Titik end = semua.get(n - 1);
        for (int i = n - 2; i >= 0; i--) {
            Aktivitas.Titik a = semua.get(i);
            double d = end.jarak - a.jarak;
            if (d >= 200 || end.durasi - a.durasi >= 120) {
                return Aktivitas.pace(end.durasi - a.durasi, d);
            }
        }
        return Aktivitas.pace(end.durasi - semua.get(0).durasi, end.jarak - semua.get(0).jarak);
    }

    public void jeda() {
        if (paused) return;
        paused = true;
        activeMs += SystemClock.elapsedRealtime() - resumedAt;
        last = null; // jarak tidak dihitung melintasi waktu jeda
        flush();
        updateNotification();
    }

    public void lanjut() {
        if (!paused) return;
        paused = false;
        resumedAt = SystemClock.elapsedRealtime();
        updateNotification();
    }

    /**
     * Akhiri rekaman. {@code simpan} = false membuang rekaman.
     * @return id aktivitas yang tersimpan, atau -1 bila dibuang.
     */
    public long selesai(boolean simpan) {
        if (aktivitas == null) return -1;
        if (!paused) activeMs += SystemClock.elapsedRealtime() - resumedAt;
        paused = true;
        long id = aktivitas.id;
        try {
            if (simpan) {
                flush();
                isiTotal();
                aktivitas.selesai = System.currentTimeMillis();
                aktivitas.jejak = Aktivitas.encodeJejak(semua, 120);
                aktivitas.nama = Aktivitas.namaOtomatis(aktivitas.mulai, jarak, aktivitas.durasi, langkah);
                aktivitas.status = Aktivitas.SELESAI;
                db.updateAktivitas(aktivitas);
            } else {
                db.deleteAktivitas(id);
                id = -1;
            }
        } catch (Exception e) {
            Log.w(TAG, "Gagal menyimpan aktivitas", e);
        }
        aktivitas = null;
        berhenti();
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE);
        stopSelf();
        return id;
    }

    // ---------------------------------------------------------------- lifecycle

    /** Mulai rekaman dari layar (aplikasi harus sedang terlihat & izin lokasi sudah diberikan). */
    public static void mulai(Context c) {
        Intent i = new Intent(c, RekamService.class).setAction(ACT_MULAI);
        ContextCompat.startForegroundService(c, i);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        db = new DbHelper(this);
        sm = (SensorManager) getSystemService(SENSOR_SERVICE);
        lm = (LocationManager) getSystemService(LOCATION_SERVICE);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String act = intent != null ? intent.getAction() : null;
        if (ACT_MULAI.equals(act)) {
            if (aktivitas == null && !mulaiRekam()) {
                stopSelf();
                return START_NOT_STICKY;
            }
        } else if (ACT_JEDA.equals(act)) {
            if (aktivitas != null) jeda();
        } else if (ACT_LANJUT.equals(act)) {
            if (aktivitas != null) lanjut();
        }
        if (aktivitas == null) stopSelf();
        return START_NOT_STICKY; // bila dimatikan sistem, rekaman dipulihkan dari database saat aplikasi dibuka
    }

    private boolean mulaiRekam() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        createChannel();
        try {
            ServiceCompat.startForeground(this, NOTIF_ID, buildNotification(),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
        } catch (Exception e) { // mis. dimulai saat aplikasi tidak terlihat
            Log.w(TAG, "Tidak bisa memulai foreground service", e);
            return false;
        }

        aktivitas = new Aktivitas();
        aktivitas.mulai = System.currentTimeMillis();
        aktivitas.selesai = aktivitas.mulai;
        aktivitas.nama = Aktivitas.namaOtomatis(aktivitas.mulai, 0, 0, 0);
        aktivitas.status = Aktivitas.REKAM;
        paused = false;
        activeMs = 0;
        resumedAt = SystemClock.elapsedRealtime();
        jarak = 0;
        langkah = 0;
        last = null;
        semua.clear();
        buffer.clear();

        daftarSensorLangkah();
        aktivitas.sumberLangkah = sumberLangkah;
        aktivitas.id = db.insertAktivitas(aktivitas);

        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, this, Looper.getMainLooper());
        } catch (SecurityException | IllegalArgumentException e) {
            Log.w(TAG, "GPS tidak tersedia", e);
        }
        ui.post(notifTick);
        return true;
    }

    private void berhenti() {
        ui.removeCallbacks(notifTick);
        if (sm != null) sm.unregisterListener(this);
        try {
            lm.removeUpdates(this);
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onDestroy() {
        if (aktivitas != null) { // dihentikan tanpa selesai(): simpan yang sudah ada, dipulihkan nanti
            if (!paused) activeMs += SystemClock.elapsedRealtime() - resumedAt;
            paused = true;
            try {
                flush();
            } catch (Exception ignored) {
            }
            aktivitas = null;
        }
        berhenti();
        if (instance == this) instance = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ---------------------------------------------------------------- GPS

    @Override
    public void onLocationChanged(@NonNull Location l) {
        lastFix = l;
        if (paused || aktivitas == null) return;
        if (l.hasAccuracy() && l.getAccuracy() > MAX_AKURASI) return;
        // posisi lama (cache sebelum GPS benar-benar dapat sinyal) tidak dipakai
        long umurMs = (SystemClock.elapsedRealtimeNanos() - l.getElapsedRealtimeNanos()) / 1_000_000L;
        if (umurMs > 10_000) return;
        if (last != null) {
            float d = last.distanceTo(l);
            if (d < MIN_GERAK) return;
            double dt = Math.max(1, (l.getTime() - last.getTime()) / 1000.0);
            if (d / dt > MAX_KECEPATAN) {
                // satu-dua titik melompat = GPS salah, dibuang. Jika berturut-turut, berarti titik
                // sebelumnya yang salah: mulai lagi dari posisi baru tanpa menambah jarak.
                if (++lompatan < 3) return;
                // jika yang salah hanya titik awal rekaman (belum tersimpan), buang sekalian
                if (semua.size() <= 2 && buffer.size() == semua.size()) {
                    semua.clear();
                    buffer.clear();
                    jarak = 0;
                }
            } else {
                jarak += d;
            }
        }
        lompatan = 0;
        last = l;
        Aktivitas.Titik t = new Aktivitas.Titik(l.getLatitude(), l.getLongitude(),
                l.hasAltitude() ? l.getAltitude() : 0, System.currentTimeMillis(), jarak, getDurasi());
        semua.add(t);
        buffer.add(t);
        if (buffer.size() >= 10) flush();
    }

    @Override
    public void onProviderEnabled(@NonNull String provider) {
    }

    @Override
    public void onProviderDisabled(@NonNull String provider) {
    }

    /** Tulis titik yang tertunda + total sementara ke database. */
    private void flush() {
        if (aktivitas == null) return;
        try {
            db.insertTitik(aktivitas.id, buffer);
            buffer.clear();
            isiTotal();
            aktivitas.selesai = System.currentTimeMillis();
            db.updateAktivitas(aktivitas);
        } catch (Exception e) {
            Log.w(TAG, "Gagal menulis titik", e);
        }
    }

    private void isiTotal() {
        aktivitas.jarak = jarak;
        aktivitas.langkah = langkah;
        aktivitas.durasi = activeMs / 1000 + (paused ? 0 : (SystemClock.elapsedRealtime() - resumedAt) / 1000);
    }

    // ---------------------------------------------------------------- sensor langkah

    private void daftarSensorLangkah() {
        if (sm == null) {
            sumberLangkah = "tidak ada";
            return;
        }
        boolean izin = ContextCompat.checkSelfPermission(this, Manifest.permission.ACTIVITY_RECOGNITION)
                == PackageManager.PERMISSION_GRANTED;
        Sensor counter = sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER);
        Sensor detector = sm.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR);
        Sensor accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        lastCounter = -1;
        if (izin && counter != null) {
            sm.registerListener(this, counter, SensorManager.SENSOR_DELAY_NORMAL);
            sumberLangkah = "step counter";
        } else if (izin && detector != null) {
            sm.registerListener(this, detector, SensorManager.SENSOR_DELAY_NORMAL);
            sumberLangkah = "step detector";
        } else if (accel != null) {
            sm.registerListener(this, accel, SensorManager.SENSOR_DELAY_GAME);
            sumberLangkah = "akselerometer";
        } else {
            sumberLangkah = "tidak ada";
        }
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        int type = e.sensor.getType();
        if (type == Sensor.TYPE_STEP_COUNTER) {
            // total langkah sejak HP dinyalakan: yang dihitung hanya selisihnya
            float v = e.values[0];
            if (lastCounter >= 0 && v >= lastCounter && !paused) langkah += Math.round(v - lastCounter);
            lastCounter = v;
        } else if (type == Sensor.TYPE_STEP_DETECTOR) {
            if (!paused) langkah++;
        } else if (type == Sensor.TYPE_ACCELEROMETER) {
            // cadangan: puncak magnitudo akselerometer (sama dengan SensorHub)
            float mag = (float) Math.sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1]
                    + e.values[2] * e.values[2]);
            long now = SystemClock.elapsedRealtime();
            if (!aboveStep && mag > 11.8f && now - lastStepAt > 300) {
                aboveStep = true;
                lastStepAt = now;
                if (mag < 25f && !paused) langkah++;
            } else if (aboveStep && mag < 10.2f) {
                aboveStep = false;
            }
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }

    // ---------------------------------------------------------------- notifikasi

    private final Runnable notifTick = new Runnable() {
        @Override
        public void run() {
            if (aktivitas == null) return;
            updateNotification();
            ui.postDelayed(this, 5000);
        }
    };

    private void createChannel() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null || nm.getNotificationChannel(CHANNEL) != null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Rekam Jalan", NotificationManager.IMPORTANCE_LOW);
        ch.setDescription("Menampilkan aktivitas yang sedang direkam");
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
    }

    private Notification buildNotification() {
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        String judul = aktivitas == null ? "Rekam Jalan" : (paused ? "Rekaman dijeda" : "Sedang merekam");
        String isi = aktivitas == null ? "Menyiapkan GPS…" : String.format(Locale.forLanguageTag("id-ID"),
                "%s · %s km · %,d langkah", Aktivitas.formatWaktu(getDurasi()), Aktivitas.formatKm(jarak), langkah);
        String aksi = paused ? ACT_LANJUT : ACT_JEDA;
        PendingIntent toggle = PendingIntent.getService(this, 1,
                new Intent(this, RekamService.class).setAction(aksi),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_walk)
                .setContentTitle(judul)
                .setContentText(isi)
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setCategory(NotificationCompat.CATEGORY_WORKOUT)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .addAction(0, paused ? "Lanjut" : "Jeda", toggle)
                .build();
    }

    private void updateNotification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null && aktivitas != null) nm.notify(NOTIF_ID, buildNotification());
    }
}
