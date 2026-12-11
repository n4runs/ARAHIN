package com.example.navimaps;

import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.widget.ListView;
import android.widget.TextView;

import android.content.Intent;
import android.widget.ArrayAdapter;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashSet;
import java.util.Set;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Riwayat dengan dua daftar (ListView, P05) dari SQLite (P04):
 *  - Aktivitas  : hasil Rekam Jalan. Klik = layar ringkasan, tekan lama = hapus. Atas: total minggu ini + streak.
 *  - Perjalanan : tercatat otomatis saat navigasi. Klik = dialog detail + evaluasi AI, tekan lama = hapus.
 */
public class RiwayatActivity extends AppCompatActivity {

    private static final Locale ID = Locale.forLanguageTag("id-ID");
    private static final String AI_SYSTEM =
            "Kamu pelatih perjalanan yang ramah. Evaluasi satu perjalanan pengguna dalam bahasa Indonesia: "
                    + "bandingkan jarak rencana vs jarak tempuh GPS (apakah sempat keluar jalur), hitung kecepatan rata-rata, "
                    + "jika jalan kaki atau sepeda perkirakan kalori yang terbakar (sebut sebagai perkiraan kasar), "
                    + "lalu beri 1-2 saran. Tanpa markdown **. Maksimal 90 kata.";

    private DbHelper db;
    private static final String PREF_TAB = "riwayat_tab"; // 0 = aktivitas, 1 = perjalanan

    private RiwayatAdapter adapter;
    private AktivitasAdapter aktAdapter;
    private final List<Perjalanan> data = new ArrayList<>();
    private final List<Aktivitas> aktivitas = new ArrayList<>();
    private TextView tvTotalTrip, tvTotalJarak, tvTotalLangkah, lblTotal1, lblTotal2, lblTotal3, emptyView;
    private ListView lv;
    private boolean tabAktivitas = true;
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
        lblTotal1 = findViewById(R.id.lblTotal1);
        lblTotal2 = findViewById(R.id.lblTotal2);
        lblTotal3 = findViewById(R.id.lblTotal3);
        emptyView = findViewById(R.id.emptyView);

        lv = findViewById(R.id.lvRiwayat);
        lv.setEmptyView(emptyView);
        adapter = new RiwayatAdapter(this, data);
        aktAdapter = new AktivitasAdapter(this, aktivitas);

        tabAktivitas = Prefs.get(this).getInt(PREF_TAB, 0) == 0;
        MaterialButtonToggleGroup tg = findViewById(R.id.tgRiwayat);
        tg.check(tabAktivitas ? R.id.btnTabAktivitas : R.id.btnTabPerjalanan);
        tg.addOnButtonCheckedListener((g, id, checked) -> {
            if (!checked) return;
            tabAktivitas = id == R.id.btnTabAktivitas;
            Prefs.get(this).edit().putInt(PREF_TAB, tabAktivitas ? 0 : 1).apply();
            muatData();
        });

        lv.setOnItemClickListener((p, v, pos, id) -> {
            if (tabAktivitas) {
                Intent i = new Intent(this, AktivitasActivity.class);
                i.putExtra(Extras.AKTIVITAS_ID, aktivitas.get(pos).id);
                startActivity(i);
            } else {
                showDetail(data.get(pos));
            }
        });
        lv.setOnItemLongClickListener((p, v, pos, id) -> {
            if (tabAktivitas) {
                Aktivitas a = aktivitas.get(pos);
                new MaterialAlertDialogBuilder(this)
                        .setTitle("Hapus aktivitas ini?")
                        .setMessage(a.nama + " (" + Aktivitas.formatKm(a.jarak) + " km) beserta jejak GPS-nya akan dihapus.")
                        .setNegativeButton("Batal", null)
                        .setPositiveButton("Hapus", (d, w) -> {
                            db.deleteAktivitas(a.id);
                            muatData();
                        })
                        .show();
                return true;
            }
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
        if (tabAktivitas) muatAktivitas();
        else muatPerjalanan();
    }

    /** Daftar aktivitas + total minggu ini (sejak Senin 00.00) dan streak hari beruntun. */
    private void muatAktivitas() {
        aktivitas.clear();
        aktivitas.addAll(db.getAllAktivitas());
        setAdapter(aktAdapter);
        emptyView.setText("Belum ada aktivitas.\nTekan tombol rekam (●) di peta untuk merekam jalan kaki: "
                + "jarak, pace, langkah, dan jejak rutemu tersimpan di sini.");

        Calendar c = Calendar.getInstance();
        c.setFirstDayOfWeek(Calendar.MONDAY);
        c.set(Calendar.DAY_OF_WEEK, Calendar.MONDAY);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        if (c.getTimeInMillis() > System.currentTimeMillis()) c.add(Calendar.WEEK_OF_YEAR, -1);
        long senin = c.getTimeInMillis();
        double m = 0;
        int langkah = 0;
        Set<Long> hari = new HashSet<>();
        for (Aktivitas a : aktivitas) {
            if (a.mulai >= senin) {
                m += a.jarak;
                langkah += a.langkah;
            }
            hari.add(hariKe(a.mulai));
        }
        // streak: hari beruntun yang ada aktivitasnya, dihitung mundur dari hari ini (atau kemarin)
        long today = hariKe(System.currentTimeMillis());
        long d = hari.contains(today) ? today : today - 1;
        int streak = 0;
        while (hari.contains(d)) {
            streak++;
            d--;
        }
        tvTotalTrip.setText(String.valueOf(streak));
        lblTotal1.setText("hari beruntun");
        tvTotalJarak.setText(String.format(ID, "%.1f km", m / 1000));
        lblTotal2.setText("jarak minggu ini");
        tvTotalLangkah.setText(String.format(ID, "%,d", langkah));
        lblTotal3.setText("langkah minggu ini");
    }

    /** Nomor hari lokal (untuk membandingkan tanggal tanpa jam). */
    private static long hariKe(long ms) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        return (ms + c.get(Calendar.ZONE_OFFSET) + c.get(Calendar.DST_OFFSET)) / 86_400_000L;
    }

    private void setAdapter(ArrayAdapter<?> a) {
        if (lv.getAdapter() != a) lv.setAdapter(a);
        else a.notifyDataSetChanged();
    }

    private void muatPerjalanan() {
        setAdapter(adapter);
        emptyView.setText("Belum ada riwayat.\nMulai navigasi ke suatu tujuan, perjalananmu akan tercatat otomatis di sini.");
        lblTotal1.setText("perjalanan");
        lblTotal2.setText("jarak tempuh GPS");
        lblTotal3.setText("langkah");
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
        if (item.getItemId() == R.id.action_hapus_semua && tabAktivitas) {
            if (aktivitas.isEmpty()) return true;
            new MaterialAlertDialogBuilder(this)
                    .setTitle("Hapus semua aktivitas?")
                    .setMessage("Seluruh " + aktivitas.size() + " aktivitas beserta jejak GPS-nya akan dihapus permanen.")
                    .setNegativeButton("Batal", null)
                    .setPositiveButton("Hapus semua", (d, w) -> {
                        db.deleteAllAktivitas();
                        muatData();
                    })
                    .show();
            return true;
        }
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
