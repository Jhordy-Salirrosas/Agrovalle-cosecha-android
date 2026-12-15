# Contrato JSON de Sincronización ERP — AgroValle Cosecha (Sprint 3 / AGV-013)

Este documento define el contrato oficial de sincronización entre la aplicación Android **AgroValle Cosecha** (`ClienteSincronizacionHttp` + `SincronizacionCierreWorker`) y el backend/ERP corporativo.

La validación previa al envío está implementada en [`ContratoSincronizacionErp.kt`](../app/src/main/java/com/agrovalle/cosecha/data/remote/ContratoSincronizacionErp.kt). Ningún registro de `cola_sincronizacion` se envía por red si incumple las reglas de este contrato.

---

## 1. Endpoint y Método HTTP

| Propiedad | Valor |
| --- | --- |
| Método | `POST` |
| Ruta relativa | `/v1/cosecha/sincronizacion` |
| URL por defecto (configurable) | `https://api.agrovalle.local/v1/cosecha/sincronizacion` |
| Entorno Mockoon local | `http://10.0.2.2:3001/v1/cosecha/sincronizacion` (emulador) o `http://127.0.0.1:3001/v1/cosecha/sincronizacion` (dispositivo físico con `adb reverse tcp:3001 tcp:3001`) |
| Timeout conexión / lectura | `10 000 ms` / `15 000 ms` |

> **Seguridad:** No existen tokens ni credenciales reales embebidas en el código fuente. El token JWT se guarda en `AlmacenTokenJwtSeguro` (`EncryptedSharedPreferences` AES-256-GCM) al iniciar sesión.

---

## 2. Cabeceras HTTP Obligatorias

| Cabecera | Obligatoria | Valor esperado |
| --- | --- | --- |
| `Content-Type` | Sí | `application/json; charset=UTF-8` |
| `Accept` | Sí | `application/json` |
| `Authorization` | Sí (en entornos con autenticación) | `Bearer <token_jwt_vigente>` |
| `X-Tipo-Entidad` | Sí | Uno de: `DESPACHO`, `MEDICION_TERMICA`, `CONFORMIDAD`, `GUIA_DESPACHO`, `CIERRE_DIARIO` |
| `X-Version-Contrato` | Sí | `1.0` |

---

## 3. Estructura del Sobre JSON (`Request Body`)

Todas las peticiones usan el mismo sobre de nivel superior:

```json
{
  "versionContrato": "1.0",
  "tipoEntidad": "<TIPO_ENTIDAD>",
  "payload": { }
}
```

---

## 4. Payload por Tipo de Entidad

### 4.1 `DESPACHO`
| Campo | Tipo | Regla de validación |
| --- | --- | --- |
| `despachoId` | `long` | Entero positivo (`> 0`) |
| `placaFurgon` | `string` | No vacío |
| `operador` | `string` | No vacío |
| `estado` | `string` | No vacío (`EN_CARGA`, `EMITIDO`, `CERRADO`) |
| `conteoParihuelas` | `int` | Entero `>= 0` |

```json
{
  "versionContrato": "1.0",
  "tipoEntidad": "DESPACHO",
  "payload": {
    "despachoId": 12,
    "placaFurgon": "FURGON-01",
    "operador": "Capataz Virú",
    "estado": "EMITIDO",
    "conteoParihuelas": 4
  }
}
```

### 4.2 `MEDICION_TERMICA` (AGV-011)
| Campo | Tipo | Regla de validación |
| --- | --- | --- |
| `medicionId` | `long` | Entero positivo (`> 0`) |
| `placa` | `string` | No vacío |
| `codigoParihuela` | `string` | No vacío |
| `operador` | `string` | Opcional / texto del operador |
| `tempPunto1` | `double` | Rango `[-5.0, 45.0]` °C |
| `tempPunto2` | `double` | Rango `[-5.0, 45.0]` °C |
| `tempPunto3` | `double` | Rango `[-5.0, 45.0]` °C |
| `promedio` | `double` | Rango `[-5.0, 45.0]` °C |

