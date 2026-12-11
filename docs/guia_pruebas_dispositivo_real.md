# Guía de Pruebas en Dispositivo Real — AgroValle Cosecha (Sprint 3)

Esta guía cubre la validación de campo en un teléfono Android físico con el APK debug de la rama `feature/sprint-3-despacho`.

---

## 1. Preparación del Dispositivo y Entorno

### 1.1 Instalación del APK Debug
1. Generar el APK (ya compilado con `bash ./gradlew assembleDebug`):
   - Ruta: `app/build/outputs/apk/debug/app-debug.apk`
2. Activar **Depuración USB** en el teléfono Android y conectar por USB.
3. Instalar con `adb`:
   ```bash
   adb devices
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```

### 1.2 Levantamiento del Servidor Simulado ERP (Mockoon)
1. Importar [`docs/agrovalle_erp_mockoon.json`](agrovalle_erp_mockoon.json) en **Mockoon Desktop** o ejecutar:
   ```bash
   npx @mockoon/cli start --data docs/agrovalle_erp_mockoon.json --port 3001
   ```
2. Redirigir el puerto al teléfono conectado por USB:
   ```bash
   adb reverse tcp:3001 tcp:3001
   ```
   - Endpoint en la app: `http://127.0.0.1:3001/v1/cosecha/sincronizacion`
   - Verificación rápida desde el dispositivo o PC: `GET http://127.0.0.1:3001/v1/salud` debe devolver `200 OK`.

### 1.3 Datos de Prueba Previos
- Imprimir (o mostrar en otra pantalla) dos códigos QR de parihuelas:
  - Una parihuela **SELLADA** (creada y sellada desde el flujo de Sprint 2).
  - Una parihuela **ABIERTA** (sin sellar) para verificar rechazo.
- Tener preparado un token JWT vigente de prueba (formato `header.payload.signature` con `exp` futuro) para el campo de autenticación en `LoginActivity`.

---

## 2. Escenarios de Prueba y Checklist

### Bloque A — Inicio de Sesión y Token JWT
- [ ] Abrir la app en `LoginActivity`, seleccionar Rol (`Capataz`), Jornada (`Mañana`), Fundo (`Fundo Principal Virú`), ingresar Usuario y dejar el token JWT vacío → permite ingresar en **modo offline**.
- [ ] Cerrar sesión desde `MenuActivity`, reingresar con un token JWT mal formado (`abc.def`) → muestra error claro y bloquea ingreso.
- [ ] Ingresar un token JWT con `exp` en el pasado → muestra error de token expirado y bloquea ingreso.
- [ ] Ingresar un token JWT vigente → guarda el token en `EncryptedSharedPreferences` (`AlmacenTokenJwtSeguro`) y accede a `MenuActivity`.
- [ ] Rotar la pantalla en `LoginActivity` → conserva Rol, Jornada, Fundo, Usuario y Token vía `SavedStateHandle`.

### Bloque B — Escáner QR con Poca Luz y Carga al Furgón (AGV-010 / AGV-018)
- [ ] Ingresar a **Despacho al Furgón** (`DespachoActivity`) e ingresar placa de furgón (p. ej. `FURGON-01`).
- [ ] **Prueba con poca luz (ambiente oscuro / sombra de campo):** presionar escanear QR (ZXing), activar la linterna/flash del dispositivo (tecla subir volumen en el escáner ZXing si aplica) y apuntar al QR de una parihuela **SELLADA** a 15–25 cm.
- [ ] Confirmar lectura rápida, aumento del conteo visible de parihuelas cargadas y reproducción de **sonido + vibración de aceptación** (`FeedbackUtil`).
- [ ] Escanear una parihuela **ABIERTA (no sellada)** → rechaza con mensaje claro indicando que debe estar sellada y emite **sonido + vibración de error**.
- [ ] Escanear por segunda vez una parihuela ya cargada → rechaza duplicado (respaldado por índice único `despacho_parihuelas.codigo_parihuela`).
- [ ] **Quitar parihuela escaneada por error (AGV-018):** tocar opción Quitar en la lista → aparece `DialogFragment` de confirmación; al confirmar, la parihuela vuelve a estado `SELLADA`, el conteo baja y suena/vibra confirmación.
- [ ] Rotar el teléfono a horizontal (`layout-land/activity_despacho.xml`) → la distribución de dos columnas mantiene el conteo y la lista sin pérdida de estado.

### Bloque C — Control Térmico de Pulpa en 3 Puntos (AGV-011)
- [ ] Abrir **Control Térmico** (`ControlTermicoActivity`) desde el flujo de despacho.
- [ ] Intentar guardar con solo 1 o 2 puntos ingresados → el avance queda bloqueado con mensaje de error claro.
- [ ] Ingresar una temperatura fuera de rango (p. ej. `-10.0` °C o `55.0` °C) → se rechaza mostrando el rango permitido del termómetro.
- [ ] Ingresar los 3 puntos válidos (p. ej. `11.5`, `12.0`, `12.5` °C) → calcula promedio `12.0 °C`, guarda en Room (`mediciones_termicas`) y encola `MEDICION_TERMICA` en `cola_sincronizacion`.
- [ ] Rotar el dispositivo a horizontal (`layout-land/activity_control_termico.xml`) → conserva los valores ingresados.

