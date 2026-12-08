package com.example.navimaps;

import android.content.Context;
import android.location.Location;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;

import androidx.annotation.NonNull;

import java.util.List;
import java.util.Locale;

/**
 * Custom ArrayAdapter + ViewHolder pattern (materi P05) untuk daftar tempat favorit.
 * Jarak dihitung dengan Location.distanceTo() (materi P7 "Menghitung Jarak Lokasi").
 */
public class TempatAdapter extends ArrayAdapter<Tempat> {

    private Location asal; // posisi pengguna, boleh null

    /** ViewHolder: menyimpan referensi view agar findViewById tidak dipanggil berulang saat scroll. */
    private static class ViewHolder {
        TextView tvEmoji, tvNama, tvInfo, tvJarak;
    }

    public TempatAdapter(Context context, List<Tempat> data) {
        super(context, R.layout.item_tempat, data);
    }

    public void setAsal(Location asal) {
        this.asal = asal;
    }

    @NonNull
    @Override
    public View getView(int position, View convertView, @NonNull ViewGroup parent) {
        ViewHolder h;
        if (convertView == null) {
            convertView = LayoutInflater.from(getContext()).inflate(R.layout.item_tempat, parent, false);
            h = new ViewHolder();
            h.tvEmoji = convertView.findViewById(R.id.tvEmoji);
            h.tvNama = convertView.findViewById(R.id.tvNama);
            h.tvInfo = convertView.findViewById(R.id.tvInfo);
            h.tvJarak = convertView.findViewById(R.id.tvJarak);
            convertView.setTag(h);
        } else {
            h = (ViewHolder) convertView.getTag(); // View daur ulang (recycling)
        }

        Tempat t = getItem(position);
        if (t == null) return convertView;
        h.tvEmoji.setText(Tempat.emoji(t.kategori));
        h.tvNama.setText(t.nama);
        String alamat = t.alamat == null || t.alamat.isEmpty()
                ? String.format(Locale.US, "%.5f, %.5f", t.lat, t.lon) : t.alamat;
        h.tvInfo.setText(t.kategori + " • " + alamat);
        float jarak = jarakKe(asal, t);
        h.tvJarak.setText(jarak < 0 ? "" : formatJarak(jarak));
        return convertView;
    }

    /** Jarak (meter) dari asal ke tempat, -1 jika posisi asal belum diketahui. */
    public static float jarakKe(Location asal, Tempat t) {
        if (asal == null) return -1;
        Location tujuan = new Location("tujuan");
        tujuan.setLatitude(t.lat);
        tujuan.setLongitude(t.lon);
        return asal.distanceTo(tujuan);
    }

    public static String formatJarak(double m) {
        if (m < 1000) return Math.round(m) + " m";
        return String.format(Locale.forLanguageTag("id-ID"), "%.1f km", m / 1000);
    }
}