```json
{
  "versionContrato": "1.0",
  "tipoEntidad": "MEDICION_TERMICA",
  "payload": {
    "medicionId": 101,
    "placa": "FURGON-01",
    "codigoParihuela": "PAR-2026-001",
    "operador": "Capataz Virú",
    "tempPunto1": 11.4,
    "tempPunto2": 12.0,
    "tempPunto3": 12.6,
    "promedio": 12.0
  }
}
```

### 4.3 `CONFORMIDAD` (AGV-012)
| Campo | Tipo | Regla de validación |
| --- | --- | --- |
| `conformidadId` | `long` | Entero positivo (`> 0`) |
| `placa` | `string` | No vacío |
| `operador` | `string` | Texto del operador |
| `conteoParihuelas` | `int` | Entero `>= 0` |
| `tipo` | `string` | `CONFORME_NORMAL` o `CONFORME_EXCEPCION` |
| `motivoExcepcion` | `string` | **Obligatorio y no vacío** cuando `tipo == "CONFORME_EXCEPCION"` |
| `firmaResponsable` | `string` | No vacío |
| `tieneFirma` | `boolean` | `true` si se adjuntó firma manuscrita Canvas/Base64 |

```json
{
  "versionContrato": "1.0",
  "tipoEntidad": "CONFORMIDAD",
  "payload": {
    "conformidadId": 45,
    "placa": "FURGON-01",
    "operador": "Capataz Virú",
    "conteoParihuelas": 4,
    "tipo": "CONFORME_EXCEPCION",
    "motivoExcepcion": "Furgón salió con 4 parihuelas por cierre anticipado de lote",
    "firmaResponsable": "Ing. Luis Paredes",
    "tieneFirma": true
  }
}
```

### 4.4 `GUIA_DESPACHO` (AGV-017)
| Campo | Tipo | Regla de validación |
| --- | --- | --- |
| `guiaId` | `long` | Entero positivo (`> 0`) |
| `numeroGuia` | `string` | No vacío (único, p. ej. `GR-AV-20261210-0001`) |
| `precinto` | `string` | No vacío |
| `placa` | `string` | No vacío |
| `operador` | `string` | Texto del operador |
| `conteoParihuelas` | `int` | Entero `>= 0` |
| `tempPromedio` | `double` | Rango `[-5.0, 45.0]` °C |
| `tipoConformidad` | `string` | `CONFORME_NORMAL` o `CONFORME_EXCEPCION` |
| `tieneFirma` | `boolean` | Indica si existe firma manuscrita adjunta |

```json
{
  "versionContrato": "1.0",
  "tipoEntidad": "GUIA_DESPACHO",
  "payload": {
    "guiaId": 77,
    "numeroGuia": "GR-AV-20261210-0001",
    "precinto": "PREC-9981",
    "placa": "FURGON-01",
    "operador": "Capataz Virú",
    "conteoParihuelas": 4,
    "tempPromedio": 12.0,
    "tipoConformidad": "CONFORME_NORMAL",
    "tieneFirma": true
  }
}
```

### 4.5 `CIERRE_DIARIO` (AGV-014)
| Campo | Tipo | Regla de validación |
| --- | --- | --- |
| `cierreId` | `long` | Entero positivo (`> 0`) |
| `fecha` | `string` | Formato ISO `YYYY-MM-DD` |
| `fundo` | `string` | Nombre del fundo |
| `jornada` | `string` | Jornada del turno |
| `totalJabas` | `int` | Entero `>= 0` |
| `kilos` | `double` | Numérico `>= 0.0` |
| `totalParihuelas` | `int` | Entero `>= 0` |
| `destajo` | `double` | Numérico `>= 0.0` |

```json
{
  "versionContrato": "1.0",
  "tipoEntidad": "CIERRE_DIARIO",
  "payload": {
    "cierreId": 9,
    "fecha": "2026-12-10",
    "fundo": "Fundo Principal Virú",
    "jornada": "Jornada Mañana (06:00 - 14:00)",
    "totalJabas": 240,
    "kilos": 720.5,
    "totalParihuelas": 4,
    "destajo": 1080.75
  }
}
```

---

