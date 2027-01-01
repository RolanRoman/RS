package io.github.rolanroman.rs;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.PendingIntent;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.WindowManager;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.PermissionState;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;
import com.google.android.gms.location.ActivityRecognition;
import com.google.android.gms.location.ActivityRecognitionResult;
import com.google.android.gms.location.DetectedActivity;
import com.google.android.gms.nearby.Nearby;
import com.google.android.gms.nearby.connection.AdvertisingOptions;
import com.google.android.gms.nearby.connection.ConnectionInfo;
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback;
import com.google.android.gms.nearby.connection.ConnectionResolution;
import com.google.android.gms.nearby.connection.ConnectionsClient;
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo;
import com.google.android.gms.nearby.connection.DiscoveryOptions;
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback;
import com.google.android.gms.nearby.connection.Payload;
import com.google.android.gms.nearby.connection.PayloadCallback;
import com.google.android.gms.nearby.connection.PayloadTransferUpdate;
import com.google.android.gms.nearby.connection.Strategy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Lo que la web de RS no puede hacer sola: sensores nativos, reconocimiento de actividad de Google
 * y conexión directa con móviles cercanos. La pantalla y la lógica siguen en la web.
 * Si cambia algo de esta clase, hay que instalar un APK nuevo.
 */
@CapacitorPlugin(
    name = "RSNativo",
    permissions = {
        @Permission(alias = "ubicacion", strings = { Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION }),
        @Permission(alias = "actividad", strings = { Manifest.permission.ACTIVITY_RECOGNITION }),
        @Permission(
            alias = "bluetooth",
            strings = { Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN }
        ),
        @Permission(alias = "wifi", strings = { Manifest.permission.NEARBY_WIFI_DEVICES })
    }
)
public class RSNativo extends Plugin implements SensorEventListener {

    private static final int VERSION = 1;
    private static final String SERVICIO = "io.github.rolanroman.rs.cerca";
    private static final String ACCION_ACTIVIDAD = "io.github.rolanroman.rs.ACTIVIDAD";

    private final Handler hilo = new Handler(Looper.getMainLooper());

    @PluginMethod
    public void info(PluginCall call) {
        call.resolve(new JSObject().put("version", VERSION).put("android", Build.VERSION.SDK_INT));
    }

    /** La web lo llama al cargarse, para no dejar en marcha nada de la carga anterior. */
    @PluginMethod
    public void parar(PluginCall call) {
        pararTodo();
        call.resolve();
    }

    @Override
    protected void handleOnDestroy() {
        pararTodo();
    }

    private void pararTodo() {
        quitarSensores();
        quitarActividad();
        quitarCerca();
    }

    // ---- Permisos ----

    /** grupos: "ubicacion", "actividad", "cerca". Devuelve true o false por cada uno. */
    @PluginMethod
    public void permisos(PluginCall call) {
        List<String> faltan = new ArrayList<>();
        for (String alias : alias(call)) {
            if (getPermissionState(alias) != PermissionState.GRANTED) faltan.add(alias);
        }
        if (faltan.isEmpty()) responderPermisos(call);
        else requestPermissionForAliases(faltan.toArray(new String[0]), call, "responderPermisos");
    }

    @PermissionCallback
    private void responderPermisos(PluginCall call) {
        JSObject r = new JSObject();
        for (String grupo : grupos(call)) {
            boolean si = true;
            for (String alias : aliasDe(grupo)) si &= getPermissionState(alias) == PermissionState.GRANTED;
            r.put(grupo, si);
        }
        call.resolve(r);
    }

    private List<String> grupos(PluginCall call) {
        try {
            JSArray a = call.getArray("grupos", new JSArray());
            return a.toList();
        } catch (org.json.JSONException e) {
            return new ArrayList<>();
        }
    }

    private Set<String> alias(PluginCall call) {
        Set<String> r = new HashSet<>();
        for (String g : grupos(call)) r.addAll(aliasDe(g));
        return r;
    }

    // Cada versión de Android pide permisos distintos para lo mismo.
    private List<String> aliasDe(String grupo) {
        List<String> r = new ArrayList<>();
        int v = Build.VERSION.SDK_INT;
        if (grupo.equals("ubicacion")) r.add("ubicacion");
        if (grupo.equals("actividad") && v >= 29) r.add("actividad");
        if (grupo.equals("cerca")) {
            if (v <= 32) r.add("ubicacion");
            if (v >= 31) r.add("bluetooth");
            if (v >= 33) r.add("wifi");
        }
        return r;
    }

    @PluginMethod
    public void pantallaEncendida(PluginCall call) {
        boolean si = Boolean.TRUE.equals(call.getBoolean("activa", true));
        getActivity().runOnUiThread(() -> {
            if (si) getActivity().getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            else getActivity().getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            call.resolve();
        });
    }

    // ---- Sensores: unas 50 lecturas por segundo, enviadas en grupos ----

    private SensorManager sensores;
    private float[] lineal, giro;
    private JSArray lote = new JSArray();
    private long envio;

