package com.example.navimaps;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.progressindicator.LinearProgressIndicator;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Dasbor 3 sensor ARAHIN: kompas, penghitung langkah, akselerometer/goyang.
 * Jika dibuka dengan extra TUJUAN_*, panah hijau menunjuk arah tujuan (bearing GPS - arah kompas).
 * Sensor didaftarkan di onResume() dan dilepas di onPause() (lifecycle, P03).
 */
public class SensorActivity extends AppCompatActivity implements SensorHub.Listener {

    private SensorHub hub;
    private TextView tvHeading, tvArah, tvTujuan, tvLangkah, tvLangkahInfo, tvSumberLangkah, tvAccel, tvShake, tvMagnet;
    private ImageView ivKompas, ivTujuan;
    private LinearProgressIndicator pbTarget, pbGaya;
    private Button btnIzin;

    private Location tujuan, posisi;
    private String namaTujuan;
    private int shakeCount, target;
    private long lastRawUi;
    private LocationManager lm;

    private final LocationListener locListener = loc -> posisi = loc;

    private final ActivityResultLauncher<String> izinLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                hub.stop();
                hub.start(); // daftar ulang agar memakai step detector
                updateSumberLangkah();
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_sensor);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        tvHeading = findViewById(R.id.tvHeading);
        tvArah = findViewById(R.id.tvArah);
        tvTujuan = findViewById(R.id.tvTujuan);
        tvLangkah = findViewById(R.id.tvLangkah);
        tvLangkahInfo = findViewById(R.id.tvLangkahInfo);
        tvSumberLangkah = findViewById(R.id.tvSumberLangkah);
        tvAccel = findViewById(R.id.tvAccel);
        tvShake = findViewById(R.id.tvShake);
        tvMagnet = findViewById(R.id.tvMagnet);
        ivKompas = findViewById(R.id.ivKompas);
        ivTujuan = findViewById(R.id.ivTujuan);
        pbTarget = findViewById(R.id.pbTarget);
        pbGaya = findViewById(R.id.pbGaya);
        btnIzin = findViewById(R.id.btnIzin);

        hub = new SensorHub(this);
        hub.setListener(this);
        lm = (LocationManager) getSystemService(LOCATION_SERVICE);
        target = Prefs.get(this).getInt(Prefs.TARGET_LANGKAH, 1000);

        posisi = Extras.myLocation(getIntent());
        if (getIntent().hasExtra(Extras.TUJUAN_LAT)) {
            tujuan = new Location("tujuan");
            tujuan.setLatitude(getIntent().getDoubleExtra(Extras.TUJUAN_LAT, 0));
            tujuan.setLongitude(getIntent().getDoubleExtra(Extras.TUJUAN_LON, 0));
            namaTujuan = getIntent().getStringExtra(Extras.TUJUAN_NAMA);
            ivTujuan.setVisibility(View.VISIBLE);
            tvTujuan.setVisibility(View.VISIBLE);
            toolbar.setTitle("Arah ke " + namaTujuan);
        }

        if (!hub.hasCompass()) {
            tvHeading.setText("✕");
            tvArah.setText("Perangkat ini tidak punya sensor magnetometer");
        }
        if (!hub.hasAccelerometer()) tvShake.setText("Perangkat ini tidak punya akselerometer");
        onStep(0);
    }

    @SuppressLint("MissingPermission")
    @Override
    protected void onResume() {
        super.onResume();
        hub.start();
        updateSumberLangkah();
        if (tujuan != null && lm != null && ContextCompat.checkSelfPermission(this,
                Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            try {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2000, 2, locListener);
            } catch (Exception ignored) {
            }
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        hub.stop();
        if (lm != null) lm.removeUpdates(locListener);
    }

    // ---------------------------------------------------------------- SensorHub.Listener

    @Override
    public void onHeading(float az) {
        tvHeading.setText(String.format(Locale.US, "%.0f°", az));
        tvArah.setText("Menghadap " + namaArah(az));
        ivKompas.setRotation(-az); // putar mawar kompas berlawanan arah hadap -> "U" selalu ke utara

        if (tujuan != null) {
            if (posisi == null) {
                tvTujuan.setText("Menunggu lokasi GPS untuk menghitung arah…");
                return;
            }
            float bearing = (posisi.bearingTo(tujuan) + 360) % 360; // arah tujuan dari utara
            ivTujuan.setRotation(bearing - az);                      // relatif terhadap arah hadap HP
            float jarak = posisi.distanceTo(tujuan);
            float beda = ((bearing - az + 540) % 360) - 180;
            String petunjuk = Math.abs(beda) < 15 ? "lurus di depanmu"
                    : beda > 0 ? "putar ke kanan " + Math.round(beda) + "°" : "putar ke kiri " + Math.round(-beda) + "°";
            tvTujuan.setText(namaTujuan + " • " + TempatAdapter.formatJarak(jarak) + " • " + petunjuk);
        }
    }

    @Override
    public void onStep(int total) {
        tvLangkah.setText(String.format(Locale.forLanguageTag("id-ID"), "%,d", total));
        tvLangkahInfo.setText("/ target " + target + " (≈ " + String.format(Locale.US, "%.2f", total * 0.75 / 1000) + " km)");
        pbTarget.setProgress(Math.min(100, target > 0 ? total * 100 / target : 0));
    }

    @Override
    public void onShake() {
        shakeCount++;
        tvShake.setText("📳 Goyangan terdeteksi! (" + shakeCount + "x, terakhir "
                + new SimpleDateFormat("HH.mm.ss", Locale.US).format(new Date()) + ")");
        Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE);
        if (v != null) v.vibrate(VibrationEffect.createOneShot(120, VibrationEffect.DEFAULT_AMPLITUDE));
    }

    @Override
    public void onRaw(float[] a, float[] m, float mag) {
        long now = System.currentTimeMillis();
        if (now - lastRawUi < 150) return; // batasi update UI
        lastRawUi = now;
        tvAccel.setText(String.format(Locale.US, "x=%6.2f  y=%6.2f  z=%6.2f\n|a| = %.2f m/s²  (%.2f g)",
                a[0], a[1], a[2], mag, mag / 9.81f));
        pbGaya.setProgress(Math.min(40, Math.round(mag)));
        tvMagnet.setText(String.format(Locale.US, "Magnetometer: x=%.1f y=%.1f z=%.1f µT", m[0], m[1], m[2]));
    }

    // ---------------------------------------------------------------- onClick dari XML (P02 pendekatan 1)

    public void resetLangkah(View v) {
        hub.resetSteps();
        onStep(0);
        Toast.makeText(this, "Langkah direset", Toast.LENGTH_SHORT).show();
    }

    public void mintaIzinAktivitas(View v) {
        izinLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION);
    }

    private void updateSumberLangkah() {
        boolean hw = hub.hasHardwareStepSensor();
        tvSumberLangkah.setText("Sumber: " + (hw ? "sensor step detector perangkat"
                : hub.stepSensorExists() ? "akselerometer (izin aktivitas fisik belum diberikan)"
                : "akselerometer (HP tidak punya step detector)"));
        btnIzin.setVisibility(!hw && hub.stepSensorExists() ? View.VISIBLE : View.GONE);
    }

    static String namaArah(float deg) {
        String[] d = {"Utara", "Timur Laut", "Timur", "Tenggara", "Selatan", "Barat Daya", "Barat", "Barat Laut"};
        return d[Math.round(((deg % 360) + 360) % 360 / 45f) % 8];
    }
}
