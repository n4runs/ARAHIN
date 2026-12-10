package com.example.navimaps;

import android.content.Intent;
import android.location.Location;
import android.net.Uri;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SearchView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Daftar Tempat Favorit.
 *  - P05: ListView + custom ArrayAdapter (ViewHolder), dialog input, edit, hapus, cari
 *  - P04: data dari SQLite (DbHelper), ditutup di onStop()
 *  - P03: explicit intent + putExtra ke DetailTempatActivity, implicit intent ACTION_SEND
 *  - P7 : options menu (onCreateOptionsMenu / onOptionsItemSelected), Location.distanceTo
 */
public class FavoritActivity extends AppCompatActivity {

    private DbHelper db;
    private TempatAdapter adapter;
    private final List<Tempat> data = new ArrayList<>();
    private TextView tvRingkasan, tvEmpty;
    private Location asal;
    private String keyword = "";
    private boolean urutJarak;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_favorit);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        NavBar.setup(this, NavBar.FAVORIT, null); // layar tab: tanpa panah kembali, pakai tab bawah

        db = new DbHelper(this);
        asal = Extras.myLocation(getIntent()); // posisi GPS yang dititipkan MainActivity

        tvRingkasan = findViewById(R.id.tvRingkasan);
        tvEmpty = findViewById(R.id.tvEmpty);
        ListView lv = findViewById(R.id.lvTempat);
        lv.setEmptyView(findViewById(R.id.emptyView));
        adapter = new TempatAdapter(this, data);
        adapter.setAsal(asal);
        lv.setAdapter(adapter);

        // Klik: buka detail (explicit intent + putExtra)
        lv.setOnItemClickListener((parent, view, pos, id) -> {
            Tempat t = data.get(pos);
            Intent i = new Intent(FavoritActivity.this, DetailTempatActivity.class);
            i.putExtra(Extras.TEMPAT_ID, t.id);
            if (asal != null) {
                i.putExtra(Extras.MY_LAT, asal.getLatitude());
                i.putExtra(Extras.MY_LON, asal.getLongitude());
            }
            startActivity(i);
        });

        // Tekan lama: menu aksi cepat
        lv.setOnItemLongClickListener((parent, view, pos, id) -> {
            showAksi(data.get(pos));
            return true;
        });

        findViewById(R.id.fabTambah).setOnClickListener(v -> {
            Tempat baru = new Tempat();
            if (asal != null) {
                baru.lat = asal.getLatitude();
                baru.lon = asal.getLongitude();
            }
            TempatDialog.show(this, db, baru, t -> muatData());
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        muatData(); // muat ulang setiap kembali dari layar detail (data bisa berubah)
    }

    @Override
    protected void onStop() {
        super.onStop();
        db.close(); // materi P04: tutup database saat Activity tidak terlihat
    }

    private void muatData() {
        data.clear();
        data.addAll(db.getAllTempat(keyword));
        if (urutJarak && asal != null) {
            data.sort((a, b) -> Float.compare(TempatAdapter.jarakKe(asal, a), TempatAdapter.jarakKe(asal, b)));
        }
        adapter.notifyDataSetChanged();

        int total = db.countTempat();
        if (keyword.isEmpty()) {
            tvRingkasan.setText(total + " tempat tersimpan" + (asal != null ? " • jarak dari lokasimu sekarang" : ""));
            tvEmpty.setText("Belum ada tempat favorit.\nTekan + untuk menambah, atau tekan lama di peta lalu ★ Simpan.");
        } else {
            tvRingkasan.setText(String.format(Locale.US, "%d dari %d tempat cocok dengan \"%s\"", data.size(), total, keyword));
            tvEmpty.setText("Tidak ada tempat yang cocok dengan \"" + keyword + "\"");
        }
    }

    private void showAksi(Tempat t) {
        String[] aksi = {"Navigasi ke sini", "Edit", "Bagikan lokasi", "Hapus"};
        new MaterialAlertDialogBuilder(this)
                .setTitle(Tempat.emoji(t.kategori) + "  " + t.nama)
                .setItems(aksi, (d, which) -> {
                    switch (which) {
                        case 0:
                            startActivity(Extras.navigateTo(this, t.lat, t.lon, t.nama, t.alamat));
                            finish();
                            break;
                        case 1:
                            TempatDialog.show(this, db, t, x -> muatData());
                            break;
                        case 2:
                            bagikan(t);
                            break;
                        case 3:
                            konfirmasiHapus(t);
                            break;
                    }
                })
                .show();
    }

    private void bagikan(Tempat t) {
        // Implicit intent ACTION_SEND (materi P03)
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("text/plain");
        share.putExtra(Intent.EXTRA_TEXT, t.nama + "\n" + (t.alamat == null ? "" : t.alamat + "\n")
                + String.format(Locale.US, "https://www.openstreetmap.org/?mlat=%.6f&mlon=%.6f#map=18/%.6f/%.6f",
                t.lat, t.lon, t.lat, t.lon));
        startActivity(Intent.createChooser(share, "Bagikan lokasi lewat"));
    }

    private void konfirmasiHapus(Tempat t) {
        new MaterialAlertDialogBuilder(this)
                .setTitle("Hapus tempat?")
                .setMessage("\"" + t.nama + "\" akan dihapus dari daftar favorit.")
                .setNegativeButton("Batal", null)
                .setPositiveButton("Hapus", (d, w) -> {
                    db.deleteTempat(t.id);
                    muatData();
                    Toast.makeText(this, "Tempat dihapus", Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    // ---------------------------------------------------------------- options menu (pola materi P7)

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_favorit, menu);

        MenuItem cari = menu.findItem(R.id.action_cari);
        SearchView sv = (SearchView) cari.getActionView();
        if (sv != null) {
            sv.setQueryHint("Cari nama, kategori, alamat…");
            sv.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
                @Override
                public boolean onQueryTextSubmit(String q) {
                    return false;
                }

                @Override
                public boolean onQueryTextChange(String q) {
                    keyword = q == null ? "" : q.trim();
                    muatData();
                    return true;
                }
            });
        }
        MenuItem urut = menu.findItem(R.id.action_urut_jarak);
        urut.setChecked(urutJarak);
        urut.setEnabled(asal != null);
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_urut_jarak) {
            urutJarak = !item.isChecked();
            item.setChecked(urutJarak);
            muatData();
            return true;
        } else if (id == R.id.action_hapus_semua) {
            if (data.isEmpty()) return true;
            new MaterialAlertDialogBuilder(this)
                    .setTitle("Hapus semua tempat?")
                    .setMessage("Seluruh " + db.countTempat() + " tempat favorit akan dihapus permanen.")
                    .setNegativeButton("Batal", null)
                    .setPositiveButton("Hapus semua", (d, w) -> {
                        for (Tempat t : db.getAllTempat(null)) db.deleteTempat(t.id);
                        muatData();
                    })
                    .show();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    /** Dipakai DetailTempatActivity juga: buka lokasi di aplikasi peta lain (implicit intent geo:). */
    static Intent geoIntent(Tempat t) {
        Uri uri = Uri.parse(String.format(Locale.US, "geo:%.6f,%.6f?q=%.6f,%.6f(%s)",
                t.lat, t.lon, t.lat, t.lon, Uri.encode(t.nama)));
        return new Intent(Intent.ACTION_VIEW, uri);
    }
}
