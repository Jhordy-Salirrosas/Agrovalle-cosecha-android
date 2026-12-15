# Diagrama de Base de Datos — Sincronización y Cierre de Turno (AGV-013)

Este documento describe el modelo relacional propuesto para la **migración v3 de Room** que respaldará el cierre de turno, la cola de sincronización offline-first y los registros de despacho del Sprint 3 (AGV-010, AGV-011, AGV-012, AGV-017 y AGV-013).

## Diagrama Entidad-Relación (ER)

```mermaid
erDiagram
    PARIHUELAS ||--o{ DESPACHO_PARIHUELAS : "se carga en"
    DESPACHOS ||--o{ DESPACHO_PARIHUELAS : "contiene"
    DESPACHOS ||--o{ MEDICIONES_TERMICAS : "registra 3 puntos"
    DESPACHOS ||--o| CONFORMIDADES_DESPACHO : "cierra con"
    DESPACHOS ||--o| GUIAS_DESPACHO : "emite"
    COLA_SINCRONIZACION ||--o{ LOG_SINCRONIZACION : "audita intentos"

    PARIHUELAS {
        INTEGER id PK
        TEXT codigo UK
        TEXT estado "ABIERTA | RETENIDA_CALIDAD | SELLADA | SELLADA_ANTICIPADA | DESPACHADA"
        TEXT variedad
        TEXT cuartel
        INTEGER conteo_jabas
    }

    DESPACHOS {
        INTEGER id PK
        TEXT placa_furgon
        TEXT operador
        TEXT estado "EN_CARGA | FINALIZADO | EMITIDO"
        INTEGER fecha_inicio
        INTEGER fecha_cierre
        INTEGER sincronizado
    }

    DESPACHO_PARIHUELAS {
        INTEGER id PK
        INTEGER despacho_id FK
        INTEGER parihuela_id FK
        TEXT codigo_parihuela UK
        INTEGER fecha_hora_carga
    }

    MEDICIONES_TERMICAS {
        INTEGER id PK
        INTEGER despacho_id FK
        TEXT placa_furgon
        TEXT codigo_parihuela
        REAL temp_punto_1
        REAL temp_punto_2
        REAL temp_punto_3
        REAL temp_promedio
        INTEGER fecha_hora_registro
        INTEGER sincronizado
    }

    CONFORMIDADES_DESPACHO {
        INTEGER id PK
        INTEGER despacho_id FK
        TEXT placa_furgon
        TEXT tipo_conformidad "CONFORME_NORMAL | CONFORME_EXCEPCION"
        TEXT motivo_excepcion
        TEXT firma_responsable
        INTEGER fecha_hora_conformidad
        INTEGER sincronizado
    }

    GUIAS_DESPACHO {
        INTEGER id PK
        INTEGER despacho_id FK
        TEXT numero_guia UK
        TEXT numero_precinto
        TEXT placa_furgon
        INTEGER conteo_parihuelas
        REAL temp_promedio
        INTEGER fecha_hora_emision
        INTEGER sincronizado
    }

    COLA_SINCRONIZACION {
        INTEGER id PK
        TEXT tipo_entidad "DESPACHO | MEDICION_TERMICA | CONFORMIDAD | GUIA_DESPACHO"
        INTEGER entidad_id
        TEXT referencia_legible
        TEXT payload_json
        TEXT estado "PENDIENTE | SUBIDO | FALLIDO"
        INTEGER intentos
        TEXT ultimo_error
        INTEGER fecha_creacion
        INTEGER fecha_actualizacion
    }

    LOG_SINCRONIZACION {
        INTEGER id PK
        INTEGER cola_id FK
        INTEGER codigo_http
        TEXT resultado "EXITO | ERROR_RED | ERROR_AUTH | ERROR_SERVIDOR"
        TEXT detalle
        INTEGER fecha_intento
    }
```

## Ciclo de estados de un registro en `cola_sincronizacion`

```mermaid
stateDiagram-v2
    [*] --> PENDIENTE : Registro local offline
    PENDIENTE --> SUBIDO : Envío HTTP/JWT exitoso (2xx)
    PENDIENTE --> FALLIDO : Error de red o servidor
    FALLIDO --> PENDIENTE : Reintentar fallidos (AGV-013 / WorkManager)
    FALLIDO --> SUBIDO : Reintento exitoso (2xx)
    SUBIDO --> [*]
```

## Notas de integración del equipo (Sprint 3)
- **Diego (Room migración v2/v3):** implementa las entidades y DAOs (`cola_sincronizacion` y `log_sincronizacion`).
- **Angello (Red JSON/JWT):** consume `payload_json` de los registros `PENDIENTE` y actualiza el estado a `SUBIDO` o `FALLIDO` con `ultimo_error`.
- **Sebastian (WorkManager):** programa el reintento automático en segundo plano cuando vuelva la conectividad.
- **Esta rama (`feature/sprint-3-despacho`):** expone la pantalla `CierreSincronizacionActivity` y `CierreSincronizacionViewModel` detrás de la interfaz `SincronizacionRepositorio`.
