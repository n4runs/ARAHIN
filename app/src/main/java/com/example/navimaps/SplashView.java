package com.example.navimaps;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.google.android.material.progressindicator.LinearProgressIndicator;

import java.util.Random;

/**
 * Layar pembuka ala HUD cyberpunk.
 *  - Selama menunggu: judul ber-glitch, baris status "boot" (PETA / LOKASI / TEMPAT), garis pindai.
 *  - {@link #dismiss(Runnable)}: tampilan dipotret jadi bitmap lalu "meleleh" turun per kolom
 *    (kolom jatuh bergantian dengan percepatan), dengan tepi neon cyan/magenta dan pita glitch
 *    horizontal di awal. Peta yang sudah siap terlihat di baliknya.
 */
public class SplashView extends FrameLayout {

    public static final int MAP = 0, GPS = 1, POI = 2;
    public static final int WAIT = 0, OK = 1, SKIP = 2;

    private static final int COLS = 22;
    private static final float MAX_DELAY = 0.32f;   // bagian dari durasi untuk jeda awal kolom
    private static final long MELT_MS = 1000;
    private static final long TICK_MS = 90;

    private final Handler h = new Handler(Looper.getMainLooper());
    private final Random rnd = new Random();
    private final int[] states = {WAIT, WAIT, WAIT};
    private final String[] labels = new String[3];
    private final TextView[] rows = new TextView[3];
    private TextView title, ghostCyan, ghostMagenta;
    private LinearProgressIndicator bar;

    private final int cCyan, cMagenta, cGreen, cDim;
    private final Paint scanPaint = new Paint();
    private final Paint bracketPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float scanAlpha;
    private int tick;
    private boolean ticking;

    // ---- melting
    private Bitmap snap;
    private boolean melting;
    private float t;
    private final float[] delay = new float[COLS];
    private final Paint pMain = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint pCyan = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint pMagenta = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect src = new Rect();
    private final RectF dst = new RectF();

    public SplashView(Context c) {
        this(c, null);
    }

    public SplashView(Context c, AttributeSet a) {
        super(c, a);
        cCyan = ContextCompat.getColor(c, R.color.neon_cyan);
        cMagenta = ContextCompat.getColor(c, R.color.neon_magenta);
        cGreen = ContextCompat.getColor(c, R.color.neon_green);
        cDim = ContextCompat.getColor(c, R.color.cp_on_surface_var);
        scanPaint.setColor(0xFFFFFFFF);
        bracketPaint.setColor(ContextCompat.getColor(c, R.color.neon_cyan_dim));
        bracketPaint.setStyle(Paint.Style.STROKE);
        bracketPaint.setStrokeWidth(dp(1.5f));
        // tepi neon pada kolom yang meleleh: siluet berwarna penuh
        pCyan.setColorFilter(new PorterDuffColorFilter(cCyan, PorterDuff.Mode.SRC_IN));
        pCyan.setAlpha(220);
        pMagenta.setColorFilter(new PorterDuffColorFilter(cMagenta, PorterDuff.Mode.SRC_IN));
        pMagenta.setAlpha(220);
        setWillNotDraw(false);
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        title = findViewById(R.id.splashTitle);
        ghostCyan = findViewById(R.id.splashTitleCyan);
        ghostMagenta = findViewById(R.id.splashTitleMagenta);
        bar = findViewById(R.id.splashBar);
        rows[MAP] = findViewById(R.id.splashRowMap);
        rows[GPS] = findViewById(R.id.splashRowGps);
        rows[POI] = findViewById(R.id.splashRowPoi);
        labels[MAP] = getContext().getString(R.string.splash_map);
        labels[GPS] = getContext().getString(R.string.splash_gps);
        labels[POI] = getContext().getString(R.string.splash_poi);
        for (int i = 0; i < 3; i++) renderRow(i);
        restGhosts();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (getVisibility() == VISIBLE && !melting && !ticking) {
            ticking = true;
            h.post(ticker);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        ticking = false;
        h.removeCallbacksAndMessages(null);
    }

    // ---------------------------------------------------------------- status

    /** Ubah status satu baris (MAP/GPS/POI) menjadi WAIT, OK, atau SKIP. */
    public void setItem(int item, int state) {
        if (states[item] == state || melting) return;
        states[item] = state;
        renderRow(item);
        int done = 0;
        for (int s : states) if (s != WAIT) done++;
        bar.setProgressCompat(done, true);
    }

    /** Baris yang masih menunggu ditandai dilewati (dipanggil saat batas waktu habis). */
    public void skipWaiting() {
        for (int i = 0; i < 3; i++) if (states[i] == WAIT) setItem(i, SKIP);
    }

    private void renderRow(int i) {
        String label = labels[i];
        StringBuilder sb = new StringBuilder("> ").append(label).append(' ');
        for (int k = label.length(); k < 10; k++) sb.append('.');
        sb.append(' ');
        int start = sb.length();
        int color;
        switch (states[i]) {
            case OK:
                sb.append("OK ");
                color = cGreen;
                break;
            case SKIP:
                sb.append("-- ");
                color = cDim;
                break;
            default:
                // titik berjalan: "▪  " -> "▪▪ " -> "▪▪▪"
                int n = 1 + (tick + i) % 3;
                for (int k = 0; k < 3; k++) sb.append(k < n ? '▪' : ' ');
                color = cCyan;
        }
        SpannableStringBuilder s = new SpannableStringBuilder(sb);
        s.setSpan(new ForegroundColorSpan(color), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        rows[i].setText(s);
    }

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (!ticking) return;
            tick++;
            for (int i = 0; i < 3; i++) if (states[i] == WAIT) renderRow(i);
            // judul sesekali "rusak": bayangan warna melompat
            if (rnd.nextFloat() < 0.22f) {
                float g = dp(2 + rnd.nextInt(5));
                ghostCyan.setTranslationX(-g);
                ghostCyan.setTranslationY(rnd.nextBoolean() ? dp(1) : -dp(1));
                ghostMagenta.setTranslationX(g);
                title.setTranslationX(rnd.nextBoolean() ? dp(1) : -dp(1));
            } else {
                restGhosts();
            }
            if (scanAlpha < 1f) scanAlpha = Math.min(1f, scanAlpha + 0.25f);
            invalidate();
            h.postDelayed(this, TICK_MS);
        }
    };

