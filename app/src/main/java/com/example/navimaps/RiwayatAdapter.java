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

/** Custom ArrayAdapter + ViewHolder (P05) untuk riwayat perjalanan. */
public class RiwayatAdapter extends ArrayAdapter<Perjalanan> {

    private static final Locale ID = Locale.forLanguageTag("id-ID");

    private static class ViewHolder {
        TextView tvModa, tvTujuan, tvWaktu, tvStatistik, tvStatus;
    }

    public RiwayatAdapter(Context context, List<Perjalanan> data) {
        super(context, R.layout.item_riwayat, data);
    }

    @NonNull
    @Override
    public View getView(int position, View convertView, @NonNull ViewGroup parent) {
        ViewHolder h;
        if (convertView == null) {
            convertView = LayoutInflater.from(getContext()).inflate(R.layout.item_riwayat, parent, false);
            h = new ViewHolder();
            h.tvModa = convertView.findViewById(R.id.tvModa);
            h.tvTujuan = convertView.findViewById(R.id.tvTujuan);
            h.tvWaktu = convertView.findViewById(R.id.tvWaktu);
            h.tvStatistik = convertView.findViewById(R.id.tvStatistik);
            h.tvStatus = convertView.findViewById(R.id.tvStatus);
            convertView.setTag(h);
        } else {
            h = (ViewHolder) convertView.getTag();
        }

        Perjalanan p = getItem(position);
        if (p == null) return convertView;
        h.tvModa.setText(emojiModa(p.moda));
        h.tvTujuan.setText(p.tujuan);
        h.tvWaktu.setText(new SimpleDateFormat("EEE, d MMM yyyy • HH.mm", ID).format(new Date(p.mulai)));
        h.tvStatistik.setText(statistik(p));
        boolean ok = Perjalanan.SELESAI.equals(p.status);
        h.tvStatus.setText(ok ? "✓ Tiba" : "Dibatalkan");
        h.tvStatus.setTextColor(ok ? 0xFF00FF9F : 0xFFFF3864);
        return convertView;
    }

    public static String statistik(Perjalanan p) {
        StringBuilder sb = new StringBuilder();
        sb.append(TempatAdapter.formatJarak(p.jarakTempuh)).append(" • ").append(formatDurasi(p.durasi));
        if (p.langkah > 0) sb.append(" • ").append(p.langkah).append(" langkah");
        return sb.toString();
    }

    public static String emojiModa(String moda) {
        if ("sepeda".equals(moda)) return "🚲";
        if ("jalan kaki".equals(moda)) return "🚶";
        return "🚗";
    }

    public static String formatDurasi(long detik) {
        long m = detik / 60, s = detik % 60;
        if (m >= 60) return (m / 60) + " j " + (m % 60) + " mnt";
        if (m > 0) return m + " mnt " + s + " dtk";
        return s + " dtk";
    }
}
