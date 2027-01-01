// RS: decide la actividad a partir del acelerómetro del móvil.
// push() recibe cada lectura; tick() se llama cada 0,5 s y devuelve el estado:
// "andar" | "correr" | "vehiculo" | "tumbado" | null (no lo sabe).
// Convención Android: con el móvil boca arriba en una mesa, z = +9,8.
function crearDetector() {
  const HZ = 50, VENTANA = 3;      // segundos analizados para el ritmo de pasos
  const C = {
    pasoMin: 0.9,                  // m/s²: agitación mínima para que haya pasos
    correrMin: 4.8,                 // m/s²: agitación a partir de la cual es correr
    ritmo: 0.5,                    // regularidad mínima (0 a 1)
    vibraMin: 0.14, vibraMax: 1.6, // m/s²: vibración típica de un vehículo
    giroMax: 0.25,                 // rad/s: por encima, es la mano moviéndose
    empuje: 0.7,                   // m/s²: acelerones y frenazos sostenidos
    veloz: 7,                      // m/s (25 km/h): más rápido que alguien corriendo
    tumbadoZ: -3.5                 // m/s²: la pantalla mira hacia abajo
  };
  let m = [], estado = null, cand = null, desde = 0, puntosV = 0, datos = {}, gps = null, android = null;

  // g = aceleración con gravedad, a = sin gravedad (o null), w = giro en rad/s (o null)
  function push(t, g, a, w) {
    m.push({ t, g, a, w });
    while (m.length && t - m[0].t > 4) m.shift();
  }

  // v = velocidad del GPS en m/s, precision = margen de error de la posición en metros
  function velocidad(t, v, precision) {
    if (v !== null && v >= 0 && precision <= 50) gps = { t, v };
  }

  // Lo que cree el reconocimiento de actividad de Android (solo en la app), con su confianza de 0 a 100.
  function actividad(t, tipo, confianza) { android = { t, tipo, confianza }; }

  const media = v => v.reduce((s, x) => s + x, 0) / v.length;
  const desv = v => { const k = media(v); return Math.sqrt(media(v.map(x => (x - k) ** 2))); };
  const largo = v => Math.hypot(v[0], v[1], v[2]);

  function remuestrear(t1) {
    const n = HZ * VENTANA, out = [];
    let j = 0;
    for (let i = 0; i < n; i++) {
      const t = t1 - (n - 1 - i) / HZ;
      while (j < m.length - 2 && m[j + 1].t < t) j++;
      const p = m[j], q = m[j + 1], f = Math.min(1, Math.max(0, (t - p.t) / (q.t - p.t || 1)));
      out.push(largo(p.g) * (1 - f) + largo(q.g) * f);
    }
    return out;
  }

  // Busca el ritmo de pasos: cuánto se parece la señal a sí misma un paso después.
  function pasos(s) {
    const k = media(s), x = s.map(v => v - k), c = [];
    for (let lag = 0; lag <= 48; lag++) {
      let ab = 0, aa = 0, bb = 0;
      for (let i = lag; i < x.length; i++) { ab += x[i] * x[i - lag]; aa += x[i] ** 2; bb += x[i - lag] ** 2; }
      c.push(ab / (Math.sqrt(aa * bb) || 1));
    }
    const picos = [];
    for (let l = 13; l <= 46; l++) if (c[l] >= c[l - 1] && c[l] >= c[l + 1]) picos.push(l);
    if (!picos.length) return { fuerza: 0, porSeg: 0 };
    const max = Math.max(...picos.map(l => c[l]));
    const l = picos.find(l => c[l] >= 0.8 * max);
    return { fuerza: c[l], porSeg: HZ / l };
  }

  function tick(t) {
    if (m.length < 30 || t - m[m.length - 1].t > 1) {
      estado = cand = null; puntosV = 0; datos = {};
      return null;
    }
    if (m[m.length - 1].t - m[0].t < VENTANA) return estado;
    const s = remuestrear(m[m.length - 1].t);
    const agita = desv(s), p = pasos(s);
    // Vibración: lo que queda al quitar los cambios lentos (media de 0,2 s).
    const r = s.slice(5, -5).map((v, i) => v - media(s.slice(i, i + 11)));
    const vibra = desv(r);
    const conA = m.filter(x => x.a && x.t > t - 1.5), conW = m.filter(x => x.w && x.t > t - 1.5);
    const empuje = conA.length > 20 ? largo([0, 1, 2].map(i => media(conA.map(x => x.a[i])))) : 0;
    const giro = conW.length > 20 ? Math.sqrt(media(conW.map(x => largo(x.w) ** 2))) : 0;
    const z = media(m.filter(x => x.t > t - 2).map(x => x.g[2]));
    const camina = agita > C.pasoMin && p.fuerza > C.ritmo && p.porSeg > 1.2;

    const v = gps && t - gps.t < 6 ? gps.v : null;
    const rapido = v !== null && v > C.veloz;

    const google = android && t - android.t < 30 && android.confianza >= 70 ? android.tipo : null;

    if (rapido) puntosV += 3;
    else if (camina) puntosV -= 2;
    else if (google === "vehiculo") puntosV += 1;
    else if (giro > C.giroMax) puntosV -= 0.2;
    else {
      let suma = 0;
      if (vibra > C.vibraMin && vibra < C.vibraMax) suma += 0.4;
      if (empuje > C.empuje) suma += 1;
      // Parado baja despacio, para aguantar un semáforo; tumbado, más deprisa.
      puntosV += suma || (z < C.tumbadoZ ? -1 : -0.15);
    }
    puntosV = Math.max(0, Math.min(14, puntosV));
    const vehiculo = puntosV >= (estado === "vehiculo" ? 2 : 6);

    let nuevo = null;
    if (rapido && vehiculo) nuevo = "vehiculo";
    else if (camina) nuevo = agita > (estado === "correr" ? 3.8 : C.correrMin) && p.porSeg > 2 ? "correr" : "andar";
    else if (vehiculo) nuevo = "vehiculo";
    else if (z < C.tumbadoZ && agita < C.pasoMin && (agita > 0.025 || z > -9)) nuevo = "tumbado";

    if (nuevo !== cand) { cand = nuevo; desde = t; }
    const espera = { andar: 1, correr: 1, vehiculo: 0.5, tumbado: 2 }[nuevo] ?? 1.5;
    if (t - desde >= espera) estado = nuevo;
    datos = { agita, ritmo: p.porSeg, regular: p.fuerza, vibra, empuje, giro, z, puntosV, v };
    return estado;
  }
  return { push, velocidad, actividad, tick, datos: () => datos };
}
if (typeof module !== "undefined") module.exports = { crearDetector };