    private void restGhosts() {
        ghostCyan.setTranslationX(-dp(1.5f));
        ghostCyan.setTranslationY(0);
        ghostMagenta.setTranslationX(dp(1.5f));
        title.setTranslationX(0);
    }

    // ---------------------------------------------------------------- gambar

    @Override
    protected void dispatchDraw(Canvas canvas) {
        if (melting) {
            drawMelt(canvas);
            return;
        }
        super.dispatchDraw(canvas);
        drawHud(canvas);
    }

    /** Garis pindai tipis + sudut bingkai HUD. */
    private void drawHud(Canvas c) {
        int w = getWidth(), hh = getHeight();
        if (scanAlpha > 0) {
            scanPaint.setAlpha((int) (10 * scanAlpha));
            float step = dp(3);
            for (float y = 0; y < hh; y += step) c.drawRect(0, y, w, y + dp(1), scanPaint);
        }
        float m = dp(20), top = dp(64), len = dp(22);
        float bottom = hh - dp(64);
        bracketPaint.setAlpha((int) (255 * scanAlpha));
        c.drawLine(m, top, m + len, top, bracketPaint);
        c.drawLine(m, top, m, top + len, bracketPaint);
        c.drawLine(w - m, top, w - m - len, top, bracketPaint);
        c.drawLine(w - m, top, w - m, top + len, bracketPaint);
        c.drawLine(m, bottom, m + len, bottom, bracketPaint);
        c.drawLine(m, bottom, m, bottom - len, bracketPaint);
        c.drawLine(w - m, bottom, w - m - len, bottom, bracketPaint);
        c.drawLine(w - m, bottom, w - m, bottom - len, bracketPaint);
    }

