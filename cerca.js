// RS: se conecta directamente con otros móviles cercanos que también lo hayan activado y
// se intercambian la actividad. Va por Bluetooth y wifi directos, sin internet ni ubicación.
// Solo funciona dentro de la app Android: nativo es el complemento RSNativo.
function crearCerca({ nativo, alCambiar }) {
  const ESTADOS = ["andar", "correr", "vehiculo", "tumbado"];
  const azar = crypto.getRandomValues(new Uint32Array(2));
  const yo = "Móvil " + (100 + azar[0] % 900);
  // Lo que ven los demás móviles al buscar: un código al azar y el nombre, nada personal.
  const ficha = azar[1].toString(36).padStart(7, "0") + "|" + yo;
  const otros = new Map();
  let fase = "apagado", fallo = "", estado = null, reloj = null, intento = 0;

  const avisa = () => alCambiar({
    fase, fallo, yo, lista: [...otros.values()].sort((a, b) => a.nombre.localeCompare(b.nombre))
  });
  const envia = () => { if (otros.size) nativo.enviarCerca({ texto: JSON.stringify({ e: estado }) }); };
  const nombreDe = f => /\|(Móvil \d{3})$/.exec(String(f))?.[1] || "Otro móvil";

  nativo.addListener("cercaConectado", d => {
    if (fase !== "activo" && fase !== "abriendo") return;
    otros.set(d.id, { nombre: nombreDe(d.nombre), estado: null });
    envia(); avisa();
  });
  nativo.addListener("cercaPerdido", d => { otros.delete(d.id); avisa(); });
  nativo.addListener("cercaMensaje", d => {
    const o = otros.get(d.id);
    if (!o) return;
    try { const e = JSON.parse(d.texto)?.e; o.estado = ESTADOS.includes(e) ? e : null; } catch { return; }
    avisa();
  });

  function falla(texto) { clearInterval(reloj); otros.clear(); fase = "fallo"; fallo = texto; avisa(); }

  return {
    estado(e) { if (e !== estado) { estado = e; envia(); } },
    async activar() {
      if (fase === "abriendo" || fase === "activo") return;
      const n = ++intento;
      fase = "abriendo"; avisa();
      try {
        const p = await nativo.permisos({ grupos: ["cerca"] });
        if (n !== intento) return;
        if (!p.cerca) return falla("Falta el permiso de dispositivos cercanos. Actívalo en los ajustes de Android, en Aplicaciones, RS, Permisos.");
        await nativo.iniciarCerca({ nombre: ficha });
        if (n !== intento) return;
        fase = "activo"; reloj = setInterval(envia, 5000); avisa();
      } catch (e) {
        if (n === intento) falla("No se ha podido buscar. Comprueba que el Bluetooth, el wifi y la ubicación están encendidos.");
        console.warn("RS cerca:", e);
      }
    },
    desactivar() {
      if (fase === "apagado") return;
      intento++; clearInterval(reloj); otros.clear(); fase = "apagado";
      nativo.pararCerca(); avisa();
    }
  };
}