## 5. Respuestas del ERP y Comportamiento de la App

| Código HTTP | Significado | `log_sincronizacion.resultado` | Estado en `cola_sincronizacion` | Acción en `SincronizacionCierreWorker` |
| --- | --- | --- | --- | --- |
| `200 OK` / `201 Created` | Registro aceptado por el ERP | `EXITO` | `SUBIDO` (`ultimo_error = NULL`) | `Result.success()` |
| `400` / `422` o error local de contrato | Payload inválido contra el esquema | `ERROR_CONTRATO` | `FALLIDO` | `Result.failure()` (no reintenta en bucle; el error local bloquea antes de abrir HTTP) |
| `401 Unauthorized` | Token JWT ausente, inválido o expirado | `ERROR_AUTH` | `FALLIDO` (**la cola NO se borra**) | Limpia token en `AlmacenTokenJwtSeguro`, retorna `Result.failure(salida_sesion_expirada = true)` y redirige a `LoginActivity` |
| `429 Too Many Requests` | Límite de tasa excedido (`Retry-After`) | `ERROR_LIMITE` | `FALLIDO` | `Result.retry()` con `BackoffPolicy.EXPONENTIAL` (hasta `MAX_REINTENTOS = 3`) |
| `500` / `502` / `503` / `504` | Error interno o indisponibilidad del ERP | `ERROR_SERVIDOR` | `FALLIDO` | `Result.retry()` con `BackoffPolicy.EXPONENTIAL` (hasta `MAX_REINTENTOS = 3`) |
| Sin red / timeout (`0`) | Sin conectividad o timeout de socket | `ERROR_RED` | `FALLIDO` | `Result.retry()` cuando WorkManager detecte `NetworkType.CONNECTED` |

### Ejemplos de cuerpos de respuesta

**200 OK**
```json
{
  "estado": "OK",
  "mensaje": "Registro sincronizado en ERP AgroValle",
  "idTransaccionErp": "ERP-SYNC-20261210-0001",
  "recibidoEn": "2026-12-10T14:35:00Z"
}
```

**401 Unauthorized**
```json
{
  "estado": "ERROR",
  "codigo": "TOKEN_EXPIRADO",
  "mensaje": "Token JWT inválido o expirado. Inicie sesión nuevamente."
}
```

**429 Too Many Requests** (Cabecera `Retry-After: 30`)
```json
{
  "estado": "ERROR",
  "codigo": "RATE_LIMIT_EXCEDIDO",
  "mensaje": "Demasiadas solicitudes de sincronización. Reintente en 30 segundos."
}
```

**503 Service Unavailable**
```json
{
  "estado": "ERROR",
  "codigo": "ERP_NO_DISPONIBLE",
  "mensaje": "Servicio ERP temporalmente en mantenimiento. Reintente con backoff."
}
```

---

## 6. Uso del Entorno Mockoon Listo para Importar

El archivo [`docs/agrovalle_erp_mockoon.json`](agrovalle_erp_mockoon.json) contiene un entorno completo de Mockoon listo para importar:

1. **Mockoon Desktop:** Menú *File → Open environment* y seleccionar `docs/agrovalle_erp_mockoon.json`. Presionar **Start** (puerto `3001`).
2. **Mockoon CLI:**
   ```bash
   npx @mockoon/cli start --data docs/agrovalle_erp_mockoon.json --port 3001
   ```
3. **Pruebas rápidas de escenarios en `POST /v1/cosecha/sincronizacion`:**
   - **200 OK:** enviar cabecera `Authorization: Bearer <cualquier_jwt_vigente>`.
   - **401 Unauthorized:** omitir cabecera `Authorization` o enviar `Authorization: Bearer expirado`.
   - **429 Too Many Requests:** agregar cabecera `X-Simular-Error: 429` (responde `429` + `Retry-After: 30`).
   - **503 Service Unavailable:** agregar cabecera `X-Simular-Error: 503`.
   - **500 Internal Server Error:** agregar cabecera `X-Simular-Error: 500`.
   - **400 Bad Request:** agregar cabecera `X-Simular-Error: 400`.
