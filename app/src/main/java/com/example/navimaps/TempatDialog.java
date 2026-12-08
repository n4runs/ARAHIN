package com.example.navimaps;

import android.app.Activity;
import android.location.Address;
import android.location.Geocoder;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputLayout;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;

/**
 * Dialog input tempat (materi P05: AlertDialog + LayoutInflater).
 * Dipakai untuk TAMBAH (t.id == 0) maupun EDIT (t.id > 0), lalu menyimpan ke SQLite (P04).
 * Field alamat bisa diubah jadi koordinat lewat android.location.Geocoder (materi P7).
 */
public final class TempatDialog {

    public interface OnSaved {
        void onSaved(Tempat t);
    }

    private TempatDialog() {}

    public static void show(Activity act, DbHelper db, Tempat t, OnSaved cb) {
        View v = LayoutInflater.from(act).inflate(R.layout.dialog_tempat, null);
        EditText etNama = v.findViewById(R.id.etNama);
        MaterialAutoCompleteTextView acKategori = v.findViewById(R.id.acKategori);
        EditText etAlamat = v.findViewById(R.id.etAlamat);
        EditText etLat = v.findViewById(R.id.etLat);
        EditText etLon = v.findViewById(R.id.etLon);
        EditText etTelepon = v.findViewById(R.id.etTelepon);
        EditText etCatatan = v.findViewById(R.id.etCatatan);
        TextInputLayout tilAlamat = v.findViewById(R.id.tilAlamat);

        acKategori.setAdapter(new ArrayAdapter<>(act, android.R.layout.simple_list_item_1, Tempat.KATEGORI));
        acKategori.setText(t.kategori != null ? t.kategori : Tempat.KATEGORI[0], false);
        etNama.setText(t.nama);
        etAlamat.setText(t.alamat);
        if (t.lat != 0 || t.lon != 0) {
            etLat.setText(String.format(Locale.US, "%.6f", t.lat));
            etLon.setText(String.format(Locale.US, "%.6f", t.lon));
        }
        etTelepon.setText(t.telepon);
        etCatatan.setText(t.catatan);

        // Geocoder: alamat -> koordinat (I/O, jadi dijalankan di background thread)
        tilAlamat.setEndIconOnClickListener(x -> {
            String q = etAlamat.getText().toString().trim();
            if (q.isEmpty()) {
                tilAlamat.setError("Isi alamat dulu");
                return;
            }
            tilAlamat.setError(null);
            tilAlamat.setHelperText("Mencari koordinat…");
            Executors.newSingleThreadExecutor().execute(() -> {
                Address a = geocode(act, q);
                act.runOnUiThread(() -> {
                    if (a == null) {
                        tilAlamat.setHelperText(null);
                        tilAlamat.setError("Alamat tidak ditemukan");
                        return;
                    }
                    etLat.setText(String.format(Locale.US, "%.6f", a.getLatitude()));
                    etLon.setText(String.format(Locale.US, "%.6f", a.getLongitude()));
                    if (a.getMaxAddressLineIndex() >= 0) etAlamat.setText(a.getAddressLine(0));
                    tilAlamat.setHelperText("Koordinat ditemukan ✓");
                });
            });
        });

        AlertDialog dlg = new MaterialAlertDialogBuilder(act)
                .setTitle(t.id == 0 ? "Simpan tempat" : "Edit tempat")
                .setView(v)
                .setPositiveButton("Simpan", null) // listener dipasang manual agar dialog tidak tertutup saat validasi gagal
                .setNegativeButton("Batal", null)
                .show();

        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(x -> {
            String nama = etNama.getText().toString().trim();
            if (nama.isEmpty()) {
                etNama.setError("Nama wajib diisi");
                return;
            }
            double lat, lon;
            try {
                lat = Double.parseDouble(etLat.getText().toString().trim());
                lon = Double.parseDouble(etLon.getText().toString().trim());
            } catch (NumberFormatException e) {
                etLat.setError("Koordinat belum valid");
                return;
            }
            if (lat < -90 || lat > 90 || lon < -180 || lon > 180) {
                etLat.setError("Di luar jangkauan");
                return;
            }
            t.nama = nama;
            t.kategori = acKategori.getText().toString();
            t.alamat = etAlamat.getText().toString().trim();
            t.lat = lat;
            t.lon = lon;
            t.telepon = etTelepon.getText().toString().trim();
            t.catatan = etCatatan.getText().toString().trim();

            if (t.id == 0) {
                t.dibuat = System.currentTimeMillis();
                t.id = db.insertTempat(t);
                Toast.makeText(act, "Tersimpan ke Tempat Favorit", Toast.LENGTH_SHORT).show();
            } else {
                db.updateTempat(t);
                Toast.makeText(act, "Perubahan disimpan", Toast.LENGTH_SHORT).show();
            }
            dlg.dismiss();
            if (cb != null) cb.onSaved(t);
        });
    }

    /** Geocoding alamat -> koordinat dengan Geocoder bawaan Android. Null jika gagal. */
    @SuppressWarnings("deprecation")
    public static Address geocode(Activity act, String q) {
        if (!Geocoder.isPresent()) return null;
        try {
            List<Address> list = new Geocoder(act, Locale.forLanguageTag("id-ID")).getFromLocationName(q, 1);
            return list != null && !list.isEmpty() ? list.get(0) : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** Reverse geocoding koordinat -> alamat. Null jika gagal. */
    @SuppressWarnings("deprecation")
    public static String reverseGeocode(Activity act, double lat, double lon) {
        if (!Geocoder.isPresent()) return null;
        try {
            List<Address> list = new Geocoder(act, Locale.forLanguageTag("id-ID")).getFromLocation(lat, lon, 1);
            if (list == null || list.isEmpty() || list.get(0).getMaxAddressLineIndex() < 0) return null;
            return list.get(0).getAddressLine(0);
        } catch (Exception e) {
            return null;
        }
    }
}
