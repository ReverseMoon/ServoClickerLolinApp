package com.reversemoon.clickerlolin;

import android.content.Context;
import android.util.Log;

import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.MqttCallback;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;

public class MqttManager {

    private static final String TAG        = "MqttManager";
    public  static final String BROKER_URI = BuildConfig.BROKER_URI;
    public  static final String MQTT_USER  = BuildConfig.MQTT_USER;
    public  static final String MQTT_PASS  = BuildConfig.MQTT_PASS;
    public  static final String CLIENT_ID  = BuildConfig.CLIENT_ID;

    public  static final String TOPIC_CMD       = "roblox/cmd";
    public  static final String TOPIC_CONFIG    = "roblox/config";
    public  static final String TOPIC_STATUS    = "roblox/status";
    public  static final String TOPIC_TELEMETRY = "roblox/telemetry";

    // Callback hacia la UI
    public interface Listener {
        void onConnected();
        void onDisconnected();
        void onWemosStatus(String status);          // "online" / "offline"
        void onTelemetry(long jumps, boolean looping, boolean holding, int interval, int speed);
        void onError(String message);
    }

    private static MqttManager instance;
    private MqttClient mqttClient;
    private Listener listener;
    private boolean connected = false;

    private MqttManager() {}

    public static MqttManager get() {
        if (instance == null) instance = new MqttManager();
        return instance;
    }

    public void setListener(Listener l) { this.listener = l; }

    public boolean isConnected() { return connected; }

    // ── Conectar ────────────────────────────────────────────────
    public void connect(Context ctx) {
        if (connected) return;
        new Thread(() -> {
            try {
                mqttClient = new MqttClient(BROKER_URI, CLIENT_ID, new MemoryPersistence());

                MqttConnectOptions opts = new MqttConnectOptions();
                opts.setUserName(MQTT_USER);
                opts.setPassword(MQTT_PASS.toCharArray());
                opts.setCleanSession(true);
                opts.setConnectionTimeout(10);
                opts.setKeepAliveInterval(30);
                opts.setAutomaticReconnect(true);   // reconexión automática si se cae

                mqttClient.setCallback(new MqttCallback() {
                    @Override public void connectionLost(Throwable cause) {
                        Log.w(TAG, "Conexión perdida: " + cause.getMessage());
                        connected = false;
                        if (listener != null) listener.onDisconnected();
                    }

                    @Override public void messageArrived(String topic, MqttMessage msg) {
                        String payload = new String(msg.getPayload());
                        Log.d(TAG, topic + " → " + payload);
                        dispatchMessage(topic, payload);
                    }

                    @Override public void deliveryComplete(IMqttDeliveryToken token) {}
                });

                mqttClient.connect(opts);
                connected = true;

                mqttClient.subscribe(TOPIC_STATUS,    1);
                mqttClient.subscribe(TOPIC_TELEMETRY, 0);

                if (listener != null) listener.onConnected();

            } catch (MqttException e) {
                Log.e(TAG, "connect error: " + e.getMessage(), e);
                if (listener != null) listener.onError(e.getMessage());
            }
        }).start();
    }

    // ── Desconectar ──────────────────────────────────────────────
    public void disconnect() {
        new Thread(() -> {
            try {
                if (mqttClient != null && mqttClient.isConnected())
                    mqttClient.disconnect();
            } catch (MqttException e) { Log.e(TAG, "disconnect", e); }
            connected = false;
            if (listener != null) listener.onDisconnected();
        }).start();
    }

    // ── Publicar ─────────────────────────────────────────────────
    public void publish(String topic, String payload, boolean retained) {
        if (!connected) return;
        new Thread(() -> {
            try {
                MqttMessage msg = new MqttMessage(payload.getBytes());
                msg.setQos(1);
                msg.setRetained(retained);
                mqttClient.publish(topic, msg);
                Log.d(TAG, "PUB " + topic + " → " + payload);
            } catch (MqttException e) { Log.e(TAG, "publish error", e); }
        }).start();
    }

    public void publish(String topic, String payload) {
        publish(topic, payload, false);
    }

    // ── Dispatch mensajes entrantes ───────────────────────────────
    private void dispatchMessage(String topic, String payload) {
        if (listener == null) return;
        if (TOPIC_STATUS.equals(topic)) {
            listener.onWemosStatus(payload);
        } else if (TOPIC_TELEMETRY.equals(topic)) {
            parseTelemetry(payload);
        }
    }

    private void parseTelemetry(String json) {
        try {
            // Parser JSON manual liviano para evitar dependencia de Gson en esta clase
            long    jumps    = extractLong(json, "jumps",    0);
            boolean looping  = extractBool(json, "looping",  false);
            boolean holding  = extractBool(json, "hold",  false);
            int     interval = (int) extractLong(json, "interval", 1000);
            int     speed    = (int) extractLong(json, "speed",    5);
            if (listener != null) listener.onTelemetry(jumps, looping, holding, interval, speed);
        } catch (Exception e) {
            Log.w(TAG, "parseTelemetry error: " + e.getMessage());
        }
    }

    private long extractLong(String json, String key, long def) {
        String pattern = "\"" + key + "\":";
        int idx = json.indexOf(pattern);
        if (idx < 0) return def;
        int start = idx + pattern.length();
        int end   = start;
        while (end < json.length() && (Character.isDigit(json.charAt(end)) || json.charAt(end) == '-'))
            end++;
        try { return Long.parseLong(json.substring(start, end)); }
        catch (NumberFormatException e) { return def; }
    }

    private boolean extractBool(String json, String key, boolean def) {
        String pattern = "\"" + key + "\":";
        int idx = json.indexOf(pattern);
        if (idx < 0) return def;
        String rest = json.substring(idx + pattern.length()).trim();
        if (rest.startsWith("true"))  return true;
        if (rest.startsWith("false")) return false;
        return def;
    }
}
