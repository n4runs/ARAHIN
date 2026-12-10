package com.example.navimaps;

import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Riwayat perjalanan yang tercatat otomatis saat navigasi (SQLite, P04) ditampilkan dengan ListView (P05).
 * Klik item -> dialog detail + evaluasi AI. Tekan lama -> hapus.
 */
public class RiwayatActivity extends AppCompatActivity {

    private static final Locale ID = Locale.forLanguageTag("id-ID");
    private static final String AI_SYSTEM =
            "Kamu pelatih perjalanan yang ramah. Evaluasi satu perjalanan pengguna dalam bahasa Indonesia: "
                    + "bandingkan jarak rencana vs jarak tempuh GPS (apakah sempat keluar jalur), hitung kecepatan rata-rata, "
                    + "jika jalan kaki atau sepeda perkirakan kalori yang terbakar (sebut sebagai perkiraan kasar), "
                    + "lalu beri 1-2 saran. Tanpa markdown **. Maksimal 90 kata.";

    private DbHelper db;
    private RiwayatAdapter adapter;
    private final List<Perjalanan> data = new ArrayList<>();
    private TextView tvTotalTrip, tvTotalJarak, tvTotalLangkah;
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_riwayat);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        NavBar.setup(this, NavBar.RIWAYAT, null); // layar tab: tanpa panah kembali, pakai tab bawah

        db = new DbHelper(this);
        tvTotalTrip = findViewById(R.id.tvTotalTrip);
        tvTotalJarak = findViewById(R.id.tvTotalJarak);
        tvTotalLangkah = findViewById(R.id.tvTotalLangkah);

        ListView lv = findViewById(R.id.lvRiwayat);
        lv.setEmptyView(findViewById(R.id.emptyView));
        adapter = new RiwayatAdapter(this, data);
        lv.setAdapter(adapter);
        lv.setOnItemClickListener((p, v, pos, id) -> showDetail(data.get(pos)));
        lv.setOnItemLongClickListener((p, v, pos, id) -> {
            Perjalanan pj = data.get(pos);
            new MaterialAlertDialogBuilder(this)
                    .setTitle("Hapus riwayat ini?")
                    .setMessage("Perjalanan ke " + pj.tujuan + " akan dihapus.")
                    .setNegativeButton("Batal", null)
                    .setPositiveButton("Hapus", (d, w) -> {
                        db.deletePerjalanan(pj.id);
                        muatData();
                    })
                    .show();
            return true;
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        muatData();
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

    private void muatData() {
        data.clear();
        data.addAll(db.getAllPerjalanan());
        adapter.notifyDataSetChanged();

        double km = 0;
        int langkah = 0;
        for (Perjalanan p : data) {
            km += p.jarakTempuh;
            langkah += p.langkah;
        }
        tvTotalTrip.setText(String.valueOf(data.size()));
        tvTotalJarak.setText(String.format(ID, "%.1f km", km / 1000));
        tvTotalLangkah.setText(String.format(ID, "%,d", langkah));
    }

    private void showDetail(Perjalanan p) {
        String info = "Tujuan: " + p.tujuan
                + (p.alamat != null && !p.alamat.isEmpty() ? "\n" + p.alamat : "")
                + "\n\nModa: " + p.moda
                + "\nMulai: " + new SimpleDateFormat("d MMM yyyy, HH.mm", ID).format(new Date(p.mulai))
                + "\nSelesai: " + new SimpleDateFormat("HH.mm", ID).format(new Date(p.selesai))
                + "\nStatus: " + (Perjalanan.SELESAI.equals(p.status) ? "tiba di tujuan" : "dibatalkan")
                + "\n\nJarak rute rencana: " + TempatAdapter.formatJarak(p.jarakRute)
                + "\nJarak tempuh (GPS): " + TempatAdapter.formatJarak(p.jarakTempuh)
                + "\nDurasi: " + RiwayatAdapter.formatDurasi(p.durasi)
                + "\nLangkah (sensor): " + p.langkah;

        AlertDialog dlg = new MaterialAlertDialogBuilder(this)
                .setTitle(RiwayatAdapter.emojiModa(p.moda) + "  Detail perjalanan")
                .setMessage(info)
                .setPositiveButton("Tutup", null)
                .setNeutralButton("Evaluasi AI", null)
                .setNegativeButton("Ke sini lagi", (d, w) -> {
                    startActivity(Extras.navigateTo(this, p.lat, p.lon, p.tujuan, p.alamat));
                    finish();
                })
                .show();

        dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            v.setEnabled(false);
            dlg.setMessage(info + "\n\n✨ Gemini sedang mengevaluasi…");
            io.execute(() -> {
                String hasil;
                try {
                    hasil = GeminiClient.ask(AI_SYSTEM, info);
                } catch (GeminiClient.AiException e) {
                    hasil = "⚠ " + e.getMessage();
                }
                final String h = hasil;
                runOnUiThread(() -> {
                    if (dlg.isShowing()) dlg.setMessage(info + "\n\n✨ Evaluasi AI:\n" + h);
                });
            });
        });
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_riwayat, menu);
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.id.action_hapus_semua) {
            if (data.isEmpty()) return true;
            new MaterialAlertDialogBuilder(this)
                    .setTitle("Hapus semua riwayat?")
                    .setMessage("Seluruh " + data.size() + " catatan perjalanan akan dihapus permanen.")
                    .setNegativeButton("Batal", null)
                    .setPositiveButton("Hapus semua", (d, w) -> {
                        db.deleteAllPerjalanan();
                        muatData();
                    })
                    .show();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}
