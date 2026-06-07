package com.reversemoon.clickerlolin;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.widget.Button;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import org.json.JSONObject;

public class MainActivity extends AppCompatActivity implements MqttManager.Listener {

    private static final String TAG        = "MainActivity";
    private static final String NOTIF_CH   = "servo_ch";
    private static final int    NOTIF_ID   = 1;

    // UI
    private TextView tvStatus, tvWemosStatus, tvInterval, tvSpeed, tvLoopCount;
    private SeekBar  sbInterval, sbSpeed;
    private Button   btnJump, btnLoopToggle, btnJumpLongToggle, btnConnect;
    private android.view.View indicatorDot, indicatorWemos;

    // State (local, refleja lo que tiene el Wemos)
    private boolean loopActive   = false;
    private boolean jumpLongActive   = false;
    private int     intervalMs   = 1000;
    private int     speedLevel   = 5;
    private long    jumpCount    = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        createNotifChannel();
        bindViews();
        setupSeekBars();
        setupButtons();

        // Reconectar listener (el MqttManager sobrevive a la Activity)
        MqttManager.get().setListener(this);
        if (MqttManager.get().isConnected()) {
            setConnectedState(true);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (MqttManager.get().isConnected()) MqttManager.get().disconnect();
        else MqttManager.get().connect(this);
        MqttManager.get().setListener(this);
    }

    @Override
    protected void onPause() {
        super.onPause();
        // NO desconectamos MQTT aquí — el singleton sigue vivo en background
        // Solo quitamos el listener para no procesar updates cuando la UI no está visible
        MqttManager.get().setListener(null);
    }

    // ── UI ────────────────────────────────────────────────────────

    private void bindViews() {
        tvStatus      = findViewById(R.id.tvStatus);
        tvWemosStatus = findViewById(R.id.tvWemosStatus);
        tvInterval    = findViewById(R.id.tvInterval);
        tvSpeed       = findViewById(R.id.tvSpeed);
        tvLoopCount   = findViewById(R.id.tvLoopCount);
        sbInterval    = findViewById(R.id.sbInterval);
        sbSpeed       = findViewById(R.id.sbSpeed);
        btnJump       = findViewById(R.id.btnJump);
        btnLoopToggle = findViewById(R.id.btnLoopToggle);
        btnJumpLongToggle = findViewById(R.id.btnJumpLongToogle);
        btnConnect    = findViewById(R.id.btnConnect);
        indicatorDot  = findViewById(R.id.indicatorDot);
        indicatorWemos= findViewById(R.id.indicatorWemos);
    }