    @PluginMethod
    public void iniciarSensores(PluginCall call) {
        quitarSensores();
        sensores = (SensorManager) getContext().getSystemService(Context.SENSOR_SERVICE);
        Sensor acel = sensores.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (acel == null) {
            sensores = null;
            call.reject("Este móvil no tiene acelerómetro");
            return;
        }
        lineal = giro = null;
        sensores.registerListener(this, acel, 20000, hilo);
        for (int tipo : new int[] { Sensor.TYPE_LINEAR_ACCELERATION, Sensor.TYPE_GYROSCOPE }) {
            Sensor s = sensores.getDefaultSensor(tipo);
            if (s != null) sensores.registerListener(this, s, 20000, hilo);
        }
        call.resolve();
    }

    private void quitarSensores() {
        if (sensores != null) sensores.unregisterListener(this);
        sensores = null;
        hilo.post(() -> lote = new JSArray());
    }

    /** Cada lectura: [segundos, acelerómetro xyz, aceleración sin gravedad xyz o null, giro xyz o null]. */
    @Override
    public void onSensorChanged(SensorEvent e) {
        int tipo = e.sensor.getType();
        if (tipo == Sensor.TYPE_LINEAR_ACCELERATION) lineal = e.values.clone();
        else if (tipo == Sensor.TYPE_GYROSCOPE) giro = e.values.clone();
        else if (tipo == Sensor.TYPE_ACCELEROMETER) {
            JSArray l = new JSArray();
            l.put((Object) Double.valueOf(e.timestamp / 1e9d)).put(terna(e.values));
            l.put(lineal == null ? org.json.JSONObject.NULL : terna(lineal));
            l.put(giro == null ? org.json.JSONObject.NULL : terna(giro));
            lote.put(l);
            if (e.timestamp - envio > 200_000_000L || e.timestamp < envio) {
                envio = e.timestamp;
                notifyListeners("sensores", new JSObject().put("datos", lote));
                lote = new JSArray();
            }
        }
    }

    private static JSArray terna(float[] v) {
        JSArray a = new JSArray();
        for (int i = 0; i < 3; i++) a.put((Object) Double.valueOf(Float.isFinite(v[i]) ? v[i] : 0));
        return a;
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int precision) {}

    // ---- Reconocimiento de actividad de Google ----

    private PendingIntent avisoActividad;
    private BroadcastReceiver receptor;

