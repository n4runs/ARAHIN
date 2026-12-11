package com.example.navimaps;

import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.location.Location;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.progressindicator.LinearProgressIndicator;

import org.json.JSONArray;
import org.json.JSONObject;
import org.osmdroid.api.IGeoPoint;
import org.osmdroid.events.MapEventsReceiver;
import org.osmdroid.tileprovider.TileStates;
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase;
import org.osmdroid.tileprovider.tilesource.XYTileSource;
import org.osmdroid.util.BoundingBox;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.util.MapTileIndex;
import org.osmdroid.views.CustomZoomButtonsController;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.MapEventsOverlay;
import org.osmdroid.views.overlay.Marker;
import org.osmdroid.views.overlay.Polyline;
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider;
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay;

import java.io.File;
import java.io.IOException;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/**
 * NaviMaps - navigasi berbasis GPS + AI:
 *  - Peta        : OSM Humanitarian (mode gelap = filter warna), Esri World Imagery (satelit)
 *  - GPS         : MyLocationNewOverlay + GnssStatus (panel info satelit, akurasi, kecepatan)
 *  - Pencarian   : Nominatim (geocoding) + Overpass (tempat terdekat per kategori)
 *  - Rute        : OSRM (routing.openstreetmap.de: mobil / sepeda / jalan kaki)
 *  - AI          : Google Gemini (pencarian bahasa bebas, ringkasan perjalanan, chat asisten)
 *  - Suara       : TextToSpeech (petunjuk) + RecognizerIntent (input suara), bahasa Indonesia
 */
public class MainActivity extends AppCompatActivity {

    private static final Locale ID = Locale.forLanguageTag("id-ID");

    /** Instruksi untuk Gemini: ubah permintaan bebas jadi parameter pencarian terstruktur. */
    private static final String AI_SEARCH_SYSTEM =
            "Kamu adalah mesin pemahaman pencarian untuk aplikasi peta di Indonesia. "
                    + "Ubah permintaan pengguna (bahasa bebas, bisa hasil ucapan) menjadi JSON dengan field:\n"
                    + "- \"mode\": \"nearby\" jika pengguna mencari JENIS tempat di sekitarnya (mis. tempat makan, "
                    + "kopi, SPBU, ATM, apotek, rumah sakit, masjid, minimarket, bengkel, hotel, parkir); "
                    + "\"place\" jika mencari tempat, alamat, atau kota tertentu yang punya nama.\n"
                    + "- \"categories\": untuk mode nearby, array 1-2 kata kunci kategori BAHASA INGGRIS untuk Nominatim, "
                    + "contoh: [\"restaurant\",\"fast food\"], [\"cafe\"], [\"fuel\"], [\"atm\"], [\"pharmacy\"], "
                    + "[\"hospital\"], [\"supermarket\"], [\"hotel\"], [\"parking\"], [\"mosque\"]. Kosongkan untuk mode place.\n"
                    + "- \"osm_filter\": untuk mode nearby, filter tag OpenStreetMap gaya Overpass QL berupa satu atau "
                    + "beberapa blok [..] berturut-turut. Contoh: [amenity=fuel] ; "
                    + "[amenity~\"^(restaurant|fast_food|food_court)$\"] ; [shop=convenience] ; "
                    + "[amenity=place_of_worship][religion=muslim]. Kosongkan untuk mode place.\n"
                    + "- \"query\": untuk mode place, teks pencarian ringkas untuk geocoder Nominatim "
                    + "(nama tempat + kota bila disebut). Untuk mode nearby, kata kunci cadangan singkat.\n"
                    + "- \"radius_m\": radius pencarian dalam meter untuk mode nearby (default 1500; "
                    + "'terdekat' atau 'jalan kaki' 800; 'di kota ini' 5000).\n"
                    + "- \"reply\": satu kalimat ramah berbahasa Indonesia yang menjelaskan apa yang dicarikan.\n"
                    + "Jawab HANYA dengan JSON.";

    private static final String AI_SUMMARY_SYSTEM =
            "Kamu asisten perjalanan di aplikasi peta. Ringkas rute yang diberikan dalam bahasa Indonesia: "
                    + "1 kalimat gambaran umum (jarak, waktu tempuh, jam tiba), lalu 3-5 poin jalan/belokan penting "
                    + "(awali tiap poin dengan '• '), lalu 1-2 tips praktis sesuai moda dan jam perjalanan. "
                    + "Jangan gunakan markdown seperti ** atau #. Maksimal 120 kata.";

    /** Hanya izinkan blok [..] agar filter dari AI tidak bisa menyisipkan perintah Overpass lain. */
    private static final Pattern OSM_FILTER = Pattern.compile("^(\\[[^\\[\\]\\n;{}]{1,120}\\])+$");

    // ---------------------------------------------------------------- sumber tiles

    private static final String ATTR_OSM = "© OpenStreetMap contributors, HOT";
    private static final String ATTR_ESRI = "© Esri, Maxar, Earthstar Geographics";

    /**
     * Gaya OSM Humanitarian: warna lembut & rapi, gratis tanpa API key.
     * (CARTO tidak dipakai lagi: sekarang mewajibkan API key.)
     */
    static final OnlineTileSourceBase TILE_LIGHT = new XYTileSource(
            "OsmHot", 0, 19, 256, ".png", new String[]{
            "https://a.tile.openstreetmap.fr/hot/",
            "https://b.tile.openstreetmap.fr/hot/",
            "https://c.tile.openstreetmap.fr/hot/"}, ATTR_OSM);

    /** Matriks warna untuk mode gelap: balik terang-gelap, putar hue 180° (air tetap biru), sedikit diredupkan. */
    static ColorMatrixColorFilter darkFilter() {
        ColorMatrix invert = new ColorMatrix(new float[]{
                -1, 0, 0, 0, 255,
                0, -1, 0, 0, 255,
                0, 0, -1, 0, 255,
                0, 0, 0, 1, 0});
        ColorMatrix hue180 = new ColorMatrix(new float[]{
                -0.574f, 1.430f, 0.144f, 0, 0,
                0.426f, 0.430f, 0.144f, 0, 0,
                0.426f, 1.430f, -0.856f, 0, 0,
                0, 0, 0, 1, 0});
        ColorMatrix dim = new ColorMatrix();
        dim.setScale(0.82f, 0.85f, 0.9f, 1f);
        invert.postConcat(hue180);
        invert.postConcat(dim);
        return new ColorMatrixColorFilter(invert);
    }

    /** Esri memakai urutan z/y/x, jadi URL dibangun sendiri. */
    private static OnlineTileSourceBase esri(String name, String service, String attr) {
        return esri(name, service, attr, 19);
    }

    private static OnlineTileSourceBase esri(String name, String service, String attr, int maxZoom) {
        return new OnlineTileSourceBase(name, 0, maxZoom, 256, "",
                new String[]{"https://server.arcgisonline.com/ArcGIS/rest/services/" + service + "/MapServer/tile/"},
                attr) {
            @Override
            public String getTileURLString(long idx) {
                return getBaseUrl() + MapTileIndex.getZoom(idx) + "/"
                        + MapTileIndex.getY(idx) + "/" + MapTileIndex.getX(idx);
            }
        };
    }

    private static final OnlineTileSourceBase TILE_SAT = esri("EsriImagery", "World_Imagery", ATTR_ESRI);

    /** Label jalan & nama tempat transparan, ditumpuk di atas satelit = tipe "Hybrid" (P7). */
    private static final OnlineTileSourceBase TILE_LABELS =
            esri("EsriTransport", "Reference/World_Transportation", ATTR_ESRI);

    /** Peta topografi (kontur & relief) = tipe "Terrain" (P7). */
    private static final OnlineTileSourceBase TILE_TOPO = new XYTileSource(
            "OpenTopoMap", 0, 17, 256, ".png", new String[]{
            "https://a.tile.opentopomap.org/",
            "https://b.tile.opentopomap.org/",
            "https://c.tile.opentopomap.org/"}, "© OpenStreetMap contributors, SRTM | © OpenTopoMap");

    /** Jenis peta (urutan sama dengan pilihan di dialog & submenu). */
    private static final int LAYER_AUTO = 0, LAYER_LIGHT = 1, LAYER_DARK = 2, LAYER_SAT = 3,
            LAYER_HYBRID = 4, LAYER_TERRAIN = 5;
    private static final String[] LAYER_NAMES =
            {"Otomatis (ikuti tema)", "Normal", "Gelap", "Satelit", "Hybrid (satelit + label)", "Terrain (topografi)"};

    // ---------------------------------------------------------------- model

    private static class Step {
        String text, type, modifier;
        double distance; // panjang ruas setelah manuver ini (m)
        GeoPoint at;
    }

    private static class Place {
        String name, address;
        GeoPoint pt;
        /** Kategori ikon (sama dengan penanda POI di peta), mis. "ibadah", "kafe". */
        String kategori = "umum";
        /** Kota/kabupaten/provinsi (bukan gunung, desa, jalan, atau gedung). */
        boolean wilayah;
        /** Seberapa terkenal menurut Nominatim (0..1). */
        double importance;
    }

    // ---------------------------------------------------------------- view

    private MapView map;
    private MyLocationNewOverlay myLoc;
    private Marker destMarker;
    private Polyline routeLine, routeCasing;

    private View cardDock, cardResults, cardBanner, cardRoute, groupPreview, groupActive, groupAiReply;
    private View cardStrip, rail, rowFloat, scrollChips, bottomNav, navSpacer, bottomScrim, vStripDot;
    private View groupResultsMsg, lvResultsBox;
    private TextView tvAiReply, tvResultsTitle, tvResultsMsg, tvStripGps, tvStripPlace, tvStripHeading;
    private MaterialButton btnRetry;
    private Runnable retryAction;           // aksi "Coba lagi" di sheet hasil (pencarian yang gagal)
    private int navInset;                   // tinggi gesture bar / tombol navigasi sistem
    private boolean imeVisible;
    private String myArea;                  // nama area singkat untuk strip status, mis. "Genteng, Surabaya"
    private GpsPanel gpsPanel;
    private AiChatSheet chatSheet;
    private EditText etSearch;
    private ImageButton btnClear;
    private ListView lvResults;
    private LinearProgressIndicator pbSearch, pbRoute;
    private ImageView ivManeuver;
    private TextView tvStepDist, tvInstruction, tvDestName, tvDestAddr, tvEta, tvDist,
            tvRemainTime, tvRemainInfo, tvAttribution;
    private MaterialButton btnStart, btnMute;

    // ---------------------------------------------------------------- state

    private final ExecutorService io = Executors.newFixedThreadPool(2);
    private final Handler ui = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private TextToSpeech tts;
    private boolean ttsReady, muted;
    private int layer;

    private GeoPoint destination;
    private final List<GeoPoint> routePts = new ArrayList<>();
    private double[] routeCum = new double[0]; // jarak kumulatif (m) per titik rute
    private final List<Step> steps = new ArrayList<>();
    private double routeDist, routeDur;
    private String profile = "routed-car";
    private boolean navigating;
    private int stepIdx, spokenStage, routeToken, searchToken;
    private long lastReroute;
    private double remainDist, remainDur;   // diperbarui tiap detik saat navigasi
    private String myAddress;               // alamat perkiraan posisi GPS (reverse geocode)
    private GeoPoint myAddressAt;

    // database lokal (P04)
    private DbHelper db;
    private Place currentPlace;             // tujuan yang sedang dipilih (untuk disimpan ke favorit)

    // 3 sensor perangkat
    private SensorHub hub;
    private ImageButton btnCompass;
    private boolean compassMode;            // peta diputar mengikuti arah HP
    private long lastCompassUi;

    // perekaman perjalanan -> tabel riwayat
    private Perjalanan trip;
    private GeoPoint tripLastPt;
    private int tripStepsBase;

    private org.osmdroid.views.overlay.TilesOverlay labelsOverlay; // lapisan label untuk "Hybrid"
    private PoiLayer poiLayer;               // penanda tempat (POI)
    private SplashView splash;               // layar pembuka; null setelah mulai meleleh
    private boolean splashGpsDone, splashTilesOk;
    private long splashStart;
    private Runnable splashTileCheck;

    // AI Side Quest aktif (syarat dicek oleh GPS, sensor langkah, kompas; klaim dengan goyang)
    private Quest quest;
    private int questStepBase;
    private long arahHoldStart, lastQuestSave;
    private boolean arahOk, questReady;
    private View cardQuest;
    private TextView tvQuestXp, tvQuestJudul, tvQuestTempat, tvQuestLangkah, tvQuestArah, tvQuestKlaim;
    private LinearProgressIndicator pbQuest;

    // Rekam Jalan (RekamService merekam; layar ini hanya menampilkan statistik & jejaknya)
    private View cardRekam, vRekamDot;
    private TextView tvRekamStatus, tvRekamWaktu, tvRekamJarak, tvRekamPace, tvRekamLangkah, tvRekamKadens;
    private MaterialButton btnRekamJeda;
    private Polyline rekamLine;
    private long rekamLineId = -1;
    private int rekamDrawn;
    private boolean rekamShown, rekamBlink;

