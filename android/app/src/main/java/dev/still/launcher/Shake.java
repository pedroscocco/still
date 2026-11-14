package dev.still.launcher;

import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

/** Three firm jolts within 0.9 s. Walking and pocket movement stay well below 2.2 g. */
final class Shake implements SensorEventListener {
    private static final float JOLT_G = 2.2f; private static final long WITHIN_MS = 900, COOLDOWN_MS = 3000; private static final int JOLTS = 3;
    private final SensorManager sensors; private final Runnable onShake;
    private final long[] jolts = new long[JOLTS]; private int count; private long last;
    Shake(SensorManager sensors, Runnable onShake) { this.sensors = sensors; this.onShake = onShake; }
    void start() { Sensor sensor = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER); if (sensor != null) sensors.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI); }
    void stop() { sensors.unregisterListener(this); count = 0; }
    @Override public void onSensorChanged(SensorEvent event) {
        float x = event.values[0], y = event.values[1], z = event.values[2];
        if (Math.sqrt(x * x + y * y + z * z) / SensorManager.GRAVITY_EARTH < JOLT_G) return;
        long now = System.currentTimeMillis();
        if (count > 0 && now - jolts[count - 1] < 120) return; // One jolt spans several samples.
        int kept = 0; for (int i = 0; i < count; i++) if (now - jolts[i] < WITHIN_MS) jolts[kept++] = jolts[i];
        count = kept; if (count < JOLTS) jolts[count++] = now;
        if (count >= JOLTS && now - last > COOLDOWN_MS) { last = now; count = 0; onShake.run(); }
    }
    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}
}
