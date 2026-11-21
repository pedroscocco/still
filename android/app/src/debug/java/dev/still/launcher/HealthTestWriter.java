package dev.still.launcher;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.health.connect.HealthConnectException;
import android.health.connect.HealthConnectManager;
import android.health.connect.InsertRecordsResponse;
import android.health.connect.datatypes.ExerciseSessionRecord;
import android.health.connect.datatypes.ExerciseSessionType;
import android.health.connect.datatypes.Metadata;
import android.health.connect.datatypes.MindfulnessSessionRecord;
import android.health.connect.datatypes.Record;
import android.health.connect.datatypes.StepsRecord;
import android.os.Build;
import android.os.Bundle;
import android.os.OutcomeReceiver;
import android.util.Log;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * Debug builds only: writes test records into Health Connect, so the health habits can be tried on an emulator.
 * Grant the write permissions with {@code adb shell pm grant}, then:
 * {@code adb shell am start -n dev.still.launcher.debug/dev.still.launcher.HealthTestWriter --ei steps 9000 --ei workout 35 --ei meditation 12 --ei daysAgo 0}
 * ({@code --ei endMinutesAgo 120} ends today's records that long ago instead.)
 * Each record ends a minute ago (or at 23:00 for an earlier day) and lasts as many minutes as it counts (steps: 30 min).
 */
public final class HealthTestWriter extends Activity {
    @SuppressLint("NewApi") // Debug tool, run on API 36 emulators.
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) { Log.w("StillHealthTest", "needs Android 14"); finish(); return; }
        int steps = getIntent().getIntExtra("steps", 0), workout = getIntent().getIntExtra("workout", 0), meditation = getIntent().getIntExtra("meditation", 0), daysAgo = getIntent().getIntExtra("daysAgo", 0), endMinutesAgo = getIntent().getIntExtra("endMinutesAgo", 1);
        Instant end = daysAgo == 0 ? Instant.now().minusSeconds(60L * endMinutesAgo) : LocalDate.now().minusDays(daysAgo).atTime(23, 0).atZone(ZoneId.systemDefault()).toInstant();
        List<Record> records = new ArrayList<>();
        if (steps > 0) records.add(new StepsRecord.Builder(new Metadata.Builder().build(), end.minusSeconds(1800), end, steps).build());
        if (workout > 0) records.add(new ExerciseSessionRecord.Builder(new Metadata.Builder().build(), end.minusSeconds(workout * 60L), end, ExerciseSessionType.EXERCISE_SESSION_TYPE_RUNNING).build());
        if (meditation > 0) records.add(new MindfulnessSessionRecord.Builder(new Metadata.Builder().build(), end.minusSeconds(meditation * 60L), end, MindfulnessSessionRecord.MINDFULNESS_SESSION_TYPE_MEDITATION).build());
        getSystemService(HealthConnectManager.class).insertRecords(records, getMainExecutor(), new OutcomeReceiver<InsertRecordsResponse, HealthConnectException>() {
            @Override public void onResult(InsertRecordsResponse r) { Log.i("StillHealthTest", "inserted " + r.getRecords().size()); finish(); }
            @Override public void onError(HealthConnectException e) { Log.e("StillHealthTest", "insert failed", e); finish(); }
        });
    }
}
