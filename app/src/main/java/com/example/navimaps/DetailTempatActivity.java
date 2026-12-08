package com.example.navimaps;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.location.Location;
import android.net.Uri;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.progressindicator.LinearProgressIndicator;

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Detail satu tempat favorit.
 *  - P03: menerima data via getIntent().getLongExtra(), implicit intent (DIAL, SEND, VIEW geo:, VIEW web)
 *  - P04: baca/ubah/hapus baris SQLite
 *  - P7 : jarak dari posisi pengguna dengan Location.distanceTo()
 *  - AI : Gemini menjelaskan tempat & memberi tips
 */
public class DetailTempatActivity extends AppCompatActivity {

    private static final String AI_SYSTEM =
            "Kamu pemandu lokal di Indonesia. Jelaskan tempat yang diberikan secara singkat dalam bahasa Indonesia: "
                    + "apa kemungkinan jenis tempatnya, waktu terbaik berkunjung, dan 2-3 tips praktis (parkir, keramaian, "
                    + "transportasi). Jika tidak yakin tentang tempat spesifik itu, katakan terus terang dan beri saran umum "
                    + "berdasarkan kategori dan lokasinya. Tanpa markdown **. Maksimal 110 kata.";

    private DbHelper db;
    private long id;
    private Tempat tempat;
    private Location asal;
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    private TextView tvEmoji, tvNama, tvJarak, tvAlamat, tvKoordinat, tvCatatan, lblCatatan, tvAi;
    private Chip chipKategori;
    private MaterialButton btnTelepon, btnTanyaAi;
    private LinearProgressIndicator pbAi;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_detail_tempat);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        // Ambil data titipan dari FavoritActivity (putExtra -> getExtra)
        id = getIntent().getLongExtra(Extras.TEMPAT_ID, -1);
        asal = Extras.myLocation(getIntent());
        db = new DbHelper(this);

        tvEmoji = findViewById(R.id.tvEmoji);
        tvNama = findViewById(R.id.tvNama);
        chipKategori = findViewById(R.id.chipKategori);
        tvJarak = findViewById(R.id.tvJarak);
        tvAlamat = findViewById(R.id.tvAlamat);
        tvKoordinat = findViewById(R.id.tvKoordinat);
        lblCatatan = findViewById(R.id.lblCatatan);
        tvCatatan = findViewById(R.id.tvCatatan);
        tvAi = findViewById(R.id.tvAi);
        pbAi = findViewById(R.id.pbAi);
        btnTelepon = findViewById(R.id.btnTelepon);
        btnTanyaAi = findViewById(R.id.btnTanyaAi);

        findViewById(R.id.btnNavigasi).setOnClickListener(v -> {
            startActivity(Extras.navigateTo(this, tempat.lat, tempat.lon, tempat.nama, tempat.alamat));
            finish();
        });
        btnTelepon.setOnClickListener(v -> {
            // ACTION_DIAL: buka aplikasi telepon dengan nomor terisi (tanpa izin CALL_PHONE)
            bukaIntent(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + tempat.telepon)));
        });
        findViewById(R.id.btnBagikan).setOnClickListener(v -> {
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("text/plain");
            share.putExtra(Intent.EXTRA_SUBJECT, tempat.nama);
            share.putExtra(Intent.EXTRA_TEXT, tempat.nama + "\n"
                    + (isi(tempat.alamat) ? tempat.alamat + "\n" : "")
                    + String.format(Locale.US, "https://www.openstreetmap.org/?mlat=%.6f&mlon=%.6f#map=18/%.6f/%.6f",
                    tempat.lat, tempat.lon, tempat.lat, tempat.lon));
            startActivity(Intent.createChooser(share, "Bagikan lokasi lewat"));
        });
        findViewById(R.id.btnBukaPeta).setOnClickListener(v -> bukaIntent(FavoritActivity.geoIntent(tempat)));
        findViewById(R.id.btnWeb).setOnClickListener(v -> bukaIntent(new Intent(Intent.ACTION_VIEW,
                Uri.parse("https://www.google.com/search?q=" + Uri.encode(tempat.nama + " "
                        + (isi(tempat.alamat) ? tempat.alamat : ""))))));
        findViewById(R.id.btnKompas).setOnClickListener(v -> {
            Intent i = new Intent(this, SensorActivity.class);
            i.putExtra(Extras.TUJUAN_LAT, tempat.lat);
            i.putExtra(Extras.TUJUAN_LON, tempat.lon);
            i.putExtra(Extras.TUJUAN_NAMA, tempat.nama);
            if (asal != null) {
                i.putExtra(Extras.MY_LAT, asal.getLatitude());
                i.putExtra(Extras.MY_LON, asal.getLongitude());
            }
            startActivity(i);
        });
        btnTanyaAi.setOnClickListener(v -> tanyaAi());
    }

    @Override
    protected void onResume() {
        super.onResume();
        tempat = db.getTempat(id);
        if (tempat == null) { // sudah dihapus
            Toast.makeText(this, "Tempat tidak ditemukan", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        tampilkan();
    }

    @Override
    protected void onStop() {
        super.onStop();
        db.close();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdownNow();
    }

    private void tampilkan() {
        tvEmoji.setText(Tempat.emoji(tempat.kategori));
        tvNama.setText(tempat.nama);
        chipKategori.setText(tempat.kategori);
        float jarak = TempatAdapter.jarakKe(asal, tempat);
        tvJarak.setText(jarak < 0 ? "" : TempatAdapter.formatJarak(jarak) + " dari lokasimu");
        tvAlamat.setText(isi(tempat.alamat) ? tempat.alamat : "(alamat tidak diisi)");
        tvKoordinat.setText(String.format(Locale.US, "%.6f, %.6f", tempat.lat, tempat.lon));
        boolean adaCatatan = isi(tempat.catatan);
        lblCatatan.setVisibility(adaCatatan ? View.VISIBLE : View.GONE);
        tvCatatan.setVisibility(adaCatatan ? View.VISIBLE : View.GONE);
        tvCatatan.setText(tempat.catatan);
        btnTelepon.setEnabled(isi(tempat.telepon));
    }

    private void tanyaAi() {
        btnTanyaAi.setEnabled(false);
        pbAi.setVisibility(View.VISIBLE);
        tvAi.setText("Gemini sedang berpikir…");
        String prompt = "Nama tempat: " + tempat.nama + "\nKategori: " + tempat.kategori
                + "\nAlamat: " + (isi(tempat.alamat) ? tempat.alamat : "-")
                + String.format(Locale.US, "\nKoordinat: %.5f, %.5f", tempat.lat, tempat.lon)
                + (isi(tempat.catatan) ? "\nCatatan pengguna: " + tempat.catatan : "");
        io.execute(() -> {
            String hasil;
            try {
                hasil = GeminiClient.ask(AI_SYSTEM, prompt);
            } catch (GeminiClient.AiException e) {
                hasil = "⚠ " + e.getMessage();
            }
            final String h = hasil;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                pbAi.setVisibility(View.GONE);
                tvAi.setText(h);
                btnTanyaAi.setEnabled(true);
                btnTanyaAi.setText("Tanya lagi");
            });
        });
    }

    private void bukaIntent(Intent i) {
        try {
            startActivity(i);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "Tidak ada aplikasi yang bisa membuka ini", Toast.LENGTH_SHORT).show();
        }
    }

    private static boolean isi(String s) {
        return s != null && !s.trim().isEmpty();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_detail, menu);
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.id.action_edit) {
            TempatDialog.show(this, db, tempat, t -> tampilkan());
            return true;
        } else if (item.getItemId() == R.id.action_hapus) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle("Hapus tempat?")
                    .setMessage("\"" + tempat.nama + "\" akan dihapus dari daftar favorit.")
                    .setNegativeButton("Batal", null)
                    .setPositiveButton("Hapus", (d, w) -> {
                        db.deleteTempat(tempat.id);
                        Toast.makeText(this, "Tempat dihapus", Toast.LENGTH_SHORT).show();
                        finish();
                    })
                    .show();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}