    @PluginMethod
    @SuppressLint("MissingPermission")
    public void iniciarActividad(PluginCall call) {
        quitarActividad();
        receptor = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                ActivityRecognitionResult r = ActivityRecognitionResult.extractResult(i);
                if (r == null) return;
                DetectedActivity a = r.getMostProbableActivity();
                notifyListeners("actividad", new JSObject().put("tipo", nombre(a.getType())).put("confianza", a.getConfidence()));
            }
        };
        ContextCompat.registerReceiver(getContext(), receptor, new IntentFilter(ACCION_ACTIVIDAD), ContextCompat.RECEIVER_NOT_EXPORTED);
        // Google rellena el resultado en el aviso, así que tiene que poder modificarlo.
        int marcas = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
        Intent intent = new Intent(ACCION_ACTIVIDAD).setPackage(getContext().getPackageName());
        avisoActividad = PendingIntent.getBroadcast(getContext(), 1, intent, marcas);
        try {
            ActivityRecognition.getClient(getContext())
                .requestActivityUpdates(3000, avisoActividad)
                .addOnSuccessListener(x -> call.resolve())
                .addOnFailureListener(e -> call.reject("Actividad no disponible: " + e.getMessage()));
        } catch (SecurityException e) {
            call.reject("Falta el permiso de actividad física");
        }
    }

    @SuppressLint("MissingPermission")
    private void quitarActividad() {
        if (avisoActividad != null) {
            try {
                ActivityRecognition.getClient(getContext()).removeActivityUpdates(avisoActividad);
            } catch (SecurityException ignored) {}
            avisoActividad = null;
        }
        if (receptor != null) getContext().unregisterReceiver(receptor);
        receptor = null;
    }

    private static String nombre(int tipo) {
        switch (tipo) {
            case DetectedActivity.IN_VEHICLE: return "vehiculo";
            case DetectedActivity.ON_BICYCLE: return "bici";
            case DetectedActivity.RUNNING: return "correr";
            case DetectedActivity.WALKING:
            case DetectedActivity.ON_FOOT: return "andar";
            case DetectedActivity.STILL: return "quieto";
            default: return "otro";
        }
    }

    // ---- Móviles cerca: Bluetooth y wifi directos, sin internet (Nearby Connections) ----

    private ConnectionsClient cerca;
    private String miNombre = "";
    private final Map<String, String> encontrados = new HashMap<>(); // id de Nearby -> nombre
    private final Map<String, String> conectados = new HashMap<>();
    private final Set<String> pidiendo = new HashSet<>();

    /** nombre: identifica a este móvil ante los demás. Solo conecta con quien también lo haya activado. */
    @PluginMethod
    @SuppressLint("MissingPermission")
    public void iniciarCerca(PluginCall call) {
        String nombre = call.getString("nombre", "");
        if (nombre == null || nombre.isEmpty()) {
            call.reject("Falta el nombre");
            return;
        }
        hilo.post(() -> {
            quitarCerca();
            miNombre = nombre;
            BluetoothManager bm = (BluetoothManager) getContext().getSystemService(Context.BLUETOOTH_SERVICE);
            BluetoothAdapter bt = bm == null ? null : bm.getAdapter();
            try {
                if (bt != null && !bt.isEnabled()) getActivity().startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE));
            } catch (RuntimeException ignored) {}
            ConnectionsClient c = cerca = Nearby.getConnectionsClient(getContext());
            c.startAdvertising(nombre, SERVICIO, conexion, new AdvertisingOptions.Builder().setStrategy(Strategy.P2P_CLUSTER).build())
                .onSuccessTask(x ->
                    c.startDiscovery(SERVICIO, busqueda, new DiscoveryOptions.Builder().setStrategy(Strategy.P2P_CLUSTER).build())
                )
                .addOnSuccessListener(x -> call.resolve())
                .addOnFailureListener(e -> {
                    quitarCerca();
                    call.reject(String.valueOf(e.getMessage()));
                });
        });
    }

    @PluginMethod
    public void enviarCerca(PluginCall call) {
        String texto = call.getString("texto", "");
        hilo.post(() -> {
            if (cerca != null && texto != null && !conectados.isEmpty()) {
                cerca.sendPayload(new ArrayList<>(conectados.keySet()), Payload.fromBytes(texto.getBytes(StandardCharsets.UTF_8)));
            }
            call.resolve();
        });
    }

    @PluginMethod
    public void pararCerca(PluginCall call) {
        hilo.post(() -> {
            quitarCerca();
            call.resolve();
        });
    }

    private void quitarCerca() {
        ConnectionsClient c = cerca;
        cerca = null;
        if (c != null) {
            c.stopAdvertising();
            c.stopDiscovery();
            c.stopAllEndpoints();
        }
        encontrados.clear();
        conectados.clear();
        pidiendo.clear();
    }

    private final EndpointDiscoveryCallback busqueda = new EndpointDiscoveryCallback() {
        @Override
        public void onEndpointFound(@NonNull String id, @NonNull DiscoveredEndpointInfo info) {
            encontrados.put(id, info.getEndpointName());
            conectar(id);
        }

        @Override
        public void onEndpointLost(@NonNull String id) {
            encontrados.remove(id);
        }
    };

    // Los dos móviles se ven a la vez: llama solo uno, el de nombre mayor, para que no choquen.
    @SuppressLint("MissingPermission")
    private void conectar(String id) {
        String otro = encontrados.get(id);
        if (cerca == null || otro == null || conectados.containsKey(id) || miNombre.compareTo(otro) <= 0 || !pidiendo.add(id)) return;
        cerca.requestConnection(miNombre, id, conexion).addOnFailureListener(e -> reintentar(id));
    }

    private void reintentar(String id) {
        pidiendo.remove(id);
        hilo.postDelayed(() -> conectar(id), 4000);
    }

    private final ConnectionLifecycleCallback conexion = new ConnectionLifecycleCallback() {
        private final Map<String, String> nombres = new HashMap<>();

        @Override
        public void onConnectionInitiated(@NonNull String id, @NonNull ConnectionInfo info) {
            if (cerca == null) return;
            nombres.put(id, info.getEndpointName());
            cerca.acceptConnection(id, mensajes);
        }

        @Override
        public void onConnectionResult(@NonNull String id, @NonNull ConnectionResolution r) {
            String nombre = nombres.remove(id);
            if (cerca == null) return;
            if (!r.getStatus().isSuccess()) {
                reintentar(id);
                return;
            }
            pidiendo.remove(id);
            conectados.put(id, String.valueOf(nombre));
            notifyListeners("cercaConectado", new JSObject().put("id", id).put("nombre", nombre));
        }

        @Override
        public void onDisconnected(@NonNull String id) {
            if (conectados.remove(id) != null) notifyListeners("cercaPerdido", new JSObject().put("id", id));
            reintentar(id);
        }
    };

    private final PayloadCallback mensajes = new PayloadCallback() {
        @Override
        public void onPayloadReceived(@NonNull String id, @NonNull Payload p) {
            byte[] b = p.getType() == Payload.Type.BYTES ? p.asBytes() : null;
            if (b != null && b.length <= 4096) {
                notifyListeners("cercaMensaje", new JSObject().put("id", id).put("texto", new String(b, StandardCharsets.UTF_8)));
            }
        }

        @Override
        public void onPayloadTransferUpdate(@NonNull String id, @NonNull PayloadTransferUpdate u) {}
    };
}