    /**
     * Hilangkan layar pembuka dengan efek melting glitch, lalu jalankan {@code done}.
     * Jika animasi sistem dimatikan (aksesibilitas), langsung hilang tanpa efek.
     */
    public void dismiss(Runnable done) {
        if (melting || getVisibility() != VISIBLE) return;
        ticking = false;
        h.removeCallbacksAndMessages(null);
        restGhosts();
        if (!ValueAnimator.areAnimatorsEnabled() || getWidth() == 0 || getHeight() == 0) {
            finish(done);
            return;
        }
        try {
            snap = Bitmap.createBitmap(getWidth(), getHeight(), Bitmap.Config.ARGB_8888);
            draw(new Canvas(snap));
        } catch (OutOfMemoryError e) {
            snap = null;
            animate().alpha(0f).setDuration(250).withEndAction(() -> finish(done)).start();
            return;
        }
        // tiap kolom mulai jatuh di waktu berbeda (acak tapi berdekatan dengan tetangganya, seperti lelehan)
        float d = rnd.nextFloat() * MAX_DELAY;
        for (int i = 0; i < COLS; i++) {
            d += (rnd.nextFloat() - 0.5f) * 0.12f;
            d = Math.max(0f, Math.min(MAX_DELAY, d));
            delay[i] = d;
        }
        melting = true;
        setBackground(null);
        for (int i = 0; i < getChildCount(); i++) getChildAt(i).setVisibility(INVISIBLE);
        setClickable(false); // peta di belakang sudah bisa disentuh selama melting

        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(MELT_MS);
        a.setInterpolator(new LinearInterpolator());
        a.addUpdateListener(v -> {
            t = (float) v.getAnimatedValue();
            invalidate();
        });
        a.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                finish(done);
            }
        });
        a.start();
    }

    private void finish(Runnable done) {
        melting = false;
        setVisibility(GONE);
        if (snap != null) {
            snap.recycle();
            snap = null;
        }
        if (done != null) done.run();
    }

    private void drawMelt(Canvas c) {
        if (snap == null) return;
        int w = getWidth(), hh = getHeight();
        float colW = w / (float) COLS;
        float glitch = Math.max(0f, 1f - t / 0.45f); // kuat di awal, hilang di 45% durasi
        float edge = dp(3);

        // geser tiap kolom (dihitung sekali per frame)
        float[] dy = new float[COLS];
        float[] jx = new float[COLS];
        for (int i = 0; i < COLS; i++) {
            float p = (t - delay[i]) / (1f - MAX_DELAY);
            p = Math.max(0f, Math.min(1f, p));
            dy[i] = hh * 1.08f * (float) Math.pow(p, 2.2);
            jx[i] = rnd.nextFloat() < 0.3f * glitch ? (rnd.nextFloat() - 0.5f) * dp(18) * glitch : 0f;
        }
        // 1) tepi neon: siluet cyan sedikit di atas, magenta sedikit di bawah tiap kolom
        for (int pass = 0; pass < 2; pass++) {
            Paint p = pass == 0 ? pCyan : pMagenta;
            float off = pass == 0 ? -edge : edge;
            for (int i = 0; i < COLS; i++) {
                if (dy[i] <= 0.5f) continue; // kolom yang belum jatuh tidak perlu tepi
                setCol(i, colW, w, hh);
                dst.set(src.left + jx[i], dy[i] + off, src.right + jx[i], dy[i] + off + hh);
                c.drawBitmap(snap, src, dst, p);
            }
        }
        // 2) kolom asli
        for (int i = 0; i < COLS; i++) {
            setCol(i, colW, w, hh);
            dst.set(src.left + jx[i], dy[i], src.right + jx[i], dy[i] + hh);
            c.drawBitmap(snap, src, dst, pMain);
        }
        // 3) pita glitch horizontal (hanya di awal)
        if (glitch > 0f) {
            int bands = rnd.nextInt(2 + (int) (4 * glitch));
            for (int b = 0; b < bands; b++) {
                int y = rnd.nextInt(hh);
                int bh = (int) dp(3 + rnd.nextInt(26));
                float dx = (rnd.nextBoolean() ? 1 : -1) * dp(10 + rnd.nextInt(50)) * glitch;
                src.set(0, y, w, Math.min(hh, y + bh));
                dst.set(dx, y, w + dx, y + src.height());
                float r = rnd.nextFloat();
                c.drawBitmap(snap, src, dst, r < 0.2f ? pCyan : r < 0.35f ? pMagenta : pMain);
            }
        }
    }

    private void setCol(int i, float colW, int w, int hh) {
        int x0 = Math.round(i * colW);
        int x1 = i == COLS - 1 ? w : Math.round((i + 1) * colW);
        src.set(x0, 0, x1, hh);
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    @Override
    public void setVisibility(int visibility) {
        super.setVisibility(visibility);
        if (visibility != VISIBLE && h != null) { // h masih null jika dipanggil dari konstruktor View
            ticking = false;
            h.removeCallbacksAndMessages(null);
        }
    }

    /** Dipakai MainActivity: layar pembuka masih menutupi peta? */
    public boolean isShowing() {
        return getVisibility() == View.VISIBLE && !melting;
    }
}
