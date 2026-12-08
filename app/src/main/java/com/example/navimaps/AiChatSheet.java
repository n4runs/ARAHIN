package com.example.navimaps;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.color.MaterialColors;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;

/**
 * Chat asisten navigasi berbasis Gemini.
 * Setiap pesan dikirim bersama konteks terbaru (lokasi GPS, tujuan, rute, status navigasi).
 */
final class AiChatSheet {

    interface Host {
        /** Ringkasan kondisi saat ini untuk dimasukkan ke instruksi sistem. */
        String currentContext();

        /** Minta input suara; hasilnya dikirim ke callback. */
        void requestSpeech(SpeechCallback cb);

        void runOnUi(Runnable r);
    }

    interface SpeechCallback {
        void onText(String text);
    }

    private static final String SYSTEM =
            "Kamu adalah asisten navigasi di aplikasi peta ARAHIN - Asisten Rute & Arah Interaktif (Indonesia). "
                    + "Jawab dalam bahasa Indonesia yang ramah, singkat dan jelas (maksimal 5 kalimat atau daftar pendek). "
                    + "Jangan gunakan format markdown seperti ** atau #. "
                    + "Gunakan data konteks di bawah (lokasi GPS, tujuan, rute) bila relevan. "
                    + "Jika ditanya hal yang tidak ada di konteks (mis. kondisi lalu lintas real-time), "
                    + "katakan terus terang bahwa kamu tidak punya data itu lalu beri saran umum. "
                    + "Jangan mengarang nama tempat yang spesifik; sarankan pengguna memakai fitur pencarian AI di aplikasi.\n\n";

    private static final String[] SUGGESTIONS = {
            "Tips buat side quest-ku",
            "Di mana saya sekarang?",
            "Berapa lama lagi sampai?",
            "Tips perjalanan ke tujuan",
            "Seberapa akurat GPS saya?",
            "Favorit mana yang paling dekat?",
    };

    private final Context ctx;
    private final Host host;
    private final ExecutorService io;
    private final List<GeminiClient.Turn> history = new ArrayList<>();

    private BottomSheetDialog dialog;
    private LinearLayout llMessages;
    private ScrollView sv;
    private EditText et;
    private View btnSend;
    private boolean busy;

    AiChatSheet(Context ctx, Host host, ExecutorService io) {
        this.ctx = ctx;
        this.host = host;
        this.io = io;
    }

    void show() {
        if (dialog == null) build();
        dialog.show();
    }

    private void build() {
        dialog = new BottomSheetDialog(ctx);
        View v = LayoutInflater.from(ctx).inflate(R.layout.sheet_chat, null);
        dialog.setContentView(v);
        dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        dialog.getBehavior().setSkipCollapsed(true);

        llMessages = v.findViewById(R.id.llMessages);
        sv = v.findViewById(R.id.svChat);
        et = v.findViewById(R.id.etChat);
        btnSend = v.findViewById(R.id.btnChatSend);

        btnSend.setOnClickListener(x -> send(et.getText().toString()));
        v.findViewById(R.id.btnChatMic).setOnClickListener(x -> host.requestSpeech(this::send));
        v.findViewById(R.id.btnChatReset).setOnClickListener(x -> {
            if (busy) return;
            history.clear();
            llMessages.removeAllViews();
            greet();
        });

        ChipGroup cg = v.findViewById(R.id.cgSuggest);
        for (String s : SUGGESTIONS) {
            Chip c = new Chip(ctx);
            c.setText(s);
            c.setOnClickListener(x -> send(s));
            cg.addView(c);
        }
        greet();
    }

    private void greet() {
        bubble("Halo! Saya asisten ARAHIN. Tanyakan soal lokasimu, rute, atau perjalananmu.", false);
        if (!GeminiClient.isConfigured()) {
            bubble("Catatan: API key Gemini belum diisi di local.properties, jadi saya belum bisa menjawab.", false);
        }
    }

    void send(String raw) {
        String text = raw == null ? "" : raw.trim();
        if (text.isEmpty() || busy) return;
        if (dialog != null && !dialog.isShowing()) dialog.show();
        et.setText("");
        bubble(text, true);
        history.add(new GeminiClient.Turn("user", text));
        TextView typing = bubble("Mengetik…", false);
        setBusy(true);

        final String system = SYSTEM + "KONTEKS SAAT INI:\n" + host.currentContext();
        final List<GeminiClient.Turn> snapshot = new ArrayList<>(history);
        io.execute(() -> {
            String reply;
            boolean ok;
            try {
                reply = GeminiClient.chat(system, snapshot);
                ok = true;
            } catch (GeminiClient.AiException e) {
                reply = "⚠ " + e.getMessage();
                ok = false;
            }
            final String r = reply;
            final boolean success = ok;
            host.runOnUi(() -> {
                typing.setText(r);
                if (success) history.add(new GeminiClient.Turn("model", r));
                else history.remove(history.size() - 1); // pesan gagal tidak disimpan
                setBusy(false);
                scrollDown();
            });
        });
    }

    private void setBusy(boolean b) {
        busy = b;
        btnSend.setEnabled(!b);
        btnSend.setAlpha(b ? 0.4f : 1f);
    }

    private TextView bubble(String text, boolean user) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tv.setTextIsSelectable(true);
        tv.setLineSpacing(0, 1.15f);
        tv.setBackgroundResource(user ? R.drawable.bg_bubble_user : R.drawable.bg_bubble_ai);
        tv.setTextColor(MaterialColors.getColor(llMessages, user
                ? com.google.android.material.R.attr.colorOnPrimaryContainer
                : com.google.android.material.R.attr.colorOnSurface));
        int p = dp(12);
        tv.setPadding(dp(14), p, dp(14), p);
        tv.setMaxWidth((int) (ctx.getResources().getDisplayMetrics().widthPixels * 0.78f));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = user ? Gravity.END : Gravity.START;
        lp.topMargin = dp(8);
        llMessages.addView(tv, lp);
        scrollDown();
        return tv;
    }

    private void scrollDown() {
        sv.post(() -> sv.smoothScrollTo(0, llMessages.getBottom()));
    }

    private int dp(int v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }
}
