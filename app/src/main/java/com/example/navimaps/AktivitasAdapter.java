package com.example.navimaps;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;

import androidx.annotation.NonNull;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Adapter + ViewHolder (P05) untuk daftar aktivitas Rekam Jalan di layar Riwayat. */
public class AktivitasAdapter extends ArrayAdapter<Aktivitas> {

    private static final Locale ID = Locale.forLanguageTag("id-ID");

    private static class ViewHolder {
        TrackView track;
        TextView tvNama, tvWaktu, tvStatistik;
    }

    public AktivitasAdapter(Context context, List<Aktivitas> data) {
        super(context, R.layout.item_aktivitas, data);
    }

    @NonNull
    @Override
    public View getView(int position, View convertView, @NonNull ViewGroup parent) {
        ViewHolder h;
        if (convertView == null) {
            convertView = LayoutInflater.from(getContext()).inflate(R.layout.item_aktivitas, parent, false);
            h = new ViewHolder();
            h.track = convertView.findViewById(R.id.track);
            h.tvNama = convertView.findViewById(R.id.tvNama);
            h.tvWaktu = convertView.findViewById(R.id.tvWaktu);
            h.tvStatistik = convertView.findViewById(R.id.tvStatistik);
            convertView.setTag(h);
        } else {
            h = (ViewHolder) convertView.getTag();
        }
        Aktivitas a = getItem(position);
        if (a == null) return convertView;
        h.track.setJejak(a.jejak);
        h.tvNama.setText(a.nama);
        h.tvWaktu.setText(new SimpleDateFormat("EEE, d MMM yyyy • HH.mm", ID).format(new Date(a.mulai)));
        h.tvStatistik.setText(String.format(ID, "%s km · %s · %s /km · %,d langkah",
                Aktivitas.formatKm(a.jarak), Aktivitas.formatWaktu(a.durasi),
                Aktivitas.formatPace(a.paceDetikPerKm()), a.langkah));
        return convertView;
    }
}
