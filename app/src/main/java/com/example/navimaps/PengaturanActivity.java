package com.example.navimaps;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.materialswitch.MaterialSwitch;

/**
 * Pengaturan pengguna (materi P04: SharedPreferences, putString/putBoolean/putInt + apply()).
 * Tombol Simpan & tautan OSM memakai atribut android:onClick di XML (materi P02).
 */
public class PengaturanActivity extends AppCompatActivity {

    private EditText etNama, etTarget;
    private RadioGroup rgModa, rgShake;
    private MaterialSwitch swSuara, swKompas, swShake;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_pengaturan);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        NavBar.setup(this, NavBar.ATUR, null); // layar tab: tanpa panah kembali, pakai tab bawah

        etNama = findViewById(R.id.etNama);
        etTarget = findViewById(R.id.etTarget);
        rgModa = findViewById(R.id.rgModa);
        rgShake = findViewById(R.id.rgShake);
        swSuara = findViewById(R.id.swSuara);
        swKompas = findViewById(R.id.swKompas);
        swShake = findViewById(R.id.swShake);
        swShake.setOnCheckedChangeListener((b, on) -> setEnabledGroup(rgShake, on));

        // Muat nilai tersimpan
        SharedPreferences p = Prefs.get(this);
        etNama.setText(p.getString(Prefs.NAMA, ""));
        etTarget.setText(String.valueOf(p.getInt(Prefs.TARGET_LANGKAH, 1000)));
        String moda = p.getString(Prefs.MODA_DEFAULT, "routed-car");
        rgModa.check("routed-bike".equals(moda) ? R.id.rbSepeda : "routed-foot".equals(moda) ? R.id.rbJalan : R.id.rbMobil);
        swSuara.setChecked(!p.getBoolean(Prefs.MUTED, false));
        swKompas.setChecked(p.getBoolean(Prefs.KOMPAS_PUTAR_PETA, true));
        swShake.setChecked(p.getBoolean(Prefs.SHAKE_AKTIF, true));
        rgShake.check(p.getInt(Prefs.SHAKE_AKSI, Prefs.SHAKE_SIMPAN) == Prefs.SHAKE_AI ? R.id.rbShakeAi : R.id.rbShakeSimpan);
        setEnabledGroup(rgShake, swShake.isChecked());

        DbHelper db = new DbHelper(this);
        ((TextView) findViewById(R.id.tvTentang)).setText(getString(R.string.app_name)
                + " — Asisten Rute & Arah Interaktif\n"
                + "Tersimpan: " + db.countTempat() + " tempat favorit, " + db.getAllPerjalanan().size()
                + " riwayat perjalanan.\nAI: Google Gemini (" + BuildConfig.GEMINI_MODEL + ")"
                + (GeminiClient.isConfigured() ? "" : " — API key belum diisi"));
        db.close();
    }

    /** android:onClick="simpan" */
    public void simpan(View v) {
        int target;
        try {
            target = Integer.parseInt(etTarget.getText().toString().trim());
        } catch (NumberFormatException e) {
            etTarget.setError("Isi angka");
            return;
        }
        int modaId = rgModa.getCheckedRadioButtonId();
        String moda = modaId == R.id.rbSepeda ? "routed-bike" : modaId == R.id.rbJalan ? "routed-foot" : "routed-car";

        SharedPreferences.Editor e = Prefs.get(this).edit();
        e.putString(Prefs.NAMA, etNama.getText().toString().trim());
        e.putString(Prefs.MODA_DEFAULT, moda);
        e.putBoolean(Prefs.MUTED, !swSuara.isChecked());
        e.putBoolean(Prefs.KOMPAS_PUTAR_PETA, swKompas.isChecked());
        e.putBoolean(Prefs.SHAKE_AKTIF, swShake.isChecked());
        e.putInt(Prefs.SHAKE_AKSI, rgShake.getCheckedRadioButtonId() == R.id.rbShakeAi ? Prefs.SHAKE_AI : Prefs.SHAKE_SIMPAN);
        e.putInt(Prefs.TARGET_LANGKAH, Math.max(0, target));
        e.apply();

        Toast.makeText(this, "Pengaturan disimpan", Toast.LENGTH_SHORT).show();
        finish();
    }

    /** android:onClick="bukaOsm" — implicit intent ACTION_VIEW (P03) */
    public void bukaOsm(View v) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.openstreetmap.org/copyright")));
        } catch (ActivityNotFoundException ex) {
            Toast.makeText(this, "Tidak ada browser", Toast.LENGTH_SHORT).show();
        }
    }

    private static void setEnabledGroup(RadioGroup g, boolean on) {
        for (int i = 0; i < g.getChildCount(); i++) g.getChildAt(i).setEnabled(on);
    }
}
