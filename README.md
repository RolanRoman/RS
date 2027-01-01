# RS

Web app que detecta si la persona está caminando, corriendo, en un vehículo o tumbada, con los sensores del móvil.

- `index.html`: la pantalla.
- `detector.js`: la lógica. Los umbrales están al principio, en `C`.
- `sw.js` y `manifest.webmanifest`: permiten instalarla; cada vez que se abre pide la última versión.
- Pruebas con movimientos simulados: `node pruebas/detector.test.js`

Solo mide con la app abierta y la pantalla encendida. Los datos de los sensores no salen del móvil.