    /** Izin tambahan sebelum merekam (notifikasi & aktivitas fisik); rekaman tetap dimulai walau ditolak. */
    private final ActivityResultLauncher<String[]> rekamPermLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), r -> startRekam());

    private final ActivityResultLauncher<String[]> permLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), r -> {
                if (hasLocationPermission()) enableLocation();
                else toast("Izin lokasi diperlukan untuk navigasi");
                // izin aktivitas fisik -> daftar ulang sensor agar memakai step detector perangkat
                hub.stop();
                hub.start();
            });

    private AiChatSheet.SpeechCallback speechCb;
    private final ActivityResultLauncher<Intent> speechLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), r -> {
                AiChatSheet.SpeechCallback cb = speechCb;
                speechCb = null;
                if (r.getResultCode() != RESULT_OK || r.getData() == null || cb == null) return;
                ArrayList<String> m = r.getData().getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
                if (m != null && !m.isEmpty()) cb.onText(m.get(0));
            });

    // ---------------------------------------------------------------- lifecycle

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);

        setupOsm(this);

        setContentView(R.layout.activity_main);
        prefs = Prefs.get(this);
        layer = prefs.getInt(Prefs.LAYER, LAYER_AUTO);
        muted = prefs.getBoolean(Prefs.MUTED, false);
        profile = prefs.getString(Prefs.MODA_DEFAULT, "routed-car");
        if (savedInstanceState != null) profile = savedInstanceState.getString(STATE_MODA, profile);
        db = new DbHelper(this);
        hub = new SensorHub(this);

        bindViews();
        setupInsets();
        setupMap();
        setupSplash(savedInstanceState == null); // tidak ditampilkan lagi saat rotasi layar
        setupTts();
        setupListeners();
        setupSensors();

        if (!RekamService.isRecording()) {
            int n = db.finalizeOrphanAktivitas();
            if (n > 0) toast("Rekaman jalan yang terputus sudah disimpan di Riwayat");
        }

        renderState();
        // dialog izin jangan menutupi layar pembuka: ditanyakan setelah layar pembuka meleleh
        if (splash == null) ensurePermission();
        else if (hasLocationPermission()) enableLocation();
        handleNavIntent(getIntent());
        if (savedInstanceState != null && destination == null) restoreDestination(savedInstanceState);
    }

    /** Konfigurasi osmdroid (user agent & folder cache tile); juga dipakai layar ringkasan aktivitas. */
    static void setupOsm(android.content.Context c) {
        org.osmdroid.config.IConfigurationProvider osm = org.osmdroid.config.Configuration.getInstance();
        osm.setUserAgentValue(Net.USER_AGENT);
        osm.setOsmdroidBasePath(new File(c.getFilesDir(), "osmdroid"));
        osm.setOsmdroidTileCache(new File(c.getCacheDir(), "tiles"));
    }

    // ---------------------------------------------------------------- simpan/pulihkan tujuan

    private static final String STATE_LAT = "tujuan_lat", STATE_LON = "tujuan_lon", STATE_NAMA = "tujuan_nama",
            STATE_ALAMAT = "tujuan_alamat", STATE_KAT = "tujuan_kategori", STATE_MODA = "moda";

    /**
     * Tujuan yang sedang dipilih ikut disimpan, jadi tidak hilang saat Activity dibuat ulang
     * (ukuran teks / mode gelap diganti, layar terpisah, atau proses dimatikan sistem di latar belakang).
     * Rute dihitung ulang saat dipulihkan; navigasi aktif kembali ke pratinjau rute.
     */
    @Override
    protected void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putString(STATE_MODA, profile);
        if (destination == null || currentPlace == null) return;
        out.putDouble(STATE_LAT, destination.getLatitude());
        out.putDouble(STATE_LON, destination.getLongitude());
        out.putString(STATE_NAMA, currentPlace.name);
        out.putString(STATE_ALAMAT, currentPlace.address);
        out.putString(STATE_KAT, currentPlace.kategori);
    }

    private void restoreDestination(Bundle in) {
        if (!in.containsKey(STATE_LAT)) return;
        Place p = new Place();
        p.pt = new GeoPoint(in.getDouble(STATE_LAT), in.getDouble(STATE_LON));
        p.name = in.getString(STATE_NAMA, "Tujuan");
        p.address = in.getString(STATE_ALAMAT, "");
        p.kategori = in.getString(STATE_KAT, "umum");
        etSearch.setText(p.name);
        setDestination(p);
    }

    /** Dipanggil saat Activity lain membuka peta lagi dengan FLAG_ACTIVITY_SINGLE_TOP (P03). */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleNavIntent(intent);
    }

    /** Baca extra NAV_* (dari Favorit / Detail / Riwayat) lalu jadikan tujuan rute. */
    private void handleNavIntent(Intent i) {
        if (i != null && i.hasExtra(Extras.QUEST_ID)) {
            i.removeExtra(Extras.QUEST_ID);
            loadQuest(true);
            return;
        }
        if (i == null || !i.hasExtra(Extras.NAV_LAT)) return;
        Place p = new Place();
        p.pt = new GeoPoint(i.getDoubleExtra(Extras.NAV_LAT, 0), i.getDoubleExtra(Extras.NAV_LON, 0));
        p.name = i.getStringExtra(Extras.NAV_NAMA);
        p.address = i.getStringExtra(Extras.NAV_ALAMAT);
        if (p.name == null) p.name = "Tujuan";
        if (p.address == null) p.address = "";
        i.removeExtra(Extras.NAV_LAT); // jangan diproses ulang saat rotasi layar
        etSearch.setText(p.name);
        setDestination(p);
    }

    private void bindViews() {
        map = findViewById(R.id.map);
        cardDock = findViewById(R.id.cardDock);
        cardStrip = findViewById(R.id.cardStrip);
        rail = findViewById(R.id.rail);
        rowFloat = findViewById(R.id.rowFloat);
        scrollChips = findViewById(R.id.scrollChips);
        bottomNav = findViewById(R.id.bottomNav);
        navSpacer = findViewById(R.id.navSpacer);
        bottomScrim = findViewById(R.id.bottomScrim);
        vStripDot = findViewById(R.id.vStripDot);
        tvStripGps = findViewById(R.id.tvStripGps);
        tvStripPlace = findViewById(R.id.tvStripPlace);
        tvStripHeading = findViewById(R.id.tvStripHeading);
        tvResultsTitle = findViewById(R.id.tvResultsTitle);
        tvResultsMsg = findViewById(R.id.tvResultsMsg);
        groupResultsMsg = findViewById(R.id.groupResultsMsg);
        btnRetry = findViewById(R.id.btnRetry);
        cardResults = findViewById(R.id.cardResults);
        cardBanner = findViewById(R.id.cardBanner);
        cardRoute = findViewById(R.id.cardRoute);
        groupPreview = findViewById(R.id.groupPreview);
        groupActive = findViewById(R.id.groupActive);
        etSearch = findViewById(R.id.etSearch);
        btnClear = findViewById(R.id.btnClear);
        lvResults = findViewById(R.id.lvResults);
        lvResultsBox = (View) lvResults.getParent();
        pbSearch = findViewById(R.id.pbSearch);
        pbRoute = findViewById(R.id.pbRoute);
        ivManeuver = findViewById(R.id.ivManeuver);
        tvStepDist = findViewById(R.id.tvStepDist);
        tvInstruction = findViewById(R.id.tvInstruction);
        tvDestName = findViewById(R.id.tvDestName);
        tvDestAddr = findViewById(R.id.tvDestAddr);
        tvEta = findViewById(R.id.tvEta);
        tvDist = findViewById(R.id.tvDist);
        tvRemainTime = findViewById(R.id.tvRemainTime);
        tvRemainInfo = findViewById(R.id.tvRemainInfo);
        tvAttribution = findViewById(R.id.tvAttribution);
        btnStart = findViewById(R.id.btnStart);
        btnMute = findViewById(R.id.btnMute);
        groupAiReply = findViewById(R.id.groupAiReply);
        tvAiReply = findViewById(R.id.tvAiReply);
        cardRekam = findViewById(R.id.cardRekam);
        vRekamDot = findViewById(R.id.vRekamDot);
        tvRekamStatus = findViewById(R.id.tvRekamStatus);
        tvRekamWaktu = findViewById(R.id.tvRekamWaktu);
        tvRekamJarak = findViewById(R.id.tvRekamJarak);
        tvRekamPace = findViewById(R.id.tvRekamPace);
        tvRekamLangkah = findViewById(R.id.tvRekamLangkah);
        tvRekamKadens = findViewById(R.id.tvRekamKadens);
        btnRekamJeda = findViewById(R.id.btnRekamJeda);

        gpsPanel = new GpsPanel(this, findViewById(R.id.cardGps),
                () -> myLoc != null ? myLoc.getLastFix() : null);
        chatSheet = new AiChatSheet(this, new AiChatSheet.Host() {
            @Override
            public String currentContext() {
                return buildAiContext();
            }

            @Override
            public void requestSpeech(AiChatSheet.SpeechCallback cb) {
                MainActivity.this.requestSpeech(cb);
            }

            @Override
            public void runOnUi(Runnable r) {
                if (!isDestroyed()) ui.post(r);
            }
        }, io);
    }

    // ---------------------------------------------------------------- layar pembuka

    /** Minimal tampil (agar tidak berkedip), batas tunggu GPS, dan batas total layar pembuka. */
    private static final long SPLASH_MIN_MS = 900, SPLASH_GPS_MAX_MS = 2500, SPLASH_MAX_MS = 4500;

    /**
     * Layar pembuka menutupi peta sampai tampilan lengkap: semua tile peta di layar tergambar,
     * lokasi GPS pertama didapat (jika izin ada), dan POI tersimpan sudah tampil.
     * Lewat {@link #SPLASH_MAX_MS} layar tetap dibuka agar tidak pernah tertahan (mis. offline).
     */
    private void setupSplash(boolean show) {
        SplashView v = findViewById(R.id.splash);
        if (!show) {
            v.setVisibility(View.GONE);
            return;
        }
        splash = v;
        splashStart = SystemClock.uptimeMillis();
        splashGpsDone = !hasLocationPermission();
        if (splashGpsDone) splash.setItem(SplashView.GPS, SplashView.SKIP);

        // dicek osmdroid setiap selesai menggambar tile: lengkap = tidak ada tile kosong / sementara
        TileStates ts = map.getOverlayManager().getTilesOverlay().getTileStates();
        splashTileCheck = () -> {
            boolean ok = ts.getTotal() > 0 && ts.getNotFound() == 0 && ts.getScaled() == 0;
            ui.post(() -> {
                if (splash == null || splashTilesOk == ok) return;
                splashTilesOk = ok;
                checkSplash();
            });
        };
        ts.getRunAfters().add(splashTileCheck);
        poiLayer.setOnStateListener(this::checkSplash);

        // batas waktu dihitung sejak layar pembuka benar-benar tampil (setelah splash sistem selesai),
        // bukan sejak onCreate, agar pada cold start yang lambat layar ini tetap sempat terlihat
        v.post(() -> {
            if (splash == null) return;
            splashStart = SystemClock.uptimeMillis();
            ui.postDelayed(() -> {
                if (splash == null || splashGpsDone) return;
                splashGpsDone = true; // GPS lambat: buka peta di posisi terakhir dulu
                splash.setItem(SplashView.GPS, SplashView.SKIP);
                checkSplash();
            }, SPLASH_GPS_MAX_MS);
            ui.postDelayed(this::checkSplash, SPLASH_MIN_MS);
            ui.postDelayed(this::finishSplash, SPLASH_MAX_MS);
        });
    }

    private void checkSplash() {
        if (splash == null) return;
        boolean poiOk = poiLayer.isSettled();
        splash.setItem(SplashView.MAP, splashTilesOk ? SplashView.OK : SplashView.WAIT);
        splash.setItem(SplashView.POI, poiOk ? SplashView.OK : SplashView.WAIT);
        if (SystemClock.uptimeMillis() - splashStart < SPLASH_MIN_MS) return;
        if (splashGpsDone && splashTilesOk && poiOk) finishSplash();
    }

    private void finishSplash() {
        if (splash == null) return;
        SplashView v = splash;
        splash = null;
        map.getOverlayManager().getTilesOverlay().getTileStates().getRunAfters().remove(splashTileCheck);
        poiLayer.setOnStateListener(null);
        v.skipWaiting();
        // beri waktu 1-2 frame agar status terakhir tergambar & ikut terpotret, lalu meleleh
        ui.postDelayed(() -> v.dismiss(() -> {
            if (!isFinishing() && !isDestroyed()) ensurePermission();
        }), 50);
    }

    /**
     * Inset sistem: bagian atas menghindari status bar; bagian bawah diatur sendiri karena tab bawah
     * menempel di dasar layar (latarnya sampai ke gesture bar). Saat keyboard muncul, dock naik tepat
     * di atas keyboard dan tab bawah disembunyikan.
     */
    private void setupInsets() {
        View overlay = findViewById(R.id.overlay);
        ViewCompat.setOnApplyWindowInsetsListener(overlay, (v, insets) -> {
            Insets b = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            boolean imeNow = insets.isVisible(WindowInsetsCompat.Type.ime()) && ime.bottom > b.bottom;
            navInset = b.bottom;
            v.setPadding(b.left, b.top, b.right, imeNow ? ime.bottom : 0);
            View scrim = findViewById(R.id.topScrim);
            ViewGroup.LayoutParams lp = scrim.getLayoutParams();
            if (lp.height != b.top + dp(64)) {
                lp.height = b.top + dp(64);
                scrim.setLayoutParams(lp);
            }
            if (imeNow != imeVisible) {
                imeVisible = imeNow;
                v.post(this::renderState);
            } else {
                updateNavSpacer();
            }
            return insets;
        });
    }

    /** Ruang kosong setinggi gesture bar, hanya saat tab bawah tidak terlihat (rute / navigasi). */
    private void updateNavSpacer() {
        int h = bottomNav.getVisibility() == View.VISIBLE || imeVisible ? 0 : navInset;
        ViewGroup.LayoutParams lp = navSpacer.getLayoutParams();
        if (lp.height != h) {
            lp.height = h;
            navSpacer.setLayoutParams(lp);
        }
    }

    private void setupMap() {
        map.setMultiTouchControls(true);
        map.setTilesScaledToDpi(true);
        map.getZoomController().setVisibility(CustomZoomButtonsController.Visibility.NEVER);
        map.setMinZoomLevel(3.0);
        map.setMaxZoomLevel(20.0);
        map.setVerticalMapRepetitionEnabled(false);
        applyLayer();

        // posisi awal sebelum GPS aktif: tempat terakhir peta dilihat (pertama kali: Surabaya)
        map.getController().setZoom((double) prefs.getFloat(Prefs.PETA_ZOOM, 15f));
        map.getController().setCenter(new GeoPoint(prefs.getFloat(Prefs.PETA_LAT, -7.2575f),
                prefs.getFloat(Prefs.PETA_LON, 112.7521f)));
        map.getOverlays().add(0, new MapEventsOverlay(new MapEventsReceiver() {
            @Override
            public boolean singleTapConfirmedHelper(GeoPoint p) {
                hideResults();
                hideKeyboard();
                return false;
            }

            @Override
            public boolean longPressHelper(GeoPoint p) {
                if (navigating) return false;
                // (tekan lama = pilih titik bebas; ketuk ikon POI = pilih tempat)
                Place pl = new Place();
                pl.pt = p;
                pl.name = "Titik yang dipilih";
                pl.address = String.format(Locale.US, "%.5f, %.5f", p.getLatitude(), p.getLongitude());
                setDestination(pl);
                reverseGeocode(p);
                return true;
            }
        }));

        // Penanda tempat (POI): diperbarui 0,6 dtk setelah peta berhenti digeser/di-zoom
        poiLayer = new PoiLayer(this, map, io, this::onPoiClicked);
        poiLayer.setEnabled(prefs.getBoolean(Prefs.POI, true));
        setupPoiLoadingChip();
        map.addMapListener(new org.osmdroid.events.DelayedMapListener(new org.osmdroid.events.MapListener() {
            @Override
            public boolean onScroll(org.osmdroid.events.ScrollEvent event) {
                poiLayer.update();
                return false;
            }

            @Override
            public boolean onZoom(org.osmdroid.events.ZoomEvent event) {
                poiLayer.update();
                return false;
            }
        }, 600));
        ui.postDelayed(() -> poiLayer.update(), 1500);
    }

    /**
     * Label kecil "Memuat tempat…" di kiri bawah saat POI diunduh. Tidak menghalangi peta.
     * Baru muncul jika unduhan lebih dari 400 ms (tidak berkedip saat cepat), lalu memudar saat selesai.
     */
    private void setupPoiLoadingChip() {
        View chip = findViewById(R.id.chipPoiLoading);
        Runnable show = () -> {
            chip.animate().cancel();
            chip.setAlpha(0f);
            chip.setVisibility(View.VISIBLE);
            chip.animate().alpha(1f).setDuration(200).start();
        };
        poiLayer.setOnLoadingListener(loading -> {
            ui.removeCallbacks(show);
            if (loading) {
                ui.postDelayed(show, 400);
            } else if (chip.getVisibility() == View.VISIBLE) {
                chip.animate().cancel();
                chip.animate().alpha(0f).setDuration(200)
                        .withEndAction(() -> chip.setVisibility(View.GONE)).start();
            }
        });
    }

    private void setupTts() {
        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                int r = tts.setLanguage(ID);
                ttsReady = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED;
            }
        });
    }

    private void setupListeners() {
        etSearch.setOnEditorActionListener((v, actionId, e) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                doSearch();
                return true;
            }
            return false;
        });
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}

            @Override
            public void afterTextChanged(Editable s) {
                btnClear.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
            }
        });
        btnClear.setOnClickListener(v -> {
            etSearch.setText("");
            hideResults();
            if (destination != null) exitRoute();
            etSearch.requestFocus();
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(etSearch, InputMethodManager.SHOW_IMPLICIT);
        });

        findViewById(R.id.btnMyLoc).setOnClickListener(v -> {
            if (myLoc == null) {
                ensurePermission();
                return;
            }
            GeoPoint p = myLoc.getMyLocation();
            if (p == null) {
                toast("Mencari sinyal GPS…");
                return;
            }
            if (navigating) {
                myLoc.enableFollowLocation();
                map.getController().setZoom(18.5);
            } else {
                map.getController().animateTo(p, 17.5, 600L);
            }
        });

        findViewById(R.id.btnLayers).setOnClickListener(v -> showMapSheet());
        findViewById(R.id.btnRekam).setOnClickListener(v -> onRekamClick());
        btnRekamJeda.setOnClickListener(v -> {
            RekamService r = RekamService.get();
            if (r == null) return;
            if (r.isPaused()) r.lanjut();
            else r.jeda();
            updateRekam();
        });
        findViewById(R.id.btnRekamSelesai).setOnClickListener(v -> onRekamSelesai());
        findViewById(R.id.btnStripGps).setOnClickListener(v -> {
            if (myLoc == null) ensurePermission();
            gpsPanel.toggle();
        });

        // Tab bawah: tab lain dibuka di atas peta (posisi GPS dititipkan lewat extra)
        NavBar.setup(this, NavBar.PETA, tab -> {
            openScreen(NavBar.screen(tab), false);
            overridePendingTransition(R.anim.tab_in, R.anim.tab_out);
        });

        // Sheet hasil pencarian
        findViewById(R.id.btnCloseResults).setOnClickListener(v -> hideResults());
        btnRetry.setOnClickListener(v -> {
            if (retryAction != null) retryAction.run();
        });

        // Chip: Tanya AI (asisten chat) + kategori tempat di sekitar
        findViewById(R.id.cardQuest).setOnClickListener(v -> onQuestCardClick());
        findViewById(R.id.chipAi).setOnClickListener(v -> {
            refreshMyAddress();
            chatSheet.show();
        });
        setupCategoryChips();
        findViewById(R.id.btnAiSearch).setOnClickListener(v -> {
            String q = etSearch.getText().toString().trim();
            if (q.isEmpty()) toast("Ketik atau ucapkan apa yang kamu cari, mis. \"kopi enak dekat sini\"");
            else aiSearch(q);
        });
        findViewById(R.id.btnMic).setOnClickListener(v -> requestSpeech(text -> {
            etSearch.setText(text);
            etSearch.setSelection(text.length());
            aiSearch(text);
        }));
        findViewById(R.id.btnAiSummary).setOnClickListener(v -> showAiSummary());

        findViewById(R.id.btnCloseRoute).setOnClickListener(v -> exitRoute());
        btnStart.setOnClickListener(v -> startNavigation());
        findViewById(R.id.btnStop).setOnClickListener(v -> stopNavigation());
        btnMute.setOnClickListener(v -> {
            muted = !muted;
            prefs.edit().putBoolean(Prefs.MUTED, muted).apply();
            if (muted && tts != null) tts.stop();
            updateMuteIcon();
        });
        updateMuteIcon();

        findViewById(R.id.btnSaveDest).setOnClickListener(v -> saveDestinationAsFavorite());

        MaterialButtonToggleGroup tgMode = findViewById(R.id.tgMode);
        tgMode.check("routed-bike".equals(profile) ? R.id.btnBike
                : "routed-foot".equals(profile) ? R.id.btnFoot : R.id.btnCar);
        tgMode.addOnButtonCheckedListener((g, id, checked) -> {
            if (!checked) return;
            if (id == R.id.btnBike) profile = "routed-bike";
            else if (id == R.id.btnFoot) profile = "routed-foot";
            else profile = "routed-car";
            GeoPoint me = myLoc != null ? myLoc.getMyLocation() : null;
            if (destination != null && me != null && !navigating) requestRoute(me, destination);
        });

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (cardResults.getVisibility() == View.VISIBLE) hideResults();
                else if (gpsPanel.isShown()) gpsPanel.hide();
                else if (navigating) stopNavigation();
                else if (destination != null) exitRoute();
                else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                }
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        map.onResume();
        if (myLoc != null) {
            myLoc.enableMyLocation();
            gpsPanel.startGnss();
        }
        // pengaturan mungkin diubah di PengaturanActivity
        muted = prefs.getBoolean(Prefs.MUTED, false);
        updateMuteIcon();
        if (!prefs.getBoolean(Prefs.KOMPAS_PUTAR_PETA, true) && compassMode) setCompassMode(false);
        hub.start(); // daftarkan sensor saat layar aktif
        ui.removeCallbacks(stripTick);
        ui.post(stripTick);
        ui.removeCallbacks(rekamTick);
        ui.post(rekamTick);
        loadQuest(false); // quest mungkin diubah/dilewati di layar Side Quest
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(stripTick);
        ui.removeCallbacks(rekamTick);
        saveQuestProgress();
        IGeoPoint c = map.getMapCenter();
        prefs.edit().putFloat(Prefs.PETA_LAT, (float) c.getLatitude())
                .putFloat(Prefs.PETA_LON, (float) c.getLongitude())
                .putFloat(Prefs.PETA_ZOOM, (float) map.getZoomLevelDouble()).apply();
        // Saat navigasi / quest aktif, lokasi & sensor tetap dipantau agar petunjuk dan hitungan langkah tidak putus
        if (!navigating && quest == null) {
            if (myLoc != null) myLoc.disableMyLocation();
            gpsPanel.stopGnss();
            hub.stop();
            map.onPause();
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        db.close(); // P04: tutup database saat Activity tidak terlihat (dibuka ulang otomatis saat dipakai)
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        ui.removeCallbacksAndMessages(null);
        if (trip != null) finishTrip(Perjalanan.DIBATALKAN);
        hub.stop();
        gpsPanel.hide();
        gpsPanel.stopGnss();
        io.shutdownNow();
        if (poiLayer != null) poiLayer.close();
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        map.onDetach();
    }

    // ---------------------------------------------------------------- tampilan

    /**
     * Atur apa yang terlihat sesuai mode:
     *  - jelajah  : strip status, rail, chip kategori, dock, tab bawah
     *  - hasil    : sheet hasil di atas dock (rail, chip & tab disembunyikan agar daftar tidak tertutup)
     *  - rute     : sheet rute menggantikan dock (rail disembunyikan; tombol MULAI selalu terlihat)
     *  - navigasi : banner belokan di atas, kartu navigasi di bawah, rail untuk kembali ke posisi
     */
    private void renderState() {
        boolean hasDest = destination != null || navigating;
        boolean results = !hasDest && cardResults.getVisibility() == View.VISIBLE;
        boolean explore = !hasDest && !results;

        cardStrip.setVisibility(navigating ? View.GONE : View.VISIBLE);
        cardRekam.setVisibility(rekamShown && !navigating ? View.VISIBLE : View.GONE);
        cardBanner.setVisibility(navigating ? View.VISIBLE : View.GONE);
        if (hasDest) cardResults.setVisibility(View.GONE);

        cardDock.setVisibility(hasDest ? View.GONE : View.VISIBLE);
        scrollChips.setVisibility(explore ? View.VISIBLE : View.GONE);
        rail.setVisibility(explore || navigating ? View.VISIBLE : View.GONE);
        rowFloat.setVisibility(results ? View.GONE : View.VISIBLE);
        bottomNav.setVisibility(explore && !imeVisible ? View.VISIBLE : View.GONE);
        bottomScrim.setVisibility(explore || results ? View.VISIBLE : View.GONE);

        cardRoute.setVisibility(hasDest ? View.VISIBLE : View.GONE);
        groupPreview.setVisibility(navigating ? View.GONE : View.VISIBLE);
        groupActive.setVisibility(navigating ? View.VISIBLE : View.GONE);
        updateNavSpacer();
    }

    private void updateMuteIcon() {
        btnMute.setIconResource(muted ? R.drawable.ic_volume_off : R.drawable.ic_volume_up);
    }

    /** Sheet "Peta & Alat" dari rail kanan: jenis peta, POI, dan alat (GPS, kompas, koordinat). */
    private void showMapSheet() {
        com.google.android.material.bottomsheet.BottomSheetDialog d =
                new com.google.android.material.bottomsheet.BottomSheetDialog(this);
        View v = getLayoutInflater().inflate(R.layout.sheet_map, null);
        com.google.android.material.chip.ChipGroup cg = v.findViewById(R.id.cgLayer);
        String[] names = {"Otomatis", "Normal", "Gelap", "Satelit", "Hybrid", "Terrain"};
        for (int i = 0; i < names.length; i++) {
            com.google.android.material.chip.Chip c = (com.google.android.material.chip.Chip)
                    getLayoutInflater().inflate(R.layout.item_chip_choice, cg, false);
            c.setId(View.generateViewId());
            c.setText(names[i]);
            c.setCheckable(true);
            c.setChecked(i == layer);
            final int l = i;
            c.setOnClickListener(x -> {
                if (layer != l) setLayer(l);
            });
            cg.addView(c);
        }
        com.google.android.material.materialswitch.MaterialSwitch sw = v.findViewById(R.id.swPoi);
        sw.setChecked(poiLayer.isEnabled());
        sw.setOnCheckedChangeListener((b, on) -> {
            poiLayer.setEnabled(on);
            prefs.edit().putBoolean(Prefs.POI, on).apply();
        });
        v.findViewById(R.id.toolRekam).setOnClickListener(x -> {
            d.dismiss();
            onRekamClick();
        });
        v.findViewById(R.id.toolGps).setOnClickListener(x -> {
            d.dismiss();
            if (myLoc == null) ensurePermission();
            gpsPanel.toggle();
        });
        v.findViewById(R.id.toolSensor).setOnClickListener(x -> {
            d.dismiss();
            openScreen(SensorActivity.class, true);
        });
        v.findViewById(R.id.toolKoordinat).setOnClickListener(x -> {
            d.dismiss();
            showKoordinatDialog();
        });
        d.setContentView(v);
        d.getBehavior().setState(com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED);
        d.getBehavior().setSkipCollapsed(true);
        d.show();
    }

    private void setLayer(int l) {
        layer = l;
        prefs.edit().putInt(Prefs.LAYER, layer).apply(); // diingat lewat SharedPreferences
        applyLayer();
        toast("Peta: " + LAYER_NAMES[l]);
    }

    private boolean isNightMode() {
        return (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    private void applyLayer() {
        boolean sat = layer == LAYER_SAT || layer == LAYER_HYBRID;
        // tema ARAHIN selalu gelap, jadi "Otomatis" = peta gelap (peta terang tetap bisa dipilih: "Normal")
        boolean dark = !sat && (layer == LAYER_DARK || layer == LAYER_AUTO);
        OnlineTileSourceBase src = sat ? TILE_SAT : layer == LAYER_TERRAIN ? TILE_TOPO : TILE_LIGHT;
        if (map.getTileProvider().getTileSource() != src) map.setTileSource(src);
        map.getOverlayManager().getTilesOverlay().setColorFilter(dark ? darkFilter() : null);
        map.getOverlayManager().getTilesOverlay().setLoadingBackgroundColor(dark ? 0xFF0B0B14 : 0xFFF2EFE9);
        map.getOverlayManager().getTilesOverlay().setLoadingLineColor(dark ? 0xFF121222 : 0xFFF2EFE9);
        tvAttribution.setText(src.getCopyrightNotice());

        // Hybrid = satelit + lapisan label transparan
        if (layer == LAYER_HYBRID) {
            if (labelsOverlay == null) {
                org.osmdroid.tileprovider.MapTileProviderBasic prov =
                        new org.osmdroid.tileprovider.MapTileProviderBasic(getApplicationContext(), TILE_LABELS);
                labelsOverlay = new org.osmdroid.views.overlay.TilesOverlay(prov, getApplicationContext());
                labelsOverlay.setLoadingBackgroundColor(android.graphics.Color.TRANSPARENT);
                labelsOverlay.setLoadingLineColor(android.graphics.Color.TRANSPARENT);
            }
            if (!map.getOverlays().contains(labelsOverlay)) map.getOverlays().add(0, labelsOverlay);
        } else if (labelsOverlay != null) {
            map.getOverlays().remove(labelsOverlay);
        }

        boolean darkMap = sat || dark;
        WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView())
                .setAppearanceLightStatusBars(!darkMap && !navigating);
        map.invalidate();
    }

    private void hideResults() {
        if (cardResults.getVisibility() == View.GONE) return;
        searchToken++; // abaikan pencarian yang masih berjalan
        pbSearch.setVisibility(View.GONE);
        cardResults.setVisibility(View.GONE);
        renderState();
    }

    /**
     * Sheet hasil dalam keadaan kosong / gagal: pesan jelas yang tidak hilang sendiri, dengan tombol
     * "Coba lagi" bila {@code retry} tidak null (mis. saat offline).
     */
    private void showResultsMessage(String title, String msg, Runnable retry) {
        tvResultsTitle.setText(title);
        tvResultsMsg.setText(msg);
        retryAction = retry;
        btnRetry.setVisibility(retry != null ? View.VISIBLE : View.GONE);
        groupResultsMsg.setVisibility(View.VISIBLE);
        groupAiReply.setVisibility(View.GONE);
        lvResultsBox.setVisibility(View.GONE);
        cardResults.setVisibility(View.VISIBLE);
        renderState();
        cardResults.announceForAccessibility(title + ". " + msg);
    }

    private static final String MSG_OFFLINE =
            "Tidak bisa terhubung ke server peta. Periksa koneksi internet, lalu coba lagi.";

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(etSearch.getWindowToken(), 0);
        etSearch.clearFocus();
    }

    // ---------------------------------------------------------------- lokasi

    private boolean hasLocationPermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void ensurePermission() {
        boolean needSteps = hub.stepSensorExists() && ContextCompat.checkSelfPermission(this,
                Manifest.permission.ACTIVITY_RECOGNITION) != PackageManager.PERMISSION_GRANTED
                && !prefs.getBoolean("izin_langkah_ditanya", false);
        if (hasLocationPermission() && !needSteps) {
            enableLocation();
            return;
        }
        List<String> perms = new ArrayList<>();
        if (!hasLocationPermission()) {
            perms.add(Manifest.permission.ACCESS_FINE_LOCATION);
            perms.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        }
        if (needSteps) {
            perms.add(Manifest.permission.ACTIVITY_RECOGNITION); // untuk sensor step detector
            prefs.edit().putBoolean("izin_langkah_ditanya", true).apply();
        }
        if (hasLocationPermission()) enableLocation();
        permLauncher.launch(perms.toArray(new String[0]));
    }

    private void enableLocation() {
        if (myLoc != null) return;
        myLoc = new MyLocationNewOverlay(new GpsMyLocationProvider(this), map);
        myLoc.setDirectionArrow(locationDot(), locationArrow());
        myLoc.setPersonAnchor(0.5f, 0.5f);
        myLoc.setDirectionAnchor(0.5f, 0.5f);
        myLoc.enableMyLocation();
        gpsPanel.startGnss();
        myLoc.runOnFirstFix(() -> ui.post(() -> {
            GeoPoint p = myLoc.getMyLocation();
            if (p == null) return;
            refreshMyAddress();
            if (destination == null) {
                if (splash != null) {
                    // layar pembuka masih menutupi peta: langsung pindah tanpa animasi,
                    // lalu tunggu tile & POI lokasi ini selesai sebelum layar pembuka meleleh
                    map.getController().setZoom(17.0);
                    map.getController().setCenter(p);
                    splashTilesOk = false;
                    ui.post(() -> poiLayer.update());
                } else {
                    map.getController().animateTo(p, 17.0, 800L);
                }
            } else if (routePts.isEmpty()) {
                requestRoute(p, destination);
            }
            if (splash != null) {
                splashGpsDone = true;
                splash.setItem(SplashView.GPS, SplashView.OK);
                checkSplash();
            }
        }));
        map.getOverlays().add(myLoc);
    }

    /** Posisi saat diam: titik kuning neon dengan cincin gelap dan pendar tipis. */
    private Bitmap locationDot() {
        int s = dp(30);
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float r = s / 2f;
        int neon = ContextCompat.getColor(this, R.color.loc_dot);
        p.setColor(neon & 0x40FFFFFF); // pendar
        c.drawCircle(r, r, r, p);
        p.setColor(ContextCompat.getColor(this, R.color.loc_outline));
        c.drawCircle(r, r, r - dp(5), p);
        p.setColor(neon);
        c.drawCircle(r, r, r - dp(7) - 1, p);
        return b;
    }

    /** Panah navigasi (posisi saat bergerak, mengikuti arah). */
    private Bitmap locationArrow() {
        int s = dp(40);
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Path path = new Path();
        path.moveTo(s / 2f, dp(4));
        path.lineTo(s - dp(8), s - dp(5));
        path.lineTo(s / 2f, s - dp(13));
        path.lineTo(dp(8), s - dp(5));
        path.close();
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(3));
        p.setColor(ContextCompat.getColor(this, R.color.loc_outline));
        c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(ContextCompat.getColor(this, R.color.loc_dot));
        c.drawPath(path, p);
        return b;
    }

    // ---------------------------------------------------------------- pencarian

    private void doSearch() {
        String q = etSearch.getText().toString().trim();
        if (q.isEmpty()) return;
        hideKeyboard();
        hideResults();
        pbSearch.setVisibility(View.VISIBLE);
        final int token = ++searchToken;
        final GeoPoint me = myLoc != null ? myLoc.getMyLocation() : null;
        // patokan jarak: posisi GPS, atau tengah peta jika GPS belum dapat sinyal
        final GeoPoint anchor = me != null ? me
                : new GeoPoint(map.getMapCenter().getLatitude(), map.getMapCenter().getLongitude());

        io.execute(() -> {
            try {
                final List<List<Place>> shown = new ArrayList<>(1);
                List<Place> res = searchPlaces(q, anchor, near -> ui.post(() -> {
                    if (token != searchToken) return;
                    shown.add(near);
                    showResults(near, me, anchor, null, null); // hasil terdekat tampil dulu, pencarian global masih berjalan
                }));
                ui.post(() -> {
                    if (token != searchToken) return;
                    pbSearch.setVisibility(View.GONE);
                    // tampilkan ulang hanya jika isinya berubah (supaya daftar tidak lompat ke atas)
                    if (res.isEmpty()) {
                        showResultsMessage("TIDAK DITEMUKAN", "Tidak ada tempat bernama \u201C" + q
                                + "\u201D. Coba ejaan lain atau tambahkan nama kota.", null);
                    } else if (shown.isEmpty() || !samePlaces(shown.get(0), res)) {
                        showResults(res, me, anchor, null, null);
                    }
                });
            } catch (Exception e) {
                ui.post(() -> {
                    if (token != searchToken) return;
                    pbSearch.setVisibility(View.GONE);
                    showResultsMessage("PENCARIAN GAGAL", MSG_OFFLINE, this::doSearch);
                });
            }
        });
    }

    /**
     * Pencarian AI: Gemini memahami permintaan bahasa bebas ("tempat makan murah dekat sini"),
     * lalu hasilnya dipakai untuk mencari tempat nyata lewat Overpass (kategori terdekat) atau Nominatim.
     */
    private void aiSearch(String raw) {
        final String q = raw.trim();
        if (q.isEmpty()) return;
        if (!GeminiClient.isConfigured()) {
            toast("API key Gemini belum diisi, memakai pencarian biasa");
            doSearch();
            return;
        }
        hideKeyboard();
        hideResults();
        pbSearch.setVisibility(View.VISIBLE);
        final int token = ++searchToken;
        final GeoPoint me = myLoc != null ? myLoc.getMyLocation() : null;
        final GeoPoint center = me != null ? me
                : new GeoPoint(map.getMapCenter().getLatitude(), map.getMapCenter().getLongitude());
        final String area = myAddress;

        io.execute(() -> {
            String msg;
            try {
                String prompt = "Permintaan pengguna: \"" + q + "\"\n"
                        + String.format(Locale.US, "Posisi acuan: %.5f, %.5f", center.getLatitude(), center.getLongitude())
                        + (me != null ? " (lokasi GPS pengguna)" : " (tengah peta)")
                        + (area != null ? "\nAlamat sekitar: " + area : "");
                JSONObject ai = GeminiClient.askJson(AI_SEARCH_SYSTEM, prompt);
                String mode = ai.optString("mode", "place");
                String filter = ai.optString("osm_filter", "").trim();
                String query = ai.optString("query", "").trim();
                int radius = Math.max(300, Math.min(10000, ai.optInt("radius_m", 1500)));
                String reply = ai.optString("reply", "");

                List<Place> res = new ArrayList<>();
                if ("nearby".equals(mode)) {
                    // 1) Nominatim per kategori, dibatasi area sekitar (cepat & stabil)
                    JSONArray cats = ai.optJSONArray("categories");
                    for (int i = 0; cats != null && i < Math.min(2, cats.length()); i++) {
                        if (i > 0) Thread.sleep(1100); // kebijakan Nominatim: maks 1 permintaan/detik
                        mergePlaces(res, nominatimNearby(cats.optString(i), center, radius));
                    }
                    if (res.isEmpty() && cats != null && cats.length() > 0 && radius < 5000) {
                        Thread.sleep(1100);
                        mergePlaces(res, nominatimNearby(cats.optString(0), center, 5000));
                    }
                    // 2) cadangan: Overpass (lebih lengkap, tapi server publiknya sering penuh)
                    if (res.isEmpty() && OSM_FILTER.matcher(filter).matches()) {
                        try {
                            res = overpass(filter, center, Math.max(radius, 3000));
                        } catch (IOException ignored) {
                        }
                    }
                    res.sort((a, b) -> Double.compare(center.distanceToAsDouble(a.pt), center.distanceToAsDouble(b.pt)));
                    if (res.size() > 10) res = new ArrayList<>(res.subList(0, 10));
                }
                // 3) pencarian tempat/alamat biasa, urut dari yang terdekat
                if (res.isEmpty()) {
                    if ("nearby".equals(mode)) Thread.sleep(1100); // jeda antar permintaan Nominatim
                    res = searchPlaces(query.isEmpty() ? q : query, center, null);
                }
                final List<Place> out = res;
                ui.post(() -> {
                    if (token != searchToken) return;
                    pbSearch.setVisibility(View.GONE);
                    if (out.isEmpty()) showResultsMessage("TIDAK DITEMUKAN",
                            "AI tidak menemukan tempat yang cocok di sekitar. Coba kata lain.", null);
                    else showResults(out, me, center, reply, null);
                });
                return;
            } catch (GeminiClient.AiException e) {
                msg = e.getMessage();
            } catch (Exception e) {
                msg = MSG_OFFLINE;
            }
            final String m = msg;
            ui.post(() -> {
                if (token != searchToken) return;
                pbSearch.setVisibility(View.GONE);
                showResultsMessage("PENCARIAN AI GAGAL", m, () -> aiSearch(q));
            });
        });
    }

    /** Radius pencarian sekitar (meter) dan batas jumlah hasil yang ditampilkan. */
    private static final int SEARCH_NEAR_M = 5000, SEARCH_WIDE_M = 50000, SEARCH_MAX = 15;
    /** Wilayah dengan place_rank sampai sini (kota/kabupaten/provinsi) ditaruh paling atas. */
    private static final int RANK_WILAYAH = 16;

    /**
     * Pencarian tempat/alamat, urut dari yang terdekat ke titik c (seperti Google Maps):
     *  1) cari HANYA di radius 5 km -> dikirim lewat {@code nearFirst} agar langsung tampil.
     *     Jika kosong, cari HANYA di radius 50 km.
     *  2) cari global tanpa patokan lokasi, supaya nama kota / tempat terkenal yang jauh tetap ketemu
     *     (mis. "malang" dari Surabaya -> Kota Malang, bukan hanya Jalan Kampung Malang).
     * Urutan akhir: wilayah (kota/kabupaten/provinsi) dulu, lalu tempat lain dari yang terdekat.
     * Nominatim membolehkan maks 1 permintaan/detik, jadi ada jeda di antara permintaan.
     */
    private static List<Place> searchPlaces(String q, GeoPoint c,
                                            java.util.function.Consumer<List<Place>> nearFirst) throws Exception {
        List<Place> res = new ArrayList<>();
        boolean anyOk = false;
        try {
            res = nominatimAround(q, c, SEARCH_NEAR_M, 40);
            anyOk = true;
            if (res.isEmpty()) {
                Thread.sleep(1100);
                res = nominatimAround(q, c, SEARCH_WIDE_M, 40);
            }
        } catch (IOException ignored) {
            // tetap coba pencarian global di bawah
        }
        sortResults(res, c);
        if (nearFirst != null && !res.isEmpty()) nearFirst.accept(new ArrayList<>(limit(res)));
        Thread.sleep(1100);
        try {
            mergePlaces(res, nominatimGlobal(q, 6));
            anyOk = true;
        } catch (IOException e) {
            if (!anyOk) throw e; // semua permintaan gagal -> koneksi bermasalah
        }
        sortResults(res, c);
        return limit(res);
    }

    /** Nominatim HANYA di dalam kotak sekitar titik c. */
    private static List<Place> nominatimAround(String q, GeoPoint c, int radius, int limit) throws Exception {
        double dLat = radius / 111320.0;
        double dLon = radius / (111320.0 * Math.cos(Math.toRadians(c.getLatitude())));
        return nominatimQuery(q, limit, "&bounded=1" + String.format(Locale.US, "&viewbox=%.5f,%.5f,%.5f,%.5f",
                c.getLongitude() - dLon, c.getLatitude() + dLat, c.getLongitude() + dLon, c.getLatitude() - dLat));
    }

    /** Nominatim tanpa patokan lokasi (urut menurut seberapa terkenal tempatnya). */
    private static List<Place> nominatimGlobal(String q, int limit) throws Exception {
        return nominatimQuery(q, limit, "");
    }

    private static List<Place> nominatimQuery(String q, int limit, String extra) throws Exception {
        String url = "https://nominatim.openstreetmap.org/search?format=jsonv2&accept-language=id"
                + "&limit=" + limit + extra + "&q=" + URLEncoder.encode(q, "UTF-8");
        JSONArray arr = new JSONArray(Net.get(url));
        List<Place> res = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) res.add(parsePlace(arr.getJSONObject(i)));
        return res;
    }

    /** Wilayah (kota/kabupaten/provinsi, yang paling terkenal dulu) di atas, lalu sisanya dari yang terdekat ke c. */
    private static void sortResults(List<Place> list, GeoPoint c) {
        list.sort((a, b) -> {
            if (a.wilayah != b.wilayah) return a.wilayah ? -1 : 1;
            if (a.wilayah) return Double.compare(b.importance, a.importance);
            return Double.compare(c.distanceToAsDouble(a.pt), c.distanceToAsDouble(b.pt));
        });
    }

    private static boolean samePlaces(List<Place> a, List<Place> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (a.get(i) != b.get(i)) return false;
        return true;
    }

    private static List<Place> limit(List<Place> list) {
        return list.size() > SEARCH_MAX ? new ArrayList<>(list.subList(0, SEARCH_MAX)) : list;
    }

    /** Cari kategori tempat (mis. "cafe", "fuel") hanya di dalam kotak sekitar titik c. */
    private static List<Place> nominatimNearby(String category, GeoPoint c, int radius) throws Exception {
        if (category == null || category.trim().isEmpty()) return new ArrayList<>();
        double dLat = radius / 111320.0;
        double dLon = radius / (111320.0 * Math.cos(Math.toRadians(c.getLatitude())));
        String url = "https://nominatim.openstreetmap.org/search?format=jsonv2&limit=20&bounded=1"
                + "&accept-language=id"
                + String.format(Locale.US, "&viewbox=%.5f,%.5f,%.5f,%.5f",
                c.getLongitude() - dLon, c.getLatitude() + dLat, c.getLongitude() + dLon, c.getLatitude() - dLat)
                + "&q=" + URLEncoder.encode(category.trim(), "UTF-8");
        JSONArray arr = new JSONArray(Net.get(url));
        List<Place> res = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            if (o.optString("name").isEmpty()) continue; // lewati yang tanpa nama (mis. ATM polos)
            res.add(parsePlace(o));
        }
        return res;
    }

    /** Gabungkan hasil tanpa duplikat (nama sama & berdekatan < 50 m). */
    private static void mergePlaces(List<Place> into, List<Place> add) {
        outer:
        for (Place p : add) {
            for (Place q : into) {
                if (q.name.equals(p.name) && q.pt.distanceToAsDouble(p.pt) < 50) continue outer;
            }
            into.add(p);
        }
    }

    /** Cari tempat bernama dengan tag OSM tertentu di sekitar titik (Overpass API), urut dari terdekat. */
    private static List<Place> overpass(String filter, GeoPoint c, int radius) throws Exception {
        String ql = String.format(Locale.US, "[out:json][timeout:10];nwr%s(around:%d,%.6f,%.6f);out center 60;",
                filter, radius, c.getLatitude(), c.getLongitude());
        String url = "https://overpass-api.de/api/interpreter?data=" + URLEncoder.encode(ql, "UTF-8");
        JSONArray els = new JSONObject(Net.get(url, 12000)).optJSONArray("elements");
        List<Place> res = new ArrayList<>();
        if (els == null) return res;
        for (int i = 0; i < els.length(); i++) {
            JSONObject e = els.getJSONObject(i);
            JSONObject tags = e.optJSONObject("tags");
            if (tags == null || tags.optString("name").isEmpty()) continue;
            JSONObject pos = e.has("lat") ? e : e.optJSONObject("center");
            if (pos == null) continue;
            Place p = new Place();
            p.name = tags.optString("name");
            p.pt = new GeoPoint(pos.getDouble("lat"), pos.getDouble("lon"));
            p.kategori = PoiLayer.kategori("", tags.optString("amenity", tags.optString("shop",
                    tags.optString("tourism", tags.optString("leisure", "")))));
            String street = tags.optString("addr:street");
            String no = tags.optString("addr:housenumber");
            String kind = tags.optString("cuisine", tags.optString("amenity", tags.optString("shop", "")))
                    .replace('_', ' ').replace(";", ", ");
            p.address = !street.isEmpty()
                    ? street + (no.isEmpty() ? "" : " " + no) + (kind.isEmpty() ? "" : " • " + kind)
                    : kind;
            res.add(p);
        }
        res.sort((a, b) -> Double.compare(c.distanceToAsDouble(a.pt), c.distanceToAsDouble(b.pt)));
        return res.size() > 10 ? new ArrayList<>(res.subList(0, 10)) : res;
    }

    private static Place parsePlace(JSONObject o) throws Exception {
        Place p = new Place();
        String display = o.optString("display_name", "");
        String name = o.optString("name", "");
        if (name.isEmpty()) {
            int comma = display.indexOf(',');
            name = comma > 0 ? display.substring(0, comma) : display;
        }
        String addr = display;
        if (addr.startsWith(name)) addr = addr.substring(name.length());
        addr = addr.replaceFirst("^[,\\s]+", "");
        p.name = name;
        p.address = addr;
        p.pt = new GeoPoint(Double.parseDouble(o.getString("lat")), Double.parseDouble(o.getString("lon")));
        // place_rank Nominatim: 4 negara, 8 provinsi, 12 kabupaten, 16 kota, 19+ desa, 26 jalan, 30 gedung
        String cat = o.optString("category");
        p.wilayah = ("boundary".equals(cat) || "place".equals(cat)) && o.optInt("place_rank", 30) <= RANK_WILAYAH;
        p.importance = o.optDouble("importance", 0);
        p.kategori = PoiLayer.kategori(cat, o.optString("type"));
        return p;
    }

    /** Hasil di luar radius ini (dan bukan kota/provinsi) dipisah ke bagian "LEBIH JAUH". */
    private static final double FAR_M = 50000;
    private static final int FAR_MAX = 3;

    /**
     * Tampilkan sheet hasil. Tempat dalam 50 km (atau wilayah seperti kota) di atas; tempat yang jauh
     * (mis. nama jalan yang sama di kota lain) dipisah di bawah judul "LEBIH JAUH" dan dibatasi 3,
     * supaya daftar tidak penuh hasil ratusan km. Tiap hasil memakai ikon & warna kategorinya.
     */
    private void showResults(List<Place> res, GeoPoint me, GeoPoint anchor, String aiReply, String title) {
        List<Place> near = new ArrayList<>(), far = new ArrayList<>();
        for (Place p : res) {
            if (p.wilayah || anchor == null || anchor.distanceToAsDouble(p.pt) <= FAR_M) near.add(p);
            else far.add(p);
        }
        List<Object> rows = new ArrayList<>(near);
        if (!far.isEmpty()) {
            if (!near.isEmpty()) rows.add("LEBIH JAUH · > 50 KM");
            rows.addAll(near.isEmpty() ? far : far.subList(0, Math.min(FAR_MAX, far.size())));
        }
        int n = rows.size() - (near.isEmpty() || far.isEmpty() ? 0 : 1);

        boolean hasAi = aiReply != null && !aiReply.isEmpty();
        groupAiReply.setVisibility(hasAi ? View.VISIBLE : View.GONE);
        tvAiReply.setText(hasAi ? aiReply : "");
        groupResultsMsg.setVisibility(View.GONE);
        lvResultsBox.setVisibility(View.VISIBLE);
        tvResultsTitle.setText((title != null ? title : near.isEmpty() ? "HASIL TERJAUH" : "HASIL")
                + " · " + n + " TEMPAT");
        lvResults.setAdapter(new PlaceAdapter(rows, me));
        lvResults.setOnItemClickListener((parent, view, pos, id) -> {
            Object o = rows.get(pos);
            if (!(o instanceof Place)) return;
            Place p = (Place) o;
            hideResults();
            etSearch.setText(p.name);
            hideKeyboard();
            setDestination(p);
        });
        cardResults.setVisibility(View.VISIBLE);
        renderState();
    }

    private class PlaceAdapter extends ArrayAdapter<Object> {
        private final GeoPoint me;

        PlaceAdapter(List<Object> items, GeoPoint me) {
            super(MainActivity.this, 0, items);
            this.me = me;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(int pos) {
            return getItem(pos) instanceof Place ? 0 : 1;
        }

        @Override
        public boolean isEnabled(int pos) {
            return getItem(pos) instanceof Place;
        }

        @NonNull
        @Override
        public View getView(int pos, View v, @NonNull ViewGroup parent) {
            Object o = getItem(pos);
            if (!(o instanceof Place)) {
                if (v == null) v = LayoutInflater.from(getContext()).inflate(R.layout.item_place_header, parent, false);
                ((TextView) v).setText(String.valueOf(o));
                return v;
            }
            if (v == null) v = LayoutInflater.from(getContext()).inflate(R.layout.item_place, parent, false);
            Place p = (Place) o;
            ((TextView) v.findViewById(R.id.tvTitle)).setText(p.name);
            TextView sub = v.findViewById(R.id.tvSubtitle);
            sub.setText(p.address);
            sub.setVisibility(p.address.isEmpty() ? View.GONE : View.VISIBLE);
            ((TextView) v.findViewById(R.id.tvDistance))
                    .setText(me != null ? formatDist(me.distanceToAsDouble(p.pt)) : "");
            TextView icon = v.findViewById(R.id.tvIcon);
            String k = p.wilayah ? "wilayah" : p.kategori;
            int warna = p.wilayah ? ContextCompat.getColor(getContext(), R.color.neon_cyan) : PoiLayer.warnaKategori(k);
            icon.setText(p.wilayah ? "◎" : PoiLayer.simbolKategori(k));
            icon.setTextColor(warna);
            android.graphics.drawable.GradientDrawable ring = new android.graphics.drawable.GradientDrawable();
            ring.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            ring.setColor(0xFF0B0B14);
            ring.setStroke(dp(2), warna);
            icon.setBackground(ring);
            return v;
        }
    }

    // ---------------------------------------------------------------- chip kategori

    /** {label, kategori ikon, kata kunci Nominatim, filter Overpass cadangan} */
    private static final String[][] KATEGORI_CHIP = {
            {"Makan", "makan", "restaurant", "[\"amenity\"~\"^(restaurant|fast_food|food_court)$\"]"},
            {"Kafe", "kafe", "cafe", "[\"amenity\"=\"cafe\"]"},
            {"SPBU", "spbu", "fuel", "[\"amenity\"=\"fuel\"]"},
            {"ATM", "bank", "atm", "[\"amenity\"~\"^(atm|bank)$\"]"},
            {"Minimarket", "belanja", "convenience", "[\"shop\"~\"^(convenience|supermarket)$\"]"},
            {"Apotek", "apotek", "pharmacy", "[\"amenity\"=\"pharmacy\"]"},
            {"Masjid", "ibadah", "mosque", "[\"amenity\"=\"place_of_worship\"][\"religion\"=\"muslim\"]"},
            {"RS & Klinik", "kesehatan", "hospital", "[\"amenity\"~\"^(hospital|clinic)$\"]"},
            {"Hotel", "hotel", "hotel", "[\"tourism\"~\"^(hotel|guest_house)$\"]"},
    };

    private void setupCategoryChips() {
        com.google.android.material.chip.ChipGroup g = findViewById(R.id.chipsKategori);
        for (String[] k : KATEGORI_CHIP) {
            com.google.android.material.chip.Chip c = new com.google.android.material.chip.Chip(this);
            c.setText(k[0]);
            c.setChipIconTint(android.content.res.ColorStateList.valueOf(PoiLayer.warnaKategori(k[1])));
            c.setContentDescription("Cari " + k[0] + " terdekat");
            c.setOnClickListener(v -> searchCategory(k));
            g.addView(c);
        }
    }

    /** Chip kategori: cari jenis tempat itu di sekitar posisi (3 km, lalu 8 km), urut dari terdekat. */
    private void searchCategory(String[] k) {
        hideKeyboard();
        etSearch.setText(k[0]);
        pbSearch.setVisibility(View.VISIBLE);
        final int token = ++searchToken;
        final GeoPoint me = myLoc != null ? myLoc.getMyLocation() : null;
        final GeoPoint c = me != null ? me
                : new GeoPoint(map.getMapCenter().getLatitude(), map.getMapCenter().getLongitude());
        io.execute(() -> {
            try {
                List<Place> res = nominatimNearby(k[2], c, 3000);
                if (res.size() < 3) {
                    Thread.sleep(1100); // kebijakan Nominatim: maks 1 permintaan/detik
                    mergePlaces(res, nominatimNearby(k[2], c, 8000));
                }
                if (res.isEmpty()) {
                    try {
                        res = overpass(k[3], c, 8000);
                    } catch (IOException ignored) {
                    }
                }
                for (Place p : res) if ("umum".equals(p.kategori)) p.kategori = k[1];
                res.sort((a, b) -> Double.compare(c.distanceToAsDouble(a.pt), c.distanceToAsDouble(b.pt)));
                final List<Place> out = limit(res);
                ui.post(() -> {
                    if (token != searchToken) return;
                    pbSearch.setVisibility(View.GONE);
                    if (out.isEmpty()) showResultsMessage(k[0].toUpperCase(Locale.ROOT),
                            "Tidak ada " + k[0].toLowerCase(Locale.ROOT) + " dalam 8 km dari sini.", null);
                    else showResults(out, me, c, null, k[0].toUpperCase(Locale.ROOT) + " TERDEKAT");
                });
            } catch (Exception e) {
                ui.post(() -> {
                    if (token != searchToken) return;
                    pbSearch.setVisibility(View.GONE);
                    showResultsMessage(k[0].toUpperCase(Locale.ROOT), MSG_OFFLINE, () -> searchCategory(k));
                });
            }
        });
    }

    /** Reverse geocoding titik yang ditekan lama: Nominatim (nama tempat), cadangan Geocoder Android (P7). */
    private void reverseGeocode(GeoPoint p) {
        final GeoPoint target = p;
        io.execute(() -> {
            Place pl = null;
            try {
                String url = String.format(Locale.US,
                        "https://nominatim.openstreetmap.org/reverse?format=jsonv2&accept-language=id&lat=%.6f&lon=%.6f",
                        p.getLatitude(), p.getLongitude());
                JSONObject o = new JSONObject(Net.get(url));
                if (o.has("lat")) pl = parsePlace(o);
            } catch (Exception ignored) {
            }
            if (pl == null) {
                String addr = TempatDialog.reverseGeocode(this, p.getLatitude(), p.getLongitude());
                if (addr != null) {
                    pl = new Place();
                    int comma = addr.indexOf(',');
                    pl.name = comma > 0 ? addr.substring(0, comma) : addr;
                    pl.address = addr;
                }
            }
            if (pl == null) return; // tetap pakai koordinat sebagai label
            final Place res = pl;
            ui.post(() -> {
                if (destination != target) return; // tujuan sudah diganti
                tvDestName.setText(res.name);
                tvDestAddr.setText(res.address);
                tvDestAddr.setVisibility(View.VISIBLE);
                if (destMarker != null) destMarker.setTitle(res.name);
                if (currentPlace != null) {
                    currentPlace.name = res.name;
                    currentPlace.address = res.address;
                }
            });
        });
    }

    /** Ikon POI diketuk: jadikan tujuan (kartu rute muncul, bisa ★ disimpan / navigasi). */
    private void onPoiClicked(PoiLayer.Poi poi) {
        if (navigating) {
            toast(poi.nama + " • " + PoiLayer.labelKategori(poi.kategori));
            return;
        }
        Place p = new Place();
        p.pt = new GeoPoint(poi.lat, poi.lon);
        p.name = poi.nama;
        p.kategori = poi.kategori;
        p.address = PoiLayer.labelKategori(poi.kategori)
                + (poi.alamat != null && !poi.alamat.isEmpty() ? " • " + poi.alamat : "");
        etSearch.setText(poi.nama);
        hideResults();
        setDestination(p);
    }

    /** Tombol ★ di kartu rute: simpan tujuan ke SQLite lewat dialog (P04 + P05). */
    private void saveDestinationAsFavorite() {
        if (destination == null) return;
        Tempat t = new Tempat();
        t.nama = tvDestName.getText().toString();
        t.alamat = tvDestAddr.getText().toString();
        t.lat = destination.getLatitude();
        t.lon = destination.getLongitude();
        t.kategori = "Umum";
        TempatDialog.show(this, db, t, saved ->
                ((ImageButton) findViewById(R.id.btnSaveDest)).setImageResource(R.drawable.ic_star));
    }

    // ---------------------------------------------------------------- tujuan & rute

    private void setDestination(Place place) {
        if (navigating) stopNavigation();
        destination = place.pt;
        currentPlace = place;
        ((ImageButton) findViewById(R.id.btnSaveDest)).setImageResource(R.drawable.ic_star_border);
        if (destMarker == null) {
            destMarker = new Marker(map);
            destMarker.setIcon(ContextCompat.getDrawable(this, R.drawable.ic_dest_pin));
            destMarker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM);
            destMarker.setInfoWindow(null);
            destMarker.setOnMarkerClickListener((m, mv) -> true);
            map.getOverlays().add(destMarker);
        }
        destMarker.setPosition(place.pt);
        destMarker.setTitle(place.name);

        clearRoute();
        tvDestName.setText(place.name);
        tvDestAddr.setText(place.address);
        tvDestAddr.setVisibility(place.address == null || place.address.isEmpty() ? View.GONE : View.VISIBLE);
        tvEta.setText("");
        renderState();
        map.getController().animateTo(place.pt);

        GeoPoint me = myLoc != null ? myLoc.getMyLocation() : null;
        if (me != null) {
            requestRoute(me, place.pt);
        } else {
            tvDist.setText("Menunggu lokasi GPS…");
            btnStart.setEnabled(false);
            ensurePermission();
        }
        map.invalidate();
    }

    /** Batalkan tujuan & rute, kembali ke mode jelajah. */
    private void exitRoute() {
        routeToken++; // abaikan rute yang masih dimuat
        destination = null;
        clearRoute();
        if (navigating) stopNavigation();
        if (destMarker != null) {
            map.getOverlays().remove(destMarker);
            destMarker = null;
        }
        etSearch.setText("");
        pbRoute.setVisibility(View.GONE);
        renderState();
        map.invalidate();
    }

    private void clearRoute() {
        if (routeLine != null) map.getOverlays().remove(routeLine);
        if (routeCasing != null) map.getOverlays().remove(routeCasing);
        routeLine = routeCasing = null;
        routePts.clear();
        routeCum = new double[0];
        steps.clear();
    }

    private void requestRoute(GeoPoint from, GeoPoint to) {
        final int token = ++routeToken;
        final String prof = profile;
        if (!navigating) {
            pbRoute.setVisibility(View.VISIBLE);
            tvEta.setText("");
            tvDist.setText("Menghitung rute…");
            btnStart.setEnabled(false);
        }
        io.execute(() -> {
            try {
                String url = "https://routing.openstreetmap.de/" + prof + "/route/v1/driving/"
                        + from.getLongitude() + "," + from.getLatitude() + ";"
                        + to.getLongitude() + "," + to.getLatitude()
                        + "?overview=full&geometries=geojson&steps=true";
                JSONObject root = new JSONObject(Net.get(url));
                if (!"Ok".equals(root.optString("code"))) throw new IOException("Rute tidak ditemukan");

                JSONObject route = root.getJSONArray("routes").getJSONObject(0);
                List<GeoPoint> pts = new ArrayList<>();
                JSONArray coords = route.getJSONObject("geometry").getJSONArray("coordinates");
                for (int i = 0; i < coords.length(); i++) {
                    JSONArray c = coords.getJSONArray(i);
                    pts.add(new GeoPoint(c.getDouble(1), c.getDouble(0)));
                }

                List<Step> st = new ArrayList<>();
                JSONArray js = route.getJSONArray("legs").getJSONObject(0).getJSONArray("steps");
                for (int i = 0; i < js.length(); i++) {
                    JSONObject s = js.getJSONObject(i);
                    JSONObject man = s.getJSONObject("maneuver");
                    JSONArray loc = man.getJSONArray("location");
                    Step step = new Step();
                    step.at = new GeoPoint(loc.getDouble(1), loc.getDouble(0));
                    step.type = man.optString("type");
                    step.modifier = man.optString("modifier");
                    step.distance = s.optDouble("distance", 0);
                    step.text = describe(man, s.optString("name", ""));
                    st.add(step);
                }

                double dist = route.getDouble("distance");
                double dur = route.getDouble("duration");
                ui.post(() -> {
                    if (token == routeToken) showRoute(pts, st, dist, dur);
                });
            } catch (Exception e) {
                ui.post(() -> {
                    if (token != routeToken) return;
                    pbRoute.setVisibility(View.GONE);
                    if (navigating) {
                        tvInstruction.setText("Gagal mencari rute baru");
                    } else {
                        tvEta.setText("");
                        tvDist.setText("Rute tidak ditemukan. Coba moda lain.");
                    }
                });
            }
        });
    }

    private void showRoute(List<GeoPoint> pts, List<Step> st, double dist, double dur) {
        clearRoute();
        routePts.addAll(pts);
        steps.addAll(st);
        routeDist = dist;
        routeDur = dur;
        routeCum = new double[pts.size()];
        for (int i = 1; i < pts.size(); i++) {
            routeCum[i] = routeCum[i - 1] + pts.get(i - 1).distanceToAsDouble(pts.get(i));
        }
        stepIdx = steps.size() > 1 ? 1 : 0;
        spokenStage = 0;

        routeCasing = makeLine(pts, R.color.route_casing, 10);
        routeLine = makeLine(pts, R.color.route_main, 6);
        map.getOverlays().add(1, routeCasing);
        map.getOverlays().add(2, routeLine);

        pbRoute.setVisibility(View.GONE);
        btnStart.setEnabled(true);
        tvEta.setText(formatDur(dur));
        tvDist.setText("(" + formatDist(dist) + ")  •  tiba " + clockIn(dur));

        if (!navigating && pts.size() > 1) map.post(() -> fitRoute(pts));
        map.invalidate();
    }

    /**
     * Bingkai seluruh rute di bagian peta yang TERLIHAT: di antara strip status di atas dan sheet rute
     * di bawah. Kotak batas diperluas tidak simetris (lebih banyak ke arah yang tertutup), jadi titik
     * awal dan tujuan tidak tersembunyi di balik kartu.
     */
    private void fitRoute(List<GeoPoint> pts) {
        if (pts.size() < 2 || map.getHeight() == 0) return;
        BoundingBox bb = BoundingBox.fromGeoPoints(pts);
        int h = map.getHeight(), w = map.getWidth(), pad = dp(20);
        int[] loc = new int[2], mapLoc = new int[2];
        map.getLocationInWindow(mapLoc);
        View top = navigating ? cardBanner : cardStrip;
        top.getLocationInWindow(loc);
        int topObs = top.getVisibility() == View.VISIBLE ? loc[1] + top.getHeight() - mapLoc[1] : 0;
        View bottom = findViewById(R.id.bottomBar);
        bottom.getLocationInWindow(loc);
        int bottomObs = Math.max(0, mapLoc[1] + h - loc[1]);
        int visible = h - topObs - bottomObs - 2 * pad;
        if (visible < h / 6) { // layar terlalu sempit (mis. teks sangat besar): bingkai biasa
            map.zoomToBoundingBox(bb.increaseByScale(1.3f), true, pad, 18.0, null);
            return;
        }
        double latSpan = Math.max(bb.getLatitudeSpan(), 0.0005), lonSpan = Math.max(bb.getLongitudeSpanWithDateLine(), 0.0005);
        double perPx = latSpan / visible;
        double north = bb.getLatNorth() + (topObs + pad) * perPx;
        double south = bb.getLatSouth() - (bottomObs + pad) * perPx;
        double lonPad = lonSpan * pad / Math.max(1, w - 2 * pad);
        BoundingBox fit = new BoundingBox(Math.min(85, north), bb.getLonEast() + lonPad,
                Math.max(-85, south), bb.getLonWest() - lonPad);
        map.zoomToBoundingBox(fit, true, 0, 18.0, null);
    }

    private Polyline makeLine(List<GeoPoint> pts, int colorRes, int widthDp) {
        Polyline l = new Polyline();
        l.setPoints(pts);
        Paint p = l.getOutlinePaint();
        p.setColor(ContextCompat.getColor(this, colorRes));
        p.setStrokeWidth(dp(widthDp));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setAntiAlias(true);
        return l;
    }

    // ---------------------------------------------------------------- navigasi

    private void startNavigation() {
        if (routePts.isEmpty() || steps.isEmpty()) {
            toast("Rute belum tersedia");
            return;
        }
        if (myLoc == null || myLoc.getMyLocation() == null) {
            toast("Lokasi GPS belum didapat");
            return;
        }
        navigating = true;
        stepIdx = steps.size() > 1 ? 1 : 0;
        spokenStage = 0;
        if (compassMode) setCompassMode(false); // saat navigasi, peta diputar oleh arah GPS
        renderState();
        applyLayer(); // status bar terang di atas banner hijau
        myLoc.enableFollowLocation();
        map.getController().setZoom(18.5);
        speak("Navigasi dimulai");
        startTrip();
        ui.post(tick);
    }

    // ---------------------------------------------------------------- perekaman perjalanan (riwayat)

    private void startTrip() {
        trip = new Perjalanan();
        trip.tujuan = tvDestName.getText().toString();
        trip.alamat = tvDestAddr.getText().toString();
        trip.lat = destination.getLatitude();
        trip.lon = destination.getLongitude();
        trip.moda = modeLabel();
        trip.jarakRute = routeDist;
        trip.mulai = System.currentTimeMillis();
        tripLastPt = myLoc.getMyLocation();
        tripStepsBase = hub.getSteps();
    }

    /** Tambah jarak tempuh dari GPS (abaikan fix yang tidak akurat / lompatan kecil). */
    private void trackTrip(GeoPoint me, Location fix) {
        if (trip == null || me == null) return;
        if (fix != null && fix.hasAccuracy() && fix.getAccuracy() > 35) return;
        if (tripLastPt == null) {
            tripLastPt = me;
            return;
        }
        double d = tripLastPt.distanceToAsDouble(me);
        if (d >= 5) {
            trip.jarakTempuh += d;
            tripLastPt = me;
        }
    }

    private int tripSteps() {
        return Math.max(0, hub.getSteps() - tripStepsBase);
    }

    /** Simpan perjalanan ke tabel riwayat (SQLite). */
    private void finishTrip(String status) {
        if (trip == null) return;
        Perjalanan t = trip;
        trip = null;
        t.selesai = System.currentTimeMillis();
        t.durasi = (t.selesai - t.mulai) / 1000;
        t.langkah = tripSteps();
        t.status = status;
        if (t.durasi < 10 && t.jarakTempuh < 10) return; // terlalu singkat, tidak dicatat
        db.insertPerjalanan(t);
        if (!isFinishing()) {
            toast("Perjalanan dicatat ke Riwayat (" + TempatAdapter.formatJarak(t.jarakTempuh)
                    + (t.langkah > 0 ? ", " + t.langkah + " langkah" : "") + ")");
        }
    }

    private void stopNavigation() {
        if (!navigating) return;
        navigating = false;
        finishTrip(Perjalanan.DIBATALKAN); // tidak berbuat apa-apa jika sudah dicatat sebagai "selesai"
        ui.removeCallbacks(tick);
        if (myLoc != null) myLoc.disableFollowLocation();
        map.setMapOrientation(0f);
        if (tts != null) tts.stop();
        renderState();
        applyLayer();
        if (routePts.size() > 1) {
            List<GeoPoint> pts = new ArrayList<>(routePts);
            map.post(() -> fitRoute(pts)); // tunggu kartu rute selesai diukur ulang
        }
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!navigating) return;
            GeoPoint me = myLoc != null ? myLoc.getMyLocation() : null;
            if (me != null && !steps.isEmpty()) {
                Location fix = myLoc.getLastFix();
                if (fix != null && fix.hasBearing() && fix.getSpeed() > 1f) {
                    map.setMapOrientation(-fix.getBearing()); // bergerak: arah dari GPS
                } else if (hub.hasCompass() && !Float.isNaN(hub.getAzimuth())) {
                    map.setMapOrientation(-hub.getAzimuth()); // diam/pelan (mis. jalan kaki): arah dari kompas
                }
                trackTrip(me, fix);

                boolean last = stepIdx == steps.size() - 1;
                Step s = steps.get(stepIdx);
                double d = me.distanceToAsDouble(s.at);

                if (last && d < 30) {
                    speak("Anda telah tiba di tujuan");
                    toast("Anda telah tiba di tujuan");
                    finishTrip(Perjalanan.SELESAI);
                    exitRoute();
                    return;
                }
                if (!last && d < 25) {
                    stepIdx++;
                    spokenStage = 0;
                    s = steps.get(stepIdx);
                    d = me.distanceToAsDouble(s.at);
                }

                ivManeuver.setImageResource(maneuverIcon(s));
                ivManeuver.setRotation(maneuverRotation(s));
                ivManeuver.setScaleX(isRightTurn(s) && usesMirror(s) ? -1f : 1f);
                tvStepDist.setText(formatDist(d));
                tvInstruction.setText(s.text);

                double[] near = nearestOnRoute(me);
                remainDist = Math.max(0, routeDist - near[1]);
                remainDur = routeDist > 0 ? routeDur * remainDist / routeDist : 0;
                tvRemainTime.setText(formatDur(remainDur));
                int langkah = tripSteps();
                tvRemainInfo.setText(formatDist(remainDist) + "  •  tiba " + clockIn(remainDur)
                        + ("routed-foot".equals(profile) || langkah > 0 ? "  •  " + langkah + " langkah" : ""));

                if (spokenStage < 1 && d < 300) {
                    spokenStage = 1;
                    speak("Dalam " + spokenDist(d) + ", " + s.text);
                } else if (spokenStage < 2 && d < 50) {
                    spokenStage = 2;
                    speak(s.text);
                }

                // Keluar jalur -> hitung ulang rute
                long now = System.currentTimeMillis();
                if (near[0] > 60 && now - lastReroute > 10000 && destination != null) {
                    lastReroute = now;
                    tvInstruction.setText("Mencari rute baru…");
                    speak("Mengarahkan ulang");
                    requestRoute(me, destination);
                }
            }
            ui.postDelayed(this, 1000);
        }
    };

    /**
     * Titik terdekat di garis rute.
     * @return {jarak tegak lurus ke rute (m), jarak sudah ditempuh sepanjang rute (m)}
     */
    private double[] nearestOnRoute(GeoPoint p) {
        double best = Double.MAX_VALUE, along = 0;
        double cos = Math.cos(Math.toRadians(p.getLatitude()));
        for (int i = 0; i + 1 < routePts.size(); i++) {
            GeoPoint a = routePts.get(i), b = routePts.get(i + 1);
            double ax = (a.getLongitude() - p.getLongitude()) * cos * 111320;
            double ay = (a.getLatitude() - p.getLatitude()) * 110540;
            double bx = (b.getLongitude() - p.getLongitude()) * cos * 111320;
            double by = (b.getLatitude() - p.getLatitude()) * 110540;
            double dx = bx - ax, dy = by - ay;
            double len2 = dx * dx + dy * dy;
            double t = len2 == 0 ? 0 : Math.max(0, Math.min(1, -(ax * dx + ay * dy) / len2));
            double dist = Math.hypot(ax + t * dx, ay + t * dy);
            if (dist < best) {
                best = dist;
                along = routeCum[i] + t * (routeCum[i + 1] - routeCum[i]);
            }
        }
        return new double[]{best, along};
    }

    // ---------------------------------------------------------------- 3 sensor

    private void setupSensors() {
        btnCompass = findViewById(R.id.btnCompass);
        if (!hub.hasCompass()) {
            btnCompass.setVisibility(View.GONE);
            tvStripHeading.setVisibility(View.GONE);
        }

        // Tap: putar peta mengikuti arah HP. Tekan lama: buka layar Kompas & Sensor.
        btnCompass.setOnClickListener(v -> {
            if (navigating) {
                toast("Saat navigasi, peta otomatis mengikuti arah");
                return;
            }
            if (!prefs.getBoolean(Prefs.KOMPAS_PUTAR_PETA, true)) {
                map.setMapOrientation(0f); // hanya reset ke utara
                toast("Peta menghadap utara (putar-peta dimatikan di Pengaturan)");
                return;
            }
            setCompassMode(!compassMode);
        });
        btnCompass.setOnLongClickListener(v -> {
            openScreen(SensorActivity.class, true);
            return true;
        });

        hub.setListener(new SensorHub.Listener() {
            @Override
            public void onHeading(float az) {
                long now = System.currentTimeMillis();
                if (now - lastCompassUi < 100) return;
                lastCompassUi = now;
                // ikon kompas menunjuk utara relatif terhadap tampilan peta
                float mapRot = map.getMapOrientation();
                btnCompass.setRotation(compassMode ? -az : mapRot);
                tvStripHeading.setText(headingText(az));
                if (compassMode && !navigating) map.setMapOrientation(-az);
            }

            @Override
            public void onShake() {
                MainActivity.this.onShake();
            }
        });
    }

    private void setCompassMode(boolean on) {
        compassMode = on;
        btnCompass.setImageTintList(on ? android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(this, R.color.neon_cyan)) : null);
        btnCompass.setBackgroundResource(on ? R.drawable.bg_hud_chip : 0);
        btnCompass.setContentDescription(getString(R.string.cd_compass) + (on ? ". Aktif" : ""));
        if (!on) {
            map.setMapOrientation(0f);
            btnCompass.setRotation(0f);
        }
        toast(on ? "Mode kompas: peta mengikuti arah HP" : "Peta menghadap utara");
    }

    /** Arah hadap HP untuk strip status, mis. "045° TL". */
    private static String headingText(float az) {
        int d = Math.round((az % 360 + 360) % 360) % 360;
        String[] arah = {"U", "TL", "T", "TG", "S", "BD", "B", "BL"};
        return String.format(Locale.US, "%03d° %s", d, arah[Math.round(d / 45f) % 8]);
    }

    /** Sensor goyang (akselerometer): klaim quest, atau aksi cepat sesuai Pengaturan. */
    private void onShake() {
        if (isFinishing()) return;
        if (quest != null) { // goyang = klaim side quest
            if (questReady) claimQuest();
            else toast("Belum bisa klaim: " + questMissing());
            return;
        }
        if (!prefs.getBoolean(Prefs.SHAKE_AKTIF, true)) return;
        android.os.Vibrator vib = (android.os.Vibrator) getSystemService(VIBRATOR_SERVICE);
        if (vib != null) vib.vibrate(android.os.VibrationEffect.createOneShot(150,
                android.os.VibrationEffect.DEFAULT_AMPLITUDE));

        if (prefs.getInt(Prefs.SHAKE_AKSI, Prefs.SHAKE_SIMPAN) == Prefs.SHAKE_AI) {
            refreshMyAddress();
            chatSheet.show();
            requestSpeech(chatSheet::send);
        } else {
            quickSaveLocation();
        }
    }

    /** Simpan posisi GPS sekarang langsung ke SQLite (mis. menandai tempat parkir). */
    private void quickSaveLocation() {
        GeoPoint me = myLoc != null ? myLoc.getMyLocation() : null;
        if (me == null) {
            toast("Goyang terdeteksi, tapi lokasi GPS belum didapat");
            return;
        }
        Tempat t = new Tempat();
        t.nama = "Lokasi " + new SimpleDateFormat("d MMM HH.mm", ID).format(new Date());
        t.kategori = "Parkir";
        t.alamat = myAddress != null ? myAddress : "";
        t.lat = me.getLatitude();
        t.lon = me.getLongitude();
        t.catatan = "Disimpan dengan menggoyang HP";
        t.dibuat = System.currentTimeMillis();
        t.id = db.insertTempat(t);

        com.google.android.material.snackbar.Snackbar
                .make(findViewById(R.id.overlay), "📳 Lokasi disimpan ke Tempat Favorit",
                        com.google.android.material.snackbar.Snackbar.LENGTH_LONG)
                .setAction("Ubah", v -> TempatDialog.show(this, db, t, null))
                .show();
    }

    // ---------------------------------------------------------------- AI Side Quest

    private void bindQuestViews() {
        if (cardQuest != null) return;
        cardQuest = findViewById(R.id.cardQuest);
        tvQuestXp = findViewById(R.id.tvQuestXp);
        tvQuestJudul = findViewById(R.id.tvQuestJudul);
        tvQuestTempat = findViewById(R.id.tvQuestTempat);
        tvQuestLangkah = findViewById(R.id.tvQuestLangkah);
        tvQuestArah = findViewById(R.id.tvQuestArah);
        tvQuestKlaim = findViewById(R.id.tvQuestKlaim);
        pbQuest = findViewById(R.id.pbQuest);
    }

    /**
     * Muat quest aktif dari SQLite.
     * @param baruDimulai true jika baru dipilih di layar Side Quest -> tujuan rute diarahkan ke tempat quest
     */
    private void loadQuest(boolean baruDimulai) {
        bindQuestViews();
        Quest q = db.getActiveQuest();
        if (q == null) {
            quest = null;
            ui.removeCallbacks(questTick);
            cardQuest.setVisibility(View.GONE);
            return;
        }
        boolean sama = quest != null && quest.id == q.id;
        if (!sama) {
            quest = q;
            questStepBase = hub.getSteps();
            arahOk = false;
            arahHoldStart = 0;
            questReady = false;
        }
        cardQuest.setVisibility(View.VISIBLE);
        tvQuestJudul.setText(quest.emojiTingkat() + " " + quest.judul);
        tvQuestXp.setText("+" + quest.xp + " XP");
        if (baruDimulai) {
            if (quest.punyaTempat) {
                Place p = new Place();
                p.pt = new GeoPoint(quest.lat, quest.lon);
                p.name = quest.tempatNama;
                p.address = quest.tempatAlamat != null ? quest.tempatAlamat : "";
                MaterialButtonToggleGroup tg = findViewById(R.id.tgMode);
                tg.check(R.id.btnFoot); // side quest = jalan kaki
                profile = "routed-foot";
                etSearch.setText(p.name);
                setDestination(p);
            }
            new MaterialAlertDialogBuilder(this)
                    .setTitle("⚔ " + quest.judul)
                    .setMessage(quest.deskripsi + "\n\n" + quest.ringkasSyarat()
                            + "\n\nSyarat dicek otomatis oleh sensor. Kalau semua ✅, goyang HP untuk klaim XP!")
                    .setPositiveButton("Gas!", null)
                    .show();
        }
        ui.removeCallbacks(questTick);
        ui.post(questTick);
    }

    private int questSteps() {
        return quest == null ? 0 : quest.langkah + Math.max(0, hub.getSteps() - questStepBase);
    }

    private void saveQuestProgress() {
        if (quest == null) return;
        quest.langkah = questSteps();
        questStepBase = hub.getSteps();
        db.updateQuest(quest);
    }

    /** Cek syarat quest tiap detik: GPS (tempat), sensor langkah, kompas (arah). */
    private final Runnable questTick = new Runnable() {
        @Override
        public void run() {
            if (quest == null) return;
            int selesai = 0, total = 0;

            // 1) tempat (GPS)
            if (quest.punyaTempat) {
                total++;
                GeoPoint me = myLoc != null ? myLoc.getMyLocation() : null;
                if (me == null) {
                    tvQuestTempat.setText("📍 " + quest.tempatNama + " — menunggu GPS…");
                } else {
                    float[] d = new float[1];
                    Location.distanceBetween(me.getLatitude(), me.getLongitude(), quest.lat, quest.lon, d);
                    if (d[0] <= quest.radius) {
                        selesai++;
                        tvQuestTempat.setText("✅ Sudah di " + quest.tempatNama);
                    } else {
                        tvQuestTempat.setText("📍 Menuju " + quest.tempatNama + " — " + formatDist(d[0]));
                    }
                }
                tvQuestTempat.setVisibility(View.VISIBLE);
            } else {
                tvQuestTempat.setVisibility(View.GONE);
            }

            // 2) langkah (sensor langkah)
            if (quest.targetLangkah > 0) {
                total++;
                int s = questSteps();
                boolean ok = s >= quest.targetLangkah;
                if (ok) selesai++;
                tvQuestLangkah.setText((ok ? "✅ " : "👣 ") + String.format(ID, "%,d / %,d langkah",
                        Math.min(s, quest.targetLangkah), quest.targetLangkah));
                tvQuestLangkah.setVisibility(View.VISIBLE);
            } else {
                tvQuestLangkah.setVisibility(View.GONE);
            }

            // 3) arah (kompas): tahan menghadap arah target ±20° selama 2,5 detik
            if (quest.arah >= 0) {
                total++;
                String label = quest.arahLabel != null && !quest.arahLabel.isEmpty()
                        ? quest.arahLabel : SensorActivity.namaArah(quest.arah);
                float az = hub.getAzimuth();
                if (!arahOk && !Float.isNaN(az)) {
                    float beda = ((quest.arah - az + 540) % 360) - 180;
                    long now = System.currentTimeMillis();
                    if (Math.abs(beda) <= 20) {
                        if (arahHoldStart == 0) arahHoldStart = now;
                        if (now - arahHoldStart >= 2500) arahOk = true;
                        tvQuestArah.setText("🧭 " + label + " — tahan posisi… "
                                + Math.max(0, (2500 - (now - arahHoldStart)) / 1000 + 1) + " dtk");
                    } else {
                        arahHoldStart = 0;
                        tvQuestArah.setText("🧭 Hadap " + label + " — putar " + (beda > 0 ? "kanan " : "kiri ")
                                + Math.round(Math.abs(beda)) + "°");
                    }
                } else if (!arahOk) {
                    tvQuestArah.setText("🧭 " + label + " — kompas tidak tersedia");
                }
                if (arahOk) {
                    selesai++;
                    tvQuestArah.setText("✅ Sudah menghadap " + label);
                }
                tvQuestArah.setVisibility(View.VISIBLE);
            } else {
                tvQuestArah.setVisibility(View.GONE);
            }

            boolean ready = total > 0 && selesai == total;
            pbQuest.setProgress(total == 0 ? 0 : selesai * 100 / total);
            if (ready && !questReady) { // baru saja siap -> getar sebagai tanda
                android.os.Vibrator vib = (android.os.Vibrator) getSystemService(VIBRATOR_SERVICE);
                if (vib != null) vib.vibrate(android.os.VibrationEffect.createWaveform(new long[]{0, 120, 80, 120}, -1));
                speak("Semua syarat quest terpenuhi. Goyang HP untuk klaim.");
            }
            questReady = ready;
            tvQuestKlaim.setText(ready ? "📳 Semua beres! Goyang HP (atau ketuk kartu ini) untuk klaim"
                    : "Syarat terpenuhi " + selesai + "/" + total + " • ketuk untuk detail");
            tvQuestKlaim.setTextColor(ready ? 0xFF00FF9F
                    : com.google.android.material.color.MaterialColors.getColor(tvQuestKlaim,
                    com.google.android.material.R.attr.colorOnSurfaceVariant));

            long now = System.currentTimeMillis();
            if (now - lastQuestSave > 15000) { // simpan progres langkah berkala
                lastQuestSave = now;
                saveQuestProgress();
            }
            ui.postDelayed(this, 1000);
        }
    };

    private String questMissing() {
        StringBuilder sb = new StringBuilder();
        if (quest.punyaTempat && tvQuestTempat.getText().toString().startsWith("📍")) sb.append("belum tiba, ");
        if (quest.targetLangkah > 0 && questSteps() < quest.targetLangkah) {
            sb.append("kurang ").append(quest.targetLangkah - questSteps()).append(" langkah, ");
        }
        if (quest.arah >= 0 && !arahOk) sb.append("belum menghadap arah target, ");
        String s = sb.toString();
        return s.isEmpty() ? "tunggu sebentar" : s.substring(0, s.length() - 2);
    }

    private void onQuestCardClick() {
        if (quest == null) return;
        if (questReady) {
            claimQuest();
            return;
        }
        MaterialAlertDialogBuilder b = new MaterialAlertDialogBuilder(this)
                .setTitle(quest.emojiTingkat() + " " + quest.judul)
                .setMessage(quest.deskripsi + "\n\nYang kurang: " + questMissing())
                .setPositiveButton("Lanjut", null)
                .setNeutralButton("Buka Side Quest", (d, w) -> openScreen(QuestActivity.class, false));
        if (quest.punyaTempat) {
            b.setNegativeButton("Rute ke lokasi", (d, w) -> {
                Place p = new Place();
                p.pt = new GeoPoint(quest.lat, quest.lon);
                p.name = quest.tempatNama;
                p.address = quest.tempatAlamat != null ? quest.tempatAlamat : "";
                setDestination(p);
            });
        }
        b.show();
    }

    /** Klaim quest: simpan ke SQLite, tambah XP & streak, pesan selamat dari AI, bisa dibagikan. */
    private void claimQuest() {
        Quest q = quest;
        if (q == null) return;
        q.langkah = questSteps();
        q.status = Quest.SELESAI;
        q.selesai = System.currentTimeMillis();
        db.updateQuest(q);
        quest = null;
        questReady = false;
        ui.removeCallbacks(questTick);
        cardQuest.setVisibility(View.GONE);
        if (navigating) stopNavigation();

        int[] hasil = Prefs.tambahXp(this, q.xp);
        android.os.Vibrator vib = (android.os.Vibrator) getSystemService(VIBRATOR_SERVICE);
        if (vib != null) vib.vibrate(android.os.VibrationEffect.createWaveform(new long[]{0, 80, 60, 80, 60, 200}, -1));
        speak("Quest selesai! Kamu dapat " + q.xp + " XP");

        String info = "+" + q.xp + " XP  •  total " + hasil[0] + " XP  •  🔥 streak " + hasil[1] + " hari"
                + (hasil[2] == 1 ? "\n\n⬆ NAIK LEVEL! Sekarang Level " + Prefs.level(hasil[0]) + " — "
                + Prefs.gelar(Prefs.level(hasil[0])) : "");
        androidx.appcompat.app.AlertDialog dlg = new MaterialAlertDialogBuilder(this)
                .setTitle("🎉 Quest selesai!")
                .setMessage(q.judul + "\n" + info + "\n\n✨ …")
                .setPositiveButton("Quest berikutnya", (d, w) -> openScreen(QuestActivity.class, false))
                .setNeutralButton("Pamerkan", (d, w) -> QuestActivity.bagikan(this, q))
                .setNegativeButton("Tutup", null)
                .show();

        io.execute(() -> {
            String ucapan = QuestGenerator.ucapanSelesai(q, hasil[1]);
            q.catatan = ucapan;
            db.updateQuest(q);
            ui.post(() -> {
                if (dlg.isShowing()) dlg.setMessage(q.judul + "\n" + info + "\n\n✨ " + ucapan);
            });
        });
    }

    // ---------------------------------------------------------------- rekam jalan

    /** Tombol rekam: mulai merekam, atau (bila sudah merekam) tampilkan posisi & jejak. */
    private void onRekamClick() {
        if (RekamService.isRecording()) {
            GeoPoint me = myLoc != null ? myLoc.getMyLocation() : null;
            if (me != null) map.getController().animateTo(me, 17.0, 600L);
            return;
        }
        if (!hasLocationPermission()) {
            toast("Izinkan akses lokasi dulu untuk merekam jalan");
            ensurePermission();
            return;
        }
        if (!gpsPanel.gpsEnabled()) {
            toast("GPS mati. Nyalakan lokasi di pengaturan HP untuk merekam");
            return;
        }
        // izin pendukung ditanyakan sekali; ditolak pun rekaman tetap jalan
        List<String> perms = new ArrayList<>();
        if (android.os.Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this,
                Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && !prefs.getBoolean("izin_notif_ditanya", false)) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (hub.stepSensorExists() && ContextCompat.checkSelfPermission(this,
                Manifest.permission.ACTIVITY_RECOGNITION) != PackageManager.PERMISSION_GRANTED
                && !prefs.getBoolean("izin_langkah_rekam_ditanya", false)) {
            perms.add(Manifest.permission.ACTIVITY_RECOGNITION);
        }
        if (perms.isEmpty()) {
            startRekam();
            return;
        }
        prefs.edit().putBoolean("izin_notif_ditanya", true).putBoolean("izin_langkah_rekam_ditanya", true).apply();
        rekamPermLauncher.launch(perms.toArray(new String[0]));
    }

    private void startRekam() {
        if (RekamService.isRecording() || !hasLocationPermission()) return;
        RekamService.mulai(this);
        GeoPoint me = myLoc != null ? myLoc.getMyLocation() : null;
        if (me != null && !navigating) map.getController().animateTo(me, 17.0, 600L);
        toast("Rekaman dimulai. Tetap jalan walau layar mati");
        ui.removeCallbacks(rekamTick);
        ui.postDelayed(rekamTick, 300);
    }

    private final Runnable rekamTick = new Runnable() {
        @Override
        public void run() {
            updateRekam();
            ui.postDelayed(this, 1000);
        }
    };

    /** Perbarui kartu statistik & jejak di peta dari RekamService (tiap detik saat layar terlihat). */
    private void updateRekam() {
        RekamService r = RekamService.get();
        boolean on = r != null;
        if (on != rekamShown) {
            rekamShown = on;
            renderState();
        }
        if (!on) {
            if (rekamLine != null) {
                map.getOverlays().remove(rekamLine);
                rekamLine = null;
                rekamLineId = -1;
                map.invalidate();
            }
            return;
        }
        long dur = r.getDurasi();
        tvRekamWaktu.setText(Aktivitas.formatWaktu(dur));
        tvRekamJarak.setText(Aktivitas.formatKm(r.getJarak()));
        tvRekamPace.setText(Aktivitas.formatPace(r.getPaceSekarang()));
        tvRekamLangkah.setText(String.format(ID, "%,d", r.getLangkah()));
        int spm = dur < 10 ? 0 : Math.round(r.getLangkah() * 60f / dur);
        tvRekamKadens.setText(spm > 0 ? String.valueOf(spm) : "–");

        List<Aktivitas.Titik> pts = r.getTitik();
        int color;
        if (r.isPaused()) {
            tvRekamStatus.setText(R.string.rekam_status_jeda);
            color = R.color.neon_yellow;
            vRekamDot.setAlpha(1f);
        } else if (pts.isEmpty()) {
            tvRekamStatus.setText(R.string.rekam_status_gps);
            color = R.color.neon_yellow;
            rekamBlink = !rekamBlink;
            vRekamDot.setAlpha(rekamBlink ? 1f : 0.3f);
        } else {
            tvRekamStatus.setText(R.string.rekam_status_on);
            color = R.color.neon_green;
            rekamBlink = !rekamBlink;
            vRekamDot.setAlpha(rekamBlink ? 1f : 0.3f);
        }
        int c = ContextCompat.getColor(this, color);
        tvRekamStatus.setTextColor(c);
        vRekamDot.setBackgroundTintList(android.content.res.ColorStateList.valueOf(c));
        btnRekamJeda.setText(r.isPaused() ? R.string.rekam_lanjut : R.string.rekam_jeda);
        btnRekamJeda.setIconResource(r.isPaused() ? R.drawable.ic_play : R.drawable.ic_pause);

        // jejak di peta: hanya titik baru yang ditambahkan
        if (rekamLine == null || rekamLineId != r.getAktivitasId()) {
            if (rekamLine != null) map.getOverlays().remove(rekamLine);
            rekamLine = makeLine(new ArrayList<>(), R.color.neon_green, 5);
            rekamLineId = r.getAktivitasId();
            rekamDrawn = 0;
            int idx = myLoc != null ? map.getOverlays().indexOf(myLoc) : -1;
            if (idx >= 0) map.getOverlays().add(idx, rekamLine);
            else map.getOverlays().add(rekamLine);
        }
        if (pts.size() < rekamDrawn) { // titik awal yang salah dibuang service: gambar ulang
            rekamLine.setPoints(new ArrayList<>());
            rekamDrawn = 0;
        }
        if (pts.size() > rekamDrawn) {
            for (int i = rekamDrawn; i < pts.size(); i++) {
                rekamLine.addPoint(new GeoPoint(pts.get(i).lat, pts.get(i).lon));
            }
            rekamDrawn = pts.size();
            map.invalidate();
        }
    }

    private void onRekamSelesai() {
        RekamService r = RekamService.get();
        if (r == null) return;
        boolean pendek = r.getJarak() < 50;
        String info = String.format(ID, "%s km · %s · %,d langkah", Aktivitas.formatKm(r.getJarak()),
                Aktivitas.formatWaktu(r.getDurasi()), r.getLangkah());
        new MaterialAlertDialogBuilder(this)
                .setTitle("Selesai merekam?")
                .setMessage(info + (pendek ? "\n\nRekaman ini masih sangat pendek (kurang dari 50 m)." : ""))
                .setNegativeButton("Lanjut rekam", null)
                .setNeutralButton("Buang", (d, w) -> new MaterialAlertDialogBuilder(this)
                        .setTitle("Buang rekaman ini?")
                        .setMessage("Jejak, jarak, dan langkah rekaman ini akan dihapus dan tidak bisa dikembalikan.")
                        .setNegativeButton("Batal", null)
                        .setPositiveButton("Buang", (d2, w2) -> {
                            RekamService rr = RekamService.get();
                            if (rr != null) rr.selesai(false);
                            updateRekam();
                            toast("Rekaman dibuang");
                        })
                        .show())
                .setPositiveButton("Simpan", (d, w) -> {
                    RekamService rr = RekamService.get();
                    long id = rr != null ? rr.selesai(true) : -1;
                    updateRekam();
                    if (id > 0) {
                        Intent i = new Intent(this, AktivitasActivity.class);
                        i.putExtra(Extras.AKTIVITAS_ID, id);
                        i.putExtra(AktivitasActivity.EXTRA_BARU, true);
                        startActivity(i);
                    }
                })
                .show();
    }

    // ---------------------------------------------------------------- menu utama & layar lain

    /** Buka Activity lain dengan explicit intent; posisi GPS dititipkan lewat putExtra (P03). */
    private void openScreen(Class<?> cls, boolean withDestination) {
        Intent i = new Intent(this, cls);
        GeoPoint me = myLoc != null ? myLoc.getMyLocation() : null;
        if (me != null) {
            i.putExtra(Extras.MY_LAT, me.getLatitude());
            i.putExtra(Extras.MY_LON, me.getLongitude());
        }
        if (withDestination && destination != null) {
            i.putExtra(Extras.TUJUAN_LAT, destination.getLatitude());
            i.putExtra(Extras.TUJUAN_LON, destination.getLongitude());
            i.putExtra(Extras.TUJUAN_NAMA, tvDestName.getText().toString());
        }
        startActivity(i);
    }

    /**
     * Dialog "Pergi ke koordinat" (materi P7): isi lat/lng/zoom atau cari alamat dengan Geocoder,
     * lalu peta pindah (gotoPeta) dan jarak dari posisi GPS dihitung dengan Location.distanceTo (hitungJarak).
     */
    private void showKoordinatDialog() {
        View v = getLayoutInflater().inflate(R.layout.dialog_koordinat, null);
        com.google.android.material.textfield.TextInputLayout tilDaerah = v.findViewById(R.id.tilDaerah);
        EditText etDaerah = v.findViewById(R.id.etDaerah);
        EditText etLat = v.findViewById(R.id.etLat);
        EditText etLng = v.findViewById(R.id.etLng);
        EditText etZoom = v.findViewById(R.id.etZoom);

        org.osmdroid.api.IGeoPoint c = map.getMapCenter();
        etLat.setText(String.format(Locale.US, "%.6f", c.getLatitude()));
        etLng.setText(String.format(Locale.US, "%.6f", c.getLongitude()));
        etZoom.setText(String.format(Locale.US, "%.0f", map.getZoomLevelDouble()));
        etDaerah.setText(prefs.getString(Prefs.PENCARIAN_TERAKHIR, "")); // diingat dengan SharedPreferences

        Runnable cari = () -> {
            String q = etDaerah.getText().toString().trim();
            if (q.isEmpty()) return;
            prefs.edit().putString(Prefs.PENCARIAN_TERAKHIR, q).apply();
            tilDaerah.setError(null);
            tilDaerah.setHelperText("Mencari dengan Geocoder…");
            io.execute(() -> {
                android.location.Address a = TempatDialog.geocode(this, q);
                ui.post(() -> {
                    if (a == null) {
                        tilDaerah.setHelperText(null);
                        tilDaerah.setError("Tidak ditemukan");
                        return;
                    }
                    etLat.setText(String.format(Locale.US, "%.6f", a.getLatitude()));
                    etLng.setText(String.format(Locale.US, "%.6f", a.getLongitude()));
                    tilDaerah.setHelperText("Ketemu: " + (a.getMaxAddressLineIndex() >= 0 ? a.getAddressLine(0) : q));
                });
            });
        };
        tilDaerah.setEndIconOnClickListener(x -> cari.run());
        etDaerah.setOnEditorActionListener((tv, actionId, e) -> {
            cari.run();
            return true;
        });

        androidx.appcompat.app.AlertDialog dlg = new MaterialAlertDialogBuilder(this)
                .setTitle("Pergi ke koordinat")
                .setIcon(R.drawable.ic_pin_drop)
                .setView(v)
                .setPositiveButton("Pergi", null)
                .setNegativeButton("Batal", null)
                .show();
        dlg.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(x -> {
            double lat, lng;
            float zoom;
            try {
                lat = Double.parseDouble(etLat.getText().toString().trim());
                lng = Double.parseDouble(etLng.getText().toString().trim());
                zoom = Float.parseFloat(etZoom.getText().toString().trim());
            } catch (NumberFormatException e) {
                etLat.setError("Isi angka yang valid");
                return;
            }
            if (lat < -90 || lat > 90 || lng < -180 || lng > 180) {
                etLat.setError("Di luar jangkauan");
                return;
            }
            String label = tilDaerah.getHelperText() != null && tilDaerah.getHelperText().toString().startsWith("Ketemu")
                    ? etDaerah.getText().toString().trim() : null;
            dlg.dismiss();
            gotoPeta(lat, lng, Math.max(3f, Math.min(20f, zoom)), label);
        });
    }

    /** Pindahkan peta ke koordinat + pasang marker tujuan (setara gotoPeta di materi P7). */
    private void gotoPeta(double lat, double lng, float zoom, String label) {
        Place p = new Place();
        p.pt = new GeoPoint(lat, lng);
        p.name = label != null && !label.isEmpty() ? label : String.format(Locale.US, "Titik %.4f, %.4f", lat, lng);
        p.address = String.format(Locale.US, "%.6f, %.6f", lat, lng);
        setDestination(p);
        map.getController().setZoom((double) zoom);
        map.getController().setCenter(p.pt);
        if (label == null) reverseGeocode(p.pt);
        hitungJarak(lat, lng);
    }

    /** Jarak garis lurus dari posisi GPS ke titik tujuan dengan Location.distanceTo (materi P7). */
    private void hitungJarak(double latTujuan, double lngTujuan) {
        GeoPoint me = myLoc != null ? myLoc.getMyLocation() : null;
        if (me == null) {
            toast("Pindah ke " + String.format(Locale.US, "%.5f, %.5f", latTujuan, lngTujuan));
            return;
        }
        Location asal = new Location("asal");
        asal.setLatitude(me.getLatitude());
        asal.setLongitude(me.getLongitude());
        Location tujuan = new Location("tujuan");
        tujuan.setLatitude(latTujuan);
        tujuan.setLongitude(lngTujuan);
        float jarak = asal.distanceTo(tujuan);
        Toast.makeText(this, "Jarak garis lurus dari lokasimu: " + TempatAdapter.formatJarak(jarak),
                Toast.LENGTH_LONG).show();
    }

    // ---------------------------------------------------------------- AI & suara

    /** Buka pengenal suara bawaan Android (bahasa Indonesia). */
    private void requestSpeech(AiChatSheet.SpeechCallback cb) {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID");
        i.putExtra(RecognizerIntent.EXTRA_PROMPT, "Sebutkan tujuan atau pertanyaanmu");
        speechCb = cb;
        try {
            speechLauncher.launch(i);
        } catch (ActivityNotFoundException e) {
            speechCb = null;
            toast("Pengenalan suara tidak tersedia di perangkat ini");
        }
    }

    /** Perbarui alamat perkiraan posisi GPS (dipakai AI sebagai konteks), maksimal tiap 200 m. */
    /** Strip status HUD: kualitas GPS (titik warna + akurasi) dan nama area, diperbarui tiap 2 detik. */
    private final Runnable stripTick = new Runnable() {
        @Override
        public void run() {
            updateStrip();
            ui.postDelayed(this, 2000);
        }
    };

    private void updateStrip() {
        String gps;
        int color;
        Location fix = myLoc != null ? myLoc.getLastFix() : null;
        if (!hasLocationPermission()) {
            gps = "GPS · IZIN";
            color = R.color.neon_red;
        } else if (!gpsPanel.gpsEnabled()) {
            gps = "GPS MATI";
            color = R.color.neon_red;
        } else if (fix == null || !fix.hasAccuracy()) {
            gps = getString(R.string.strip_gps_wait);
            color = R.color.neon_yellow;
        } else {
            gps = String.format(Locale.US, "GPS ±%dM", Math.round(fix.getAccuracy()));
            color = fix.getAccuracy() <= 25 ? R.color.neon_green : R.color.neon_yellow;
        }
        tvStripGps.setText(gps);
        vStripDot.setBackgroundTintList(android.content.res.ColorStateList.valueOf(ContextCompat.getColor(this, color)));
        findViewById(R.id.btnStripGps).setContentDescription(gps + ". " + getString(R.string.cd_gps_info));
        if (fix != null) refreshMyAddress();
        tvStripPlace.setText(myArea != null ? myArea : getString(R.string.strip_place_wait));
    }

    /** Nama area singkat dari alamat Nominatim, mis. "Genteng, Surabaya". */
    private static String areaName(JSONObject a) {
        if (a == null) return null;
        String kecil = "", besar = "";
        for (String k : new String[]{"suburb", "village", "neighbourhood", "quarter", "city_district"}) {
            if (!a.optString(k).isEmpty()) {
                kecil = a.optString(k);
                break;
            }
        }
        for (String k : new String[]{"city", "town", "municipality", "county", "state"}) {
            if (!a.optString(k).isEmpty()) {
                besar = a.optString(k).replaceFirst("^(Kota|Kabupaten) ", "");
                break;
            }
        }
        if (kecil.isEmpty() && besar.isEmpty()) return null;
        return kecil.isEmpty() ? besar : besar.isEmpty() ? kecil : kecil + ", " + besar;
    }

    private void refreshMyAddress() {
        GeoPoint me = myLoc != null ? myLoc.getMyLocation() : null;
        if (me == null) return;
        if (myAddressAt != null && myAddressAt.distanceToAsDouble(me) < 200) return;
        myAddressAt = me;
        io.execute(() -> {
            try {
                String url = String.format(Locale.US,
                        "https://nominatim.openstreetmap.org/reverse?format=jsonv2&accept-language=id&zoom=17&lat=%.6f&lon=%.6f",
                        me.getLatitude(), me.getLongitude());
                JSONObject o = new JSONObject(Net.get(url));
                String addr = o.optString("display_name", "");
                String area = areaName(o.optJSONObject("address"));
                ui.post(() -> {
                    if (!addr.isEmpty()) myAddress = addr;
                    if (area != null) {
                        myArea = area;
                        tvStripPlace.setText(area);
                    }
                });
            } catch (Exception ignored) {
                ui.post(() -> myAddressAt = null); // coba lagi lain kali
            }
        });
    }

    private String modeLabel() {
        switch (profile) {
            case "routed-bike": return "sepeda";
            case "routed-foot": return "jalan kaki";
            default: return "mobil";
        }
    }

    /** Ringkasan kondisi aplikasi (GPS, tujuan, rute) sebagai konteks untuk chat AI. */
    private String buildAiContext() {
        StringBuilder sb = new StringBuilder();
        sb.append("Waktu lokal: ")
                .append(new SimpleDateFormat("EEEE, d MMMM yyyy HH.mm", ID).format(new Date())).append('\n');

        Location f = myLoc != null ? myLoc.getLastFix() : null;
        if (f == null) {
            sb.append("Lokasi GPS: belum ada (GPS ").append(gpsPanel.gpsEnabled() ? "aktif, mencari sinyal" : "mati")
                    .append(")\n");
        } else {
            sb.append(String.format(Locale.US, "Lokasi GPS: %.6f, %.6f", f.getLatitude(), f.getLongitude()));
            if (f.hasAccuracy()) sb.append(String.format(Locale.US, ", akurasi ±%.0f m", f.getAccuracy()));
            if (f.hasSpeed()) sb.append(String.format(Locale.US, ", kecepatan %.0f km/j", f.getSpeed() * 3.6));
            if (f.hasAltitude()) sb.append(String.format(Locale.US, ", ketinggian %.0f m", f.getAltitude()));
            if (f.hasBearing() && f.getSpeed() > 0.5f) sb.append(", arah ").append(GpsPanel.compass(f.getBearing()));
            sb.append(", satelit ").append(gpsPanel.satellitesUsed()).append('/').append(gpsPanel.satellitesVisible())
                    .append(", sumber ").append(f.getProvider())
                    .append(" (").append(GpsPanel.quality(f)).append(")\n");
        }
        if (myAddress != null) sb.append("Alamat perkiraan: ").append(myAddress).append('\n');

        if (destination == null) {
            sb.append("Tujuan: belum dipilih\n");
        } else {
            sb.append("Tujuan: ").append(tvDestName.getText());
            if (tvDestAddr.getText().length() > 0) sb.append(" — ").append(tvDestAddr.getText());
            sb.append('\n');
            if (!routePts.isEmpty()) {
                sb.append("Rute (").append(modeLabel()).append("): ").append(formatDist(routeDist))
                        .append(", ").append(formatDur(routeDur)).append('\n');
            }
            if (navigating) {
                sb.append("Status: sedang navigasi. Sisa ").append(formatDist(remainDist)).append(", ")
                        .append(formatDur(remainDur)).append(", perkiraan tiba ").append(clockIn(remainDur)).append('\n');
                if (stepIdx < steps.size()) sb.append("Petunjuk berikutnya: ").append(steps.get(stepIdx).text).append('\n');
            } else {
                sb.append("Status: pratinjau rute, navigasi belum dimulai\n");
            }
        }

        // data sensor & profil
        String nama = prefs.getString(Prefs.NAMA, "");
        if (!nama.isEmpty()) sb.append("Nama pengguna: ").append(nama).append('\n');
        if (!Float.isNaN(hub.getAzimuth())) {
            sb.append(String.format(Locale.US, "Kompas: HP menghadap %.0f° (%s)\n",
                    hub.getAzimuth(), SensorActivity.namaArah(hub.getAzimuth())));
        }
        if (trip != null) sb.append("Langkah perjalanan ini: ").append(tripSteps()).append('\n');
        RekamService rek = RekamService.get();
        if (rek != null) {
            sb.append("Sedang rekam jalan").append(rek.isPaused() ? " (dijeda)" : "").append(": ")
                    .append(Aktivitas.formatKm(rek.getJarak())).append(" km, ")
                    .append(Aktivitas.formatWaktu(rek.getDurasi())).append(", ")
                    .append(rek.getLangkah()).append(" langkah, pace ")
                    .append(Aktivitas.formatPace(rek.getPaceSekarang())).append(" /km\n");
        }
        int xp = prefs.getInt(Prefs.XP, 0);
        sb.append("Gamifikasi: level ").append(Prefs.level(xp)).append(" (").append(Prefs.gelar(Prefs.level(xp)))
                .append("), ").append(xp).append(" XP, streak ").append(Prefs.streakAktif(this)).append(" hari\n");
        if (quest != null) {
            sb.append("Side quest aktif: ").append(quest.judul).append(" — ").append(quest.deskripsi)
                    .append(" | syarat: ").append(quest.ringkasSyarat())
                    .append(" | progres langkah ").append(questSteps())
                    .append(questReady ? " | SIAP DIKLAIM (goyang HP)" : " | belum lengkap: " + questMissing())
                    .append('\n');
        }

        // tempat favorit dari SQLite (maks 15, dengan jarak dari GPS)
        List<Tempat> fav = db.getAllTempat(null);
        if (!fav.isEmpty()) {
            Location asal = myLoc != null ? myLoc.getLastFix() : null;
            sb.append("Tempat favorit pengguna:\n");
            for (int i = 0; i < Math.min(15, fav.size()); i++) {
                Tempat t = fav.get(i);
                float j = TempatAdapter.jarakKe(asal, t);
                sb.append("- ").append(t.nama).append(" (").append(t.kategori).append(')');
                if (j >= 0) sb.append(", ").append(TempatAdapter.formatJarak(j)).append(" dari sini");
                sb.append('\n');
            }
        }
        return sb.toString();
    }

    /** Minta Gemini merangkum rute + memberi tips perjalanan. */
    private void showAiSummary() {
        if (routePts.isEmpty() || steps.isEmpty()) {
            toast("Rute belum tersedia");
            return;
        }
        StringBuilder prompt = new StringBuilder();
        prompt.append("Tujuan: ").append(tvDestName.getText()).append(" (").append(tvDestAddr.getText()).append(")\n")
                .append("Moda: ").append(modeLabel()).append('\n')
                .append("Jarak total: ").append(formatDist(routeDist)).append('\n')
                .append("Waktu tempuh: ").append(formatDur(routeDur)).append('\n')
                .append("Berangkat: ").append(clockIn(0)).append(", tiba sekitar ").append(clockIn(routeDur)).append('\n')
                .append("Hari: ").append(new SimpleDateFormat("EEEE", ID).format(new Date())).append('\n');
        if (myAddress != null) prompt.append("Lokasi awal: ").append(myAddress).append('\n');
        prompt.append("Langkah-langkah rute:\n");
        int n = Math.min(steps.size(), 30);
        for (int i = 0; i < n; i++) {
            Step s = steps.get(i);
            prompt.append(i + 1).append(". ").append(s.text);
            if (s.distance > 0) prompt.append(" (lalu ").append(formatDist(s.distance)).append(')');
            prompt.append('\n');
        }

        final String[] summary = {null};
        androidx.appcompat.app.AlertDialog dlg = new MaterialAlertDialogBuilder(this)
                .setTitle("Ringkasan perjalanan")
                .setIcon(R.drawable.ic_sparkle)
                .setMessage("Gemini sedang menyusun ringkasan…")
                .setPositiveButton("Tutup", null)
                .setNeutralButton("Bacakan", null)
                .show();
        View speakBtn = dlg.getButton(android.content.DialogInterface.BUTTON_NEUTRAL);
        speakBtn.setEnabled(false);
        speakBtn.setOnClickListener(v -> {
            if (summary[0] == null) return;
            if (muted) toast("Suara sedang dibisukan");
            else speak(summary[0].replace("•", ""));
        });

        final String p = prompt.toString();
        io.execute(() -> {
            String text;
            boolean ok = false;
            try {
                text = GeminiClient.ask(AI_SUMMARY_SYSTEM, p);
                ok = true;
            } catch (GeminiClient.AiException e) {
                text = "⚠ " + e.getMessage();
            }
            final String t = text;
            final boolean success = ok;
            ui.post(() -> {
                if (!dlg.isShowing()) return;
                dlg.setMessage(t);
                if (success) {
                    summary[0] = t;
                    speakBtn.setEnabled(true);
                }
            });
        });
    }

    // ---------------------------------------------------------------- ikon manuver

    private static int maneuverIcon(Step s) {
        switch (s.type) {
            case "arrive":
                return R.drawable.ic_flag;
            case "roundabout":
            case "rotary":
            case "roundabout turn":
            case "exit roundabout":
            case "exit rotary":
                return R.drawable.ic_roundabout;
            default:
                return "uturn".equals(s.modifier) ? R.drawable.ic_uturn : R.drawable.ic_arrow_up;
        }
    }

    private static boolean usesMirror(Step s) {
        return maneuverIcon(s) == R.drawable.ic_uturn;
    }

    private static boolean isRightTurn(Step s) {
        return s.modifier != null && s.modifier.contains("right");
    }

    /** Panah lurus diputar sesuai arah belokan. */
    private static float maneuverRotation(Step s) {
        if (maneuverIcon(s) != R.drawable.ic_arrow_up) return 0f;
        switch (s.modifier == null ? "" : s.modifier) {
            case "slight left": return -45f;
            case "left": return -90f;
            case "sharp left": return -135f;
            case "slight right": return 45f;
            case "right": return 90f;
            case "sharp right": return 135f;
            default: return 0f;
        }
    }

    // ---------------------------------------------------------------- teks & util

    private static String describe(JSONObject man, String road) {
        String type = man.optString("type");
        String mod = man.optString("modifier");
        String dir = dirId(mod);
        String t;
        switch (type) {
            case "depart":
                t = "Mulai perjalanan";
                break;
            case "arrive":
                return "Anda telah tiba di tujuan";
            case "turn":
                t = mod.equals("uturn") ? "Putar balik" : "Belok " + dir;
                break;
            case "end of road":
                t = "Belok " + dir + " di ujung jalan";
                break;
            case "fork":
                t = "Ambil percabangan " + dir;
                break;
            case "merge":
                t = "Bergabung ke jalur " + dir;
                break;
            case "on ramp":
                t = "Masuk ramp " + dir;
                break;
            case "off ramp":
                t = "Keluar lewat ramp " + dir;
                break;
            case "roundabout":
            case "rotary":
            case "roundabout turn":
                int exit = man.optInt("exit", 0);
                t = exit > 0 ? "Di bundaran, ambil jalan keluar ke-" + exit : "Masuk bundaran";
                break;
            case "exit roundabout":
            case "exit rotary":
                t = "Keluar dari bundaran";
                break;
            default:
                t = mod.equals("uturn") ? "Putar balik" : "Lurus";
        }
        t = t.trim();
        if (!road.isEmpty()) t += (type.equals("depart") ? " di " : " ke ") + road;
        return t;
    }

    private static String dirId(String mod) {
        switch (mod) {
            case "left": return "kiri";
            case "right": return "kanan";
            case "slight left": return "serong kiri";
            case "slight right": return "serong kanan";
            case "sharp left": return "tajam ke kiri";
            case "sharp right": return "tajam ke kanan";
            case "straight": return "lurus";
            default: return "";
        }
    }

    private static String formatDist(double m) {
        if (m < 1000) return Math.round(m / 10.0) * 10 + " m";
        return String.format(ID, "%.1f km", m / 1000.0);
    }

    private static String spokenDist(double m) {
        return (Math.round(m / 50.0) * 50) + " meter";
    }

    private static String formatDur(double sec) {
        long min = Math.max(1, Math.round(sec / 60.0));
        if (min < 60) return min + " mnt";
        return (min / 60) + " j " + (min % 60) + " mnt";
    }

    private static String clockIn(double sec) {
        return new SimpleDateFormat("HH.mm", ID).format(new Date(System.currentTimeMillis() + (long) (sec * 1000)));
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void speak(String text) {
        if (!muted && ttsReady && tts != null) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "nav");
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
