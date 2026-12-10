package com.example.navimaps;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.os.Bundle;
import android.view.View;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.progressindicator.LinearProgressIndicator;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Hub AI Side Quest:
 *  - profil pemain (level, XP, streak) dari SharedPreferences
 *  - quest aktif + tombol lanjut/lewati
 *  - "Cari side quest baru": pilih mood & durasi (dialog), lalu Gemini meracik 3 quest dari tempat nyata di sekitar
 *  - jurnal quest (ListView dari SQLite)
 */
public class QuestActivity extends AppCompatActivity {

    private DbHelper db;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final List<Quest> jurnal = new ArrayList<>();
    private QuestAdapter adapter;
    private Location me;

    private TextView tvLevel, tvGelar, tvXp, tvStreak, tvAktifJudul, tvAktifDesk;
    private LinearProgressIndicator pbXp, pbGacha;
    private View cardAktif;
    private MaterialButton btnGacha;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_quest);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        NavBar.setup(this, NavBar.QUEST, null); // layar tab: tanpa panah kembali, pakai tab bawah

        db = new DbHelper(this);
        me = Extras.myLocation(getIntent());
        if (me == null) me = lastKnown();

        tvLevel = findViewById(R.id.tvLevel);
        tvGelar = findViewById(R.id.tvGelar);
        tvXp = findViewById(R.id.tvXp);
        tvStreak = findViewById(R.id.tvStreak);
        pbXp = findViewById(R.id.pbXp);
        pbGacha = findViewById(R.id.pbGacha);
        cardAktif = findViewById(R.id.cardAktif);
        tvAktifJudul = findViewById(R.id.tvAktifJudul);
        tvAktifDesk = findViewById(R.id.tvAktifDesk);
        btnGacha = findViewById(R.id.btnGacha);

        ListView lv = findViewById(R.id.lvJurnal);
        lv.setEmptyView(findViewById(R.id.emptyView));
        adapter = new QuestAdapter(this, jurnal);
        lv.setAdapter(adapter);
        lv.setOnItemClickListener((p, v, pos, id) -> detailJurnal(jurnal.get(pos)));

        btnGacha.setOnClickListener(v -> pilihMood());
        findViewById(R.id.btnLanjut).setOnClickListener(v -> {
            Quest q = db.getActiveQuest();
            if (q != null) {
                startActivity(Extras.startQuest(this, q.id));
                finish();
            }
        });
        findViewById(R.id.btnBatal).setOnClickListener(v -> {
            Quest q = db.getActiveQuest();
            if (q == null) return;
            new MaterialAlertDialogBuilder(this)
                    .setTitle("Lewati quest ini?")
                    .setMessage("\"" + q.judul + "\" akan ditandai dilewati (tanpa XP).")
                    .setNegativeButton("Batal", null)
                    .setPositiveButton("Lewati", (d, w) -> {
                        q.status = Quest.DILEWATI;
                        q.selesai = System.currentTimeMillis();
                        db.updateQuest(q);
                        muat();
                    })
                    .show();
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        muat();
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

    private void muat() {
        int xp = Prefs.get(this).getInt(Prefs.XP, 0);
        int level = Prefs.level(xp);
        tvLevel.setText(String.valueOf(level));
        tvGelar.setText(Prefs.gelar(level));
        tvXp.setText(xp + " XP total • " + db.countQuestSelesai() + " quest selesai • "
                + (Prefs.XP_PER_LEVEL - xp % Prefs.XP_PER_LEVEL) + " XP lagi ke level " + (level + 1));
        pbXp.setProgress(xp % Prefs.XP_PER_LEVEL);
        int streak = Prefs.streakAktif(this);
        tvStreak.setText(streak > 0 ? "🔥\n" + streak + " hari" : "🔥\n0");

        Quest aktif = db.getActiveQuest();
        cardAktif.setVisibility(aktif != null ? View.VISIBLE : View.GONE);
        if (aktif != null) {
            tvAktifJudul.setText(aktif.emojiTingkat() + " " + aktif.judul);
            tvAktifDesk.setText(aktif.deskripsi + "\n" + aktif.ringkasSyarat());
        }

        jurnal.clear();
        jurnal.addAll(db.getQuestJournal());
        adapter.notifyDataSetChanged();
    }

    // ---------------------------------------------------------------- gacha quest

    private void pilihMood() {
        if (me == null) me = lastKnown();
        if (me == null) {
            Toast.makeText(this, "Lokasi GPS belum didapat. Buka peta dulu sampai titik biru muncul.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        View v = getLayoutInflater().inflate(R.layout.dialog_quest_mood, null);
        ChipGroup cgMood = v.findViewById(R.id.cgMood);
        ChipGroup cgDurasi = v.findViewById(R.id.cgDurasi);
        isiChip(cgMood, QuestGenerator.MOOD);
        isiChip(cgDurasi, QuestGenerator.DURASI);
        ((Chip) cgDurasi.getChildAt(1)).setChecked(true);

        new MaterialAlertDialogBuilder(this)
                .setTitle("🎲 Side quest baru")
                .setView(v)
                .setNegativeButton("Batal", null)
                .setPositiveButton("Gacha!", (d, w) -> {
                    int m = indeksTerpilih(cgMood), du = indeksTerpilih(cgDurasi);
                    generate(QuestGenerator.MOOD[m], du);
                })
                .show();
    }

    private void isiChip(ChipGroup g, String[] items) {
        for (String s : items) {
            Chip c = new Chip(this, null, com.google.android.material.R.attr.chipStyle);
            c.setText(s);
            c.setCheckable(true);
            c.setId(View.generateViewId());
            g.addView(c);
        }
        ((Chip) g.getChildAt(0)).setChecked(true);
    }

    private static int indeksTerpilih(ChipGroup g) {
        for (int i = 0; i < g.getChildCount(); i++) if (((Chip) g.getChildAt(i)).isChecked()) return i;
        return 0;
    }

    private void generate(String mood, int durasi) {
        btnGacha.setEnabled(false);
        btnGacha.setText("Gemini sedang meracik quest…");
        pbGacha.setVisibility(View.VISIBLE);
        final Location loc = me;
        final String nama = Prefs.get(this).getString(Prefs.NAMA, "");
        io.execute(() -> {
            List<Quest> hasil;
            String err = null;
            try {
                hasil = QuestGenerator.buat(loc, mood, durasi, nama);
            } catch (Exception e) {
                hasil = new ArrayList<>();
                err = e.getMessage();
            }
            final List<Quest> h = hasil;
            final String er = err;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                btnGacha.setEnabled(true);
                btnGacha.setText("🎲  Cari side quest baru");
                pbGacha.setVisibility(View.GONE);
                if (h.isEmpty()) {
                    Toast.makeText(this, "Gagal membuat quest" + (er != null ? ": " + er : ""), Toast.LENGTH_LONG).show();
                    return;
                }
                tampilkanPilihan(h);
            });
        });
    }

    private void tampilkanPilihan(List<Quest> pilihan) {
        String catatan = pilihan.get(0).catatan; // pesan jika memakai quest cadangan
        if (catatan != null) Toast.makeText(this, catatan, Toast.LENGTH_LONG).show();
        // (AlertDialog tidak bisa menampilkan message dan daftar sekaligus, jadi catatan ditampilkan sebagai Toast)
        new MaterialAlertDialogBuilder(this)
                .setTitle(catatan == null ? "✨ Pilih side quest-mu" : "Pilih side quest-mu (cadangan)")
                .setAdapter(new QuestAdapter(this, pilihan), (d, which) -> mulai(pilihan.get(which)))
                .setNegativeButton("Gacha ulang", (d, w) -> pilihMood())
                .setNeutralButton("Nanti", null)
                .show();
    }

    private void mulai(Quest q) {
        Quest lama = db.getActiveQuest();
        if (lama != null) { // hanya boleh satu quest aktif
            lama.status = Quest.DILEWATI;
            lama.selesai = System.currentTimeMillis();
            db.updateQuest(lama);
        }
        q.status = Quest.AKTIF;
        q.mulai = System.currentTimeMillis();
        q.catatan = null;
        q.id = db.insertQuest(q);
        Toast.makeText(this, "Quest dimulai! Ikuti petunjuk di peta.", Toast.LENGTH_SHORT).show();
        startActivity(Extras.startQuest(this, q.id)); // explicit intent + putExtra ke peta
        finish();
    }

    private void detailJurnal(Quest q) {
        String isi = q.deskripsi + "\n\n" + q.ringkasSyarat()
                + (q.langkah > 0 ? "\nLangkah tercatat: " + q.langkah : "")
                + (q.catatan != null && !q.catatan.isEmpty() ? "\n\n✨ " + q.catatan : "");
        MaterialAlertDialogBuilder b = new MaterialAlertDialogBuilder(this)
                .setTitle(q.emojiTingkat() + " " + q.judul)
                .setMessage(isi)
                .setPositiveButton("Tutup", null);
        if (Quest.SELESAI.equals(q.status)) {
            b.setNeutralButton("Bagikan", (d, w) -> bagikan(this, q));
        }
        b.setNegativeButton("Hapus", (d, w) -> {
            db.deleteQuest(q.id);
            muat();
        });
        b.show();
    }

    /** Bagikan pencapaian lewat implicit intent ACTION_SEND (P03). */
    static void bagikan(android.content.Context c, Quest q) {
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("text/plain");
        share.putExtra(Intent.EXTRA_TEXT, "⚔ Side quest selesai: \"" + q.judul + "\" (+" + q.xp + " XP)\n"
                + q.deskripsi + (q.langkah > 0 ? "\n👣 " + q.langkah + " langkah" : "")
                + (q.punyaTempat ? "\n📍 " + q.tempatNama : "")
                + "\n\n#SideQuest #ARAHIN");
        c.startActivity(Intent.createChooser(share, "Pamerkan quest-mu"));
    }

    @SuppressLint("MissingPermission")
    private Location lastKnown() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) return null;
        LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
        if (lm == null) return null;
        Location best = null;
        for (String p : lm.getProviders(true)) {
            Location l = lm.getLastKnownLocation(p);
            if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
        }
        return best;
    }
}
