package com.example.navimaps;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Build;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

/**
 * Tab bawah ARAHIN: Peta · Favorit · Riwayat · Quest · Atur.
 *
 * Peta (MainActivity) selalu jadi layar dasar. Tab lain dibuka di atasnya; pindah antar-tab menutup tab
 * yang lama, jadi tombol kembali dari tab mana pun selalu kembali ke peta. Perpindahan tab memakai
 * animasi pudar (bukan geser) karena tab itu setara, bukan "masuk lebih dalam".
 */
public final class NavBar {

    public static final int PETA = 0, FAVORIT = 1, RIWAYAT = 2, QUEST = 3, ATUR = 4;

    private static final int[] IDS = {R.id.navPeta, R.id.navFavorit, R.id.navRiwayat, R.id.navQuest, R.id.navAtur};
    private static final int[] ICONS = {R.drawable.ic_map, R.drawable.ic_star, R.drawable.ic_history,
            R.drawable.ic_quest, R.drawable.ic_settings};
    private static final String[] LABELS = {"Peta", "Favorit", "Riwayat", "Quest", "Atur"};
    private static final Class<?>[] SCREENS = {MainActivity.class, FavoritActivity.class, RiwayatActivity.class,
            QuestActivity.class, PengaturanActivity.class};

    /** Dipakai MainActivity untuk membuka tab dengan data posisi GPS terbaru. */
    public interface Opener {
        void open(int tab);
    }

    private NavBar() {
    }

    public static Class<?> screen(int tab) {
        return SCREENS[tab];
    }

    /**
     * Pasang tab bawah di layar {@code a}. {@code opener} boleh null (perilaku bawaan: buka tab baru
     * sambil meneruskan posisi GPS dari intent layar ini).
     */
    public static void setup(Activity a, int selected, Opener opener) {
        View root = a.findViewById(R.id.bottomNav);
        if (root == null) return;
        int on = ContextCompat.getColor(a, R.color.neon_cyan);
        int off = ContextCompat.getColor(a, R.color.nav_item);
        for (int i = 0; i < IDS.length; i++) {
            final int tab = i;
            View item = root.findViewById(IDS[i]);
            boolean sel = i == selected;
            ImageView icon = item.findViewById(R.id.navIcon);
            TextView label = item.findViewById(R.id.navLabel);
            icon.setImageResource(ICONS[i]);
            icon.setImageTintList(ColorStateList.valueOf(sel ? on : off));
            label.setText(LABELS[i]);
            label.setTextColor(sel ? on : off);
            item.findViewById(R.id.navIndicator).setVisibility(sel ? View.VISIBLE : View.INVISIBLE);
            item.setSelected(sel);
            item.setContentDescription(LABELS[i] + (sel ? ", tab aktif" : ""));
            item.setOnClickListener(v -> {
                if (tab == selected) return;
                if (opener != null) opener.open(tab);
                else open(a, tab);
            });
        }

        // Di peta (edge-to-edge) tab bawah menempel di dasar layar dan isinya naik di atas gesture bar.
        // Layar tab lain memakai fitsSystemWindows, jadi inset sudah diurus root-nya.
        if (selected == PETA) ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets b = insets.getInsets(WindowInsetsCompat.Type.navigationBars());
            v.setPadding(b.left, 0, b.right, b.bottom);
            return insets;
        });

        // di layar tab selain peta, menutup layar juga pudar (konsisten dengan pindah tab)
        if (selected != PETA && Build.VERSION.SDK_INT >= 34) {
            a.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, R.anim.tab_in, R.anim.tab_out);
        }
    }

    /** Buka tab {@code tab} dari layar {@code a}. */
    @SuppressWarnings("deprecation")
    public static void open(Activity a, int tab) {
        boolean fromMap = a instanceof MainActivity;
        if (tab == PETA) { // peta selalu ada di bawah: cukup tutup tab ini
            a.finish();
            a.overridePendingTransition(R.anim.tab_in, R.anim.tab_out);
            return;
        }
        Intent i = new Intent(a, SCREENS[tab]);
        Intent cur = a.getIntent();
        if (!fromMap && cur != null) { // teruskan posisi GPS yang dititipkan peta
            if (cur.hasExtra(Extras.MY_LAT)) i.putExtra(Extras.MY_LAT, cur.getDoubleExtra(Extras.MY_LAT, 0));
            if (cur.hasExtra(Extras.MY_LON)) i.putExtra(Extras.MY_LON, cur.getDoubleExtra(Extras.MY_LON, 0));
        }
        a.startActivity(i);
        a.overridePendingTransition(R.anim.tab_in, R.anim.tab_out);
        if (!fromMap) a.finish();
    }
}
