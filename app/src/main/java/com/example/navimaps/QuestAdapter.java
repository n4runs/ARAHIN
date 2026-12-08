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

/** Custom ArrayAdapter + ViewHolder (P05) untuk quest. */
public class QuestAdapter extends ArrayAdapter<Quest> {

    private static class ViewHolder {
        TextView tvTingkat, tvJudul, tvStatus, tvDeskripsi, tvSyarat;
    }

    public QuestAdapter(Context context, List<Quest> data) {
        super(context, R.layout.item_quest, data);
    }

    @NonNull
    @Override
    public View getView(int position, View convertView, @NonNull ViewGroup parent) {
        ViewHolder h;
        if (convertView == null) {
            convertView = LayoutInflater.from(getContext()).inflate(R.layout.item_quest, parent, false);
            h = new ViewHolder();
            h.tvTingkat = convertView.findViewById(R.id.tvTingkat);
            h.tvJudul = convertView.findViewById(R.id.tvJudul);
            h.tvStatus = convertView.findViewById(R.id.tvStatus);
            h.tvDeskripsi = convertView.findViewById(R.id.tvDeskripsi);
            h.tvSyarat = convertView.findViewById(R.id.tvSyarat);
            convertView.setTag(h);
        } else {
            h = (ViewHolder) convertView.getTag();
        }

        Quest q = getItem(position);
        if (q == null) return convertView;
        h.tvTingkat.setText(q.emojiTingkat());
        h.tvJudul.setText(q.judul);
        h.tvDeskripsi.setText(q.deskripsi);
        h.tvSyarat.setText(q.ringkasSyarat());

        switch (q.status == null ? "" : q.status) {
            case Quest.SELESAI:
                h.tvStatus.setText("✓ " + new SimpleDateFormat("d MMM", Locale.forLanguageTag("id-ID"))
                        .format(new Date(q.selesai)));
                h.tvStatus.setTextColor(0xFF00FF9F);
                break;
            case Quest.AKTIF:
                h.tvStatus.setText("● AKTIF");
                h.tvStatus.setTextColor(0xFFFCEE0A);
                break;
            case Quest.DILEWATI:
                h.tvStatus.setText("dilewati");
                h.tvStatus.setTextColor(0xFF5A6A90);
                break;
            default:
                h.tvStatus.setText(q.tingkat != null ? q.tingkat.toUpperCase(Locale.ROOT) : "");
                h.tvStatus.setTextColor(0xFF00F0FF);
        }
        return convertView;
    }
}
