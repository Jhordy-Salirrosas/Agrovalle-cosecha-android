# Diagrama de Base de Datos — Reporte de Cierre Diario y Destajo (AGV-014)

Este documento describe el modelo de datos y las agregaciones requeridas para el **reporte de cierre diario** y cálculo de **destajo por operador/jornalero** (AGV-014).

## Diagrama Entidad-Relación (ER)

```mermaid
erDiagram
    PARIHUELAS ||--o{ PESAJES : "agrupa"
    PARIHUELAS ||--o{ DESPACHO_PARIHUELAS : "se despacha en"
    DESPACHOS ||--o{ DESPACHO_PARIHUELAS : "incluye"
    DESPACHOS ||--o| GUIAS_DESPACHO : "emite"
    CIERRES_DIARIOS ||--o{ CIERRE_DESTAJO_OPERADOR : "consolida destajo"
    CIERRES_DIARIOS ||--o{ DESPACHOS : "cierra jornada"

    PARIHUELAS {
        INTEGER id PK
        TEXT codigo UK
        TEXT estado
        TEXT variedad
        TEXT cuartel
        TEXT clp
        TEXT cuadrilla
        INTEGER conteo_jabas
        INTEGER hora_inicio
        INTEGER hora_sellado
    }

    PESAJES {
        INTEGER id PK
        INTEGER parihuela_id FK
        TEXT jornalero
        INTEGER cantidad_jabas
        REAL peso_kg
        INTEGER fecha_hora
    }

    DESPACHOS {
        INTEGER id PK
        TEXT cierre_diario_id FK
        TEXT placa_furgon
        TEXT operador
        TEXT estado
        INTEGER fecha_inicio
        INTEGER fecha_cierre
    }

    DESPACHO_PARIHUELAS {
        INTEGER id PK
        INTEGER despacho_id FK
        INTEGER parihuela_id FK
        TEXT codigo_parihuela UK
        INTEGER fecha_hora_carga
    }

    GUIAS_DESPACHO {
        INTEGER id PK
        INTEGER despacho_id FK
        TEXT numero_guia UK
        TEXT numero_precinto
        INTEGER conteo_parihuelas
        REAL temp_promedio
        INTEGER fecha_hora_emision
    }

    CIERRES_DIARIOS {
        INTEGER id PK
        TEXT fecha_cierre UK "YYYY-MM-DD"
        TEXT fundo
        TEXT jornada
        TEXT operador_cierre
        INTEGER total_jabas
        REAL total_kilos_netos
        INTEGER total_parihuelas
        REAL total_monto_destajo
        INTEGER fecha_hora_generacion
        INTEGER sincronizado
    }

    CIERRE_DESTAJO_OPERADOR {
        INTEGER id PK
        INTEGER cierre_diario_id FK
        TEXT operador
        TEXT cuadrilla
        INTEGER total_jabas
        REAL total_kilos_netos
        INTEGER total_parihuelas
        REAL tarifa_kg
        REAL monto_destajo
    }
```

## Consultas `SUM` / `GROUP BY` requeridas en el DAO (Diego)

1. **Destajo consolidado por operador/jornalero en el rango del día:**
```sql
SELECT
    p.jornalero AS operador,
    COALESCE(pa.cuadrilla, '') AS cuadrilla,
    SUM(p.cantidad_jabas) AS total_jabas,
    SUM(p.peso_kg) AS total_kilos_netos,
    COUNT(DISTINCT p.parihuela_id) AS total_parihuelas
FROM pesajes p
INNER JOIN parihuelas pa ON pa.id = p.parihuela_id
WHERE p.fecha_hora BETWEEN :inicioDiaMs AND :finDiaMs
GROUP BY p.jornalero, pa.cuadrilla
ORDER BY p.jornalero ASC
```

2. **Totales generales del cierre diario (kilos, jabas y parihuelas selladas/despachadas):**
```sql
SELECT
    COALESCE(SUM(cantidad_jabas), 0) AS total_jabas,
    COALESCE(SUM(peso_kg), 0.0) AS total_kilos_netos,
    COUNT(DISTINCT parihuela_id) AS total_parihuelas
FROM pesajes
WHERE fecha_hora BETWEEN :inicioDiaMs AND :finDiaMs
```

3. **Resumen de kilos y jabas por variedad / cuartel del día (para auditoría de cierre):**
```sql
SELECT
    pa.variedad,
    pa.cuartel,
    SUM(p.cantidad_jabas) AS total_jabas,
    SUM(p.peso_kg) AS total_kilos_netos
FROM pesajes p
INNER JOIN parihuelas pa ON pa.id = p.parihuela_id
WHERE p.fecha_hora BETWEEN :inicioDiaMs AND :finDiaMs
GROUP BY pa.variedad, pa.cuartel
ORDER BY pa.cuartel ASC, pa.variedad ASC
```
