-- =====================================================================
-- Migración V9: Módulo de Reportes
--   CU-20 Reporte Financiero: bitácora de auditoría de cada exportación (RNF-09)
-- =====================================================================
CREATE TABLE IF NOT EXISTS bitacora_reporte (
    id_bitacora    BIGSERIAL   PRIMARY KEY,
    id_usuario     BIGINT      NOT NULL,
    tipo           VARCHAR(25) NOT NULL CHECK (tipo IN ('VENTAS_CONSOLIDADAS', 'CORTES_CAJA')),
    formato        VARCHAR(5)  NOT NULL CHECK (formato IN ('PDF', 'XLSX')),
    fecha_inicio   DATE        NOT NULL,
    fecha_fin      DATE        NOT NULL,
    registros      INTEGER     NOT NULL CHECK (registros >= 0),
    fecha_emision  TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_bitacora_reporte_usuario FOREIGN KEY (id_usuario) REFERENCES usuario (id_usuario),
    CONSTRAINT ck_bitacora_reporte_rango CHECK (fecha_inicio <= fecha_fin)
);
CREATE INDEX IF NOT EXISTS idx_bitacora_reporte_fecha ON bitacora_reporte (fecha_emision DESC);
