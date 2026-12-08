package com.example.navimaps;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

import androidx.core.content.ContextCompat;

/**
 * Pengelola 3 sensor perangkat ARAHIN lewat SensorManager:
 *  1. KOMPAS  : magnetometer + akselerometer -> arah hadap HP (azimuth 0-360°, 0 = utara)
 *  2. LANGKAH : step detector (tiap event = 1 langkah); jika tidak ada, deteksi puncak akselerometer
 *  3. GOYANG  : akselerometer -> guncangan kuat 2x dalam waktu singkat = "shake"
 *
 * Daftarkan di onResume() dengan start(), lepaskan di onPause() dengan stop() (hemat baterai, materi lifecycle P03).
 */
public class SensorHub implements SensorEventListener {

    public interface Listener {
        /** Arah hadap HP dalam derajat (0 = utara, 90 = timur). */
        default void onHeading(float azimuth) {}

        /** Total langkah sejak resetSteps(). */
        default void onStep(int totalSteps) {}

        /** HP digoyang. */
        default void onShake() {}

        /** Nilai mentah untuk layar dasbor sensor. */
        default void onRaw(float[] accel, float[] magnet, float accelMagnitude) {}
    }

    private final Context ctx;
    private final SensorManager sm;
    private final Sensor accel, magnet, stepDetector;
    private Listener listener;
    private boolean running;

    // kompas
    private final float[] gravity = new float[3];
    private final float[] geomag = new float[3];
    private boolean hasG, hasM;
    private float azimuthSmooth = Float.NaN;
    private long lastHeadingAt;

    // langkah
    private int steps;
    private boolean usingAccelSteps;
    private boolean aboveStepThreshold;
    private long lastStepAt;

    // goyang
    private long lastShakePeakAt, lastShakeAt;
    private int shakePeaks;

    public SensorHub(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        sm = (SensorManager) ctx.getSystemService(Context.SENSOR_SERVICE);
        accel = sm != null ? sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) : null;
        magnet = sm != null ? sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD) : null;
        stepDetector = sm != null ? sm.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR) : null;
    }

    public boolean hasCompass() {
        return accel != null && magnet != null;
    }

    public boolean hasAccelerometer() {
        return accel != null;
    }

    /** true jika step detector perangkat keras tersedia DAN izin aktivitas fisik diberikan. */
    public boolean hasHardwareStepSensor() {
        return stepDetector != null && ContextCompat.checkSelfPermission(ctx,
                Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED;
    }

    public boolean stepSensorExists() {
        return stepDetector != null;
    }

    public String stepSource() {
        return usingAccelSteps ? "akselerometer" : "step detector";
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public void start() {
        if (running || sm == null) return;
        running = true;
        if (accel != null) sm.registerListener(this, accel, SensorManager.SENSOR_DELAY_GAME);
        if (magnet != null) sm.registerListener(this, magnet, SensorManager.SENSOR_DELAY_UI);
        usingAccelSteps = !hasHardwareStepSensor();
        if (!usingAccelSteps) sm.registerListener(this, stepDetector, SensorManager.SENSOR_DELAY_NORMAL);
    }

    public void stop() {
        if (!running || sm == null) return;
        running = false;
        sm.unregisterListener(this);
        hasG = hasM = false;
    }

    public boolean isRunning() {
        return running;
    }

    public void resetSteps() {
        steps = 0;
    }

    public int getSteps() {
        return steps;
    }

    public float getAzimuth() {
        return azimuthSmooth;
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        int type = e.sensor.getType();
        if (type == Sensor.TYPE_ACCELEROMETER) {
            // low-pass filter untuk kompas
            final float a = 0.85f;
            for (int i = 0; i < 3; i++) gravity[i] = hasG ? a * gravity[i] + (1 - a) * e.values[i] : e.values[i];
            hasG = true;

            float mag = (float) Math.sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1]
                    + e.values[2] * e.values[2]);
            detectShake(mag);
            if (usingAccelSteps) detectStepFromAccel(mag);
            if (listener != null) listener.onRaw(e.values.clone(), geomag.clone(), mag);
            updateHeading();
        } else if (type == Sensor.TYPE_MAGNETIC_FIELD) {
            final float a = 0.8f;
            for (int i = 0; i < 3; i++) geomag[i] = hasM ? a * geomag[i] + (1 - a) * e.values[i] : e.values[i];
            hasM = true;
            updateHeading();
        } else if (type == Sensor.TYPE_STEP_DETECTOR) {
            steps++;
            if (listener != null) listener.onStep(steps);
        }
    }

    private void updateHeading() {
        if (!hasG || !hasM) return;
        long now = System.currentTimeMillis();
        if (now - lastHeadingAt < 60) return; // batasi ~16x per detik
        lastHeadingAt = now;

        float[] r = new float[9];
        if (!SensorManager.getRotationMatrix(r, null, gravity, geomag)) return;
        float[] o = new float[3];
        SensorManager.getOrientation(r, o);
        float az = (float) ((Math.toDegrees(o[0]) + 360) % 360);

        // haluskan sudut dengan memperhatikan lompatan 359° -> 0°
        if (Float.isNaN(azimuthSmooth)) {
            azimuthSmooth = az;
        } else {
            float diff = ((az - azimuthSmooth + 540) % 360) - 180;
            azimuthSmooth = (azimuthSmooth + diff * 0.25f + 360) % 360;
        }
        if (listener != null) listener.onHeading(azimuthSmooth);
    }

    /** Guncangan: 2 puncak > ~2.6 g dalam 600 ms, jeda minimal 1.5 detik antar shake. */
    private void detectShake(float mag) {
        long now = System.currentTimeMillis();
        if (mag / SensorManager.GRAVITY_EARTH < 2.6f) return;
        if (now - lastShakePeakAt > 600) shakePeaks = 0;
        if (now - lastShakePeakAt < 120) return; // puncak yang sama
        lastShakePeakAt = now;
        shakePeaks++;
        if (shakePeaks >= 2 && now - lastShakeAt > 1500) {
            shakePeaks = 0;
            lastShakeAt = now;
            if (listener != null) listener.onShake();
        }
    }

    /** Cadangan penghitung langkah: puncak magnitudo akselerometer (ambang naik ~11.8 m/s²). */
    private void detectStepFromAccel(float mag) {
        long now = System.currentTimeMillis();
        if (!aboveStepThreshold && mag > 11.8f && now - lastStepAt > 300) {
            aboveStepThreshold = true;
            lastStepAt = now;
            if (mag < 25f) { // abaikan guncangan keras (shake), bukan langkah
                steps++;
                if (listener != null) listener.onStep(steps);
            }
        } else if (aboveStepThreshold && mag < 10.2f) {
            aboveStepThreshold = false;
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }

    /** Arah mata angin singkat dari derajat. */
    public static String arah(float deg) {
        String[] d = {"U", "TL", "T", "Tg", "S", "BD", "B", "BL"};
        return d[Math.round(((deg % 360) + 360) % 360 / 45f) % 8];
    }
}
