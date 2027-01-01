# RS

Web app que detecta si la persona está caminando, corriendo, en un vehículo o tumbada, con los sensores del móvil.

- `index.html`: la pantalla.
- `detector.js`: la lógica. Los umbrales están al principio, en `C`.
- `cerca.js`: intercambia la actividad con otros móviles cercanos, solo si los dos lo activan. Necesita la app Android.
- `app/`: la app Android (Capacitor). Se instala una vez y carga esta web, así que los cambios de la web llegan sin reinstalar. Lo nativo está en `RSNativo.java`; si cambia, hay que instalar un APK nuevo.
- `sw.js` y `manifest.webmanifest`: permiten instalarla; cada vez que se abre pide la última versión.
- Pruebas con movimientos simulados: `node pruebas/detector.test.js`

Solo mide con la app abierta y la pantalla encendida. Los datos de los sensores no salen del móvil.