### Bloque D — Conformidad y Firma Manuscrita en Canvas Propio (AGV-012)
- [ ] Abrir **Conformidad de Despacho** (`ConformidadDespachoActivity`).
- [ ] Seleccionar **Conformidad por excepción** sin escribir motivo → el botón bloquea y muestra error obligatorio.
- [ ] Dibujar la firma manuscrita con el dedo en el recuadro `LienzoFirmaView` → verificar que la pantalla **no hace scroll vertical** mientras se traza y el indicador cambia a firma capturada.
- [ ] Presionar **Limpiar firma** → borra completamente el trazo y vuelve a estado sin firma.
- [ ] Volver a dibujar la firma, escribir motivo de excepción (o cambiar a **Conforme normal**), confirmar en el `DialogFragment` → guarda en Room (`conformidades_despacho.firma_base64`) y encola `CONFORMIDAD`.
- [ ] Rotar el dispositivo a horizontal (`layout-land/activity_conformidad_despacho.xml`) → el estado y los campos se conservan correctamente.

### Bloque E — Emisión de Guía Electrónica con Precinto y Constancia (AGV-017)
- [ ] Abrir **Emitir Guía** (`EmitirGuiaActivity`) con una placa **sin control térmico** o **sin conformidad** → verificar que la emisión está bloqueada con mensaje explícito del requisito faltante.
- [ ] Volver con la placa completa (`FURGON-01`), ingresar N° de precinto (p. ej. `PREC-2026-01`) y emitir guía.
- [ ] Verificar que la tarjeta de **Constancia de Despacho Interno** muestra:
  - Número de guía único (`GR-AV-YYYYMMDD-NNNN`) y precinto.
  - Placa de furgón, conteo de parihuelas, temperatura promedio y tipo de conformidad.
  - Imagen decodificada de la **firma manuscrita** (`ivFirmaConstancia`) y leyenda `(firma manuscrita adjunta)`.
- [ ] Rotar a horizontal (`layout-land/activity_emitir_guia.xml`) → la constancia y la firma siguen visibles en la columna derecha.

### Bloque F — Sincronización Offline / Online y Manejo de 401 / 429 / 5xx (AGV-013)
- [ ] **Modo Offline:** activar **Modo Avión** en el teléfono. Registrar una medición térmica, conformidad y guía. Abrir **Cierre y Sincronización** (`CierreSincronizacionActivity`) y verificar que los registros aparecen en **Pendientes** (sin caerse ni perder datos).
- [ ] Presionar **Sincronizar ahora** en Modo Avión → WorkManager encola el trabajo esperando `NetworkType.CONNECTED` sin perder ningún registro.
- [ ] **Reconexión Online (200 OK):** desactivar Modo Avión con Mockoon activo y token JWT vigente → WorkManager procesa la cola, marca los registros como `SUBIDO`, actualiza contadores (`Pendientes = 0`, `Subidos = N`) y registra `HTTP 200 / EXITO` en `log_sincronizacion`.
- [ ] **Prueba 429 / 503 (Backoff):** configurar respuesta `429` o `503` por defecto en Mockoon, encolar un registro y sincronizar → marca `FALLIDO`, registra `429` (`ERROR_LIMITE`) o `503` (`ERROR_SERVIDOR`) en `log_sincronizacion` y programa reintento exponencial (`Result.retry()`). Al restaurar `200 OK` y pulsar **Reintentar fallidos**, el registro pasa a `SUBIDO`.
- [ ] **Prueba 401 (Sesión expirada sin perder cola):** dejar pendiente al menos 1 registro, activar respuesta `401` en Mockoon (o usar token expirado) y pulsar **Sincronizar ahora** →
  - La app limpia el token guardado y redirige automáticamente a `LoginActivity` mostrando el banner de **Sesión expirada (401)**.
  - Reingresar con un token JWT vigente, volver a `CierreSincronizacionActivity` y comprobar que **todos los registros siguen en la cola** (cero pérdida de datos) y se sincronizan al reintentar.
- [ ] Verificar vista horizontal (`layout-land/activity_cierre_sincronizacion.xml`).

### Bloque G — Reporte de Cierre Diario y Exportación CSV (AGV-014)
- [ ] Abrir **Reporte de Cierre Diario** (`ReporteCierreDiarioActivity`).
- [ ] Verificar que muestra los totales reales agregados desde SQLite (`SUM`/`GROUP BY`): total de jabas, kilos netos, parihuelas, monto de destajo, resumen por variedad/cuartel y tabla de destajo por operador.
- [ ] Presionar **Guardar cierre diario** → guarda `cierres_diarios` + `cierre_destajo_operador` y encola `CIERRE_DIARIO` en `cola_sincronizacion`.
- [ ] Presionar **Exportar CSV** → se abre el selector nativo de Android (`Intent.ACTION_SEND` + `Intent.createChooser`) con el archivo/contenido CSV listo para compartir por WhatsApp, correo o Drive.
- [ ] Verificar vista horizontal (`layout-land/activity_reporte_cierre_diario.xml`).

---

## 3. Criterio de Aprobación en Dispositivo Real
- Todos los ítems de los bloques A–G marcados sin cierres inesperados (`ANR` / `Crash`).
- Cero registros perdidos en `cola_sincronizacion` tras modo avión, cierres forzados de app o expiración HTTP `401`.
- Lectura de QR verificada en condición de baja iluminación y firma manuscrita legible en la constancia de guía.
