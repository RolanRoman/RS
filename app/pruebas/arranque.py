"""Instala RS en el Android virtual, pulsa los botones y comprueba lo que sale en pantalla."""
import re, subprocess, sys, time
APP = "io.github.rolanroman.rs"

def adb(*a):
    return subprocess.run(["adb", *a], capture_output=True, timeout=120).stdout

def textos():
    adb("shell", "uiautomator", "dump", "/sdcard/v.xml")
    x = adb("exec-out", "cat", "/sdcard/v.xml").decode("utf8", "ignore")
    r = []
    for n in re.findall(r"<node [^>]*>", x):
        t = re.search(r' text="([^"]*)"', n)[1] or re.search(r'content-desc="([^"]*)"', n)[1]
        if t: r.append((t, [int(v) for v in re.findall(r"\d+", re.search(r'bounds="([^"]*)"', n)[1])]))
    return r

def espera(que, seg=60):
    fin = time.time() + seg
    while time.time() < fin:
        v = textos()
        for t, b in v:
            if re.search(que, t): return b
        time.sleep(2)
    print("No aparece", que, "| En pantalla:", [t for t, _ in v]); return None

def pulsa(b): adb("shell", "input", "tap", str((b[0] + b[2]) // 2), str((b[1] + b[3]) // 2))
def captura(n): open(f"captura-{n}.png", "wb").write(adb("exec-out", "screencap", "-p"))

ok = True
adb("install", "prueba.apk")
for p in ["ACCESS_COARSE_LOCATION", "ACCESS_FINE_LOCATION", "ACTIVITY_RECOGNITION", "BLUETOOTH_ADVERTISE", "BLUETOOTH_CONNECT", "BLUETOOTH_SCAN", "NEARBY_WIFI_DEVICES"]:
    adb("shell", "pm", "grant", APP, "android.permission." + p)
adb("logcat", "-c")
adb("shell", "am", "start", "-W", "-n", APP + "/.MainActivity")
b = espera("^Empezar$", 90); captura("1"); ok &= bool(b)
if b:
    pulsa(b); b = espera("Ver quién está cerca"); captura("2"); ok &= bool(b)
    s = espera("No lo sé|Tumbado|Caminando", 20); time.sleep(4)
    if b:
        pulsa(b); ok &= bool(espera("Tú eres Móvil", 30)); time.sleep(3); captura("3")
print("En pantalla:", [t for t, _ in textos()])
log = adb("logcat", "-d").decode("utf8", "ignore").splitlines()
util = [l for l in log if re.search(r"Capacitor|AndroidRuntime|RS |Nearby", l)]
open("registro.txt", "w").write("\n".join(util[-1500:]))
if any("FATAL EXCEPTION" in l for l in util) and any(APP in l for l in util if "AndroidRuntime" in l): print("La app se ha cerrado sola"); ok = False
sys.exit(0 if ok else 1)