    private void setupSeekBars() {
        sbInterval.setMax(48);
        sbInterval.setProgress(8);
        updateIntervalLabel(8);
        sbInterval.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) { updateIntervalLabel(p); }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) { publishConfig(); }
        });

        sbSpeed.setMax(9);
        sbSpeed.setProgress(4);
        updateSpeedLabel(4);
        sbSpeed.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) { updateSpeedLabel(p); }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) { publishConfig(); }
        });
    }

    private void updateIntervalLabel(int progress) {
        intervalMs = 200 + progress * 100;
        tvInterval.setText("Intervalo: " + intervalMs + " ms");
    }

    private void updateSpeedLabel(int progress) {
        speedLevel = progress + 1;
        tvSpeed.setText("Velocidad: " + speedLevel);
    }

    private void setupButtons() {
        btnConnect.setOnClickListener(v -> {
            if (MqttManager.get().isConnected()) MqttManager.get().disconnect();
            else MqttManager.get().connect(this);
        });

        btnJump.setOnClickListener(v -> {
            if (!MqttManager.get().isConnected()) { toast("No conectado"); return; }
            MqttManager.get().publish(MqttManager.TOPIC_CMD, "jump:" + speedLevel);
        });

        btnLoopToggle.setOnClickListener(v -> {
            if (!MqttManager.get().isConnected()) { toast("No conectado"); return; }
            // El comando va al Wemos; él decide si activa el loop
            if (loopActive) {
                MqttManager.get().publish(MqttManager.TOPIC_CMD, "loop:off");
            } else {
                publishConfig();   // asegura que el Wemos tiene los valores actuales
                MqttManager.get().publish(MqttManager.TOPIC_CMD, "loop:on");
            }
        });

        btnJumpLongToggle.setOnClickListener(v -> {
            if (!MqttManager.get().isConnected()) { toast("No conectado"); return; }
            // El comando va al Wemos; él decide si activa el longjump
            if (jumpLongActive) {
                MqttManager.get().publish(MqttManager.TOPIC_CMD, "longjump:off");
            } else {
                publishConfig();   // asegura que el Wemos tiene los valores actuales
                MqttManager.get().publish(MqttManager.TOPIC_CMD, "longjump:on");
            }
        });
    }

    // ── Publicar config (retained) ────────────────────────────────
    /**
     * Envía intervalo y velocidad al Wemos como retained message.
     * Al arrancar, el Wemos recibe este mensaje y recupera el estado.
     */
    private void publishConfig() {
        if (!MqttManager.get().isConnected()) return;
        try {
            JSONObject json = new JSONObject();
            json.put("interval", intervalMs);
            json.put("speed",    speedLevel);
            // retained=true → HiveMQ lo guarda y lo entrega al Wemos en cada arranque
            MqttManager.get().publish(MqttManager.TOPIC_CONFIG, json.toString(), true);
            Log.d(TAG, "Config publicada: " + json);
        } catch (Exception e) { Log.e(TAG, "publishConfig", e); }
    }

    // ── MqttManager.Listener ─────────────────────────────────────

    @Override public void onConnected() {
        runOnUiThread(() -> setConnectedState(true));
    }

    @Override public void onDisconnected() {
        runOnUiThread(() -> setConnectedState(false));
    }

    @Override public void onWemosStatus(String status) {
        runOnUiThread(() -> {
            boolean wemosOnline = "online".equals(status);
            tvWemosStatus.setText("Wemos: " + (wemosOnline ? "en línea" : "fuera de línea"));
            indicatorWemos.setBackgroundTintList(ContextCompat.getColorStateList(
                    this, wemosOnline ? R.color.colorConnected : R.color.colorDisconnected));

            // Notificación push si el Wemos se reinició
            if (!wemosOnline) {
                showNotification("Servo desconectado", "El Wemos perdió conexión o se reinició");
            } else {
                showNotification("Servo en línea", "El Wemos se reconectó y recuperó la configuración");
            }
        });
    }

    @Override public void onTelemetry(long jumps, boolean looping, boolean holding, int interval, int speed) {
        runOnUiThread(() -> {
            jumpCount  = jumps;
            loopActive = looping;
            jumpLongActive = holding;
            tvLoopCount.setText("Saltos: " + jumpCount);

            // Sincronizar sliders si el Wemos reporta valores distintos
            if (interval != intervalMs) {
                intervalMs = interval;
                int progress = Math.max(0, Math.min(48, (interval - 200) / 100));
                sbInterval.setProgress(progress);
                updateIntervalLabel(progress);
            }
            if (speed != speedLevel) {
                speedLevel = speed;
                sbSpeed.setProgress(speed - 1);
                updateSpeedLabel(speed - 1);
            }

            // Actualizar botón loop
            if (loopActive) {
                btnLoopToggle.setText("⏹  Detener Loop");
                btnLoopToggle.setBackgroundTintList(
                        ContextCompat.getColorStateList(this, R.color.colorStop));
            } else {
                btnLoopToggle.setText("▶  Iniciar Loop");
                btnLoopToggle.setBackgroundTintList(
                        ContextCompat.getColorStateList(this, R.color.colorStart));
            }

            // Actualizar botón loop
            if (jumpLongActive) {
                btnJumpLongToggle.setText("⏹  DETENER SALTO SOSTENIDO");
                btnJumpLongToggle.setBackgroundTintList(
                        ContextCompat.getColorStateList(this, R.color.colorStop));
            } else {
                btnJumpLongToggle.setText("▶  INICIAR SALTO SOSTENIDO");
                btnJumpLongToggle.setBackgroundTintList(
                        ContextCompat.getColorStateList(this, R.color.colorStart));
            }
        });
    }

    @Override public void onError(String message) {
        runOnUiThread(() -> toast("Error MQTT: " + message));
    }

    // ── Helpers ───────────────────────────────────────────────────

    private void setConnectedState(boolean connected) {
        tvStatus.setText(connected ? "Conectado" : "Desconectado");
        indicatorDot.setBackgroundTintList(ContextCompat.getColorStateList(
                this, connected ? R.color.colorConnected : R.color.colorDisconnected));
        btnConnect.setText(connected ? "Desconectar" : "Conectar");
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    // ── Notificaciones ─────────────────────────────────────────────

    private void createNotifChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(
                    NOTIF_CH, "Estado Servo", NotificationManager.IMPORTANCE_DEFAULT);
            ch.setDescription("Alertas de conexión del Wemos");
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    private void showNotification(String title, String text) {
        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, NOTIF_CH)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(text)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true);

        NotificationManager nm = (NotificationManager)
                getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(NOTIF_ID, builder.build());
    }
}
