-- =====================================================================
-- Migración V6: MO_03 Gestión de Caja y Finanzas
--   CU-13 Abrir Turno de Caja
-- =====================================================================

CREATE TABLE IF NOT EXISTS turno_caja (
    id_turno       BIGSERIAL     PRIMARY KEY,
    id_usuario     BIGINT        NOT NULL,
    fondo_inicial  NUMERIC(12,2) NOT NULL CHECK (fondo_inicial >= 0),
    estado         VARCHAR(10)   NOT NULL DEFAULT 'ABIERTO' CHECK (estado IN ('ABIERTO', 'CERRADO')),
    fecha_apertura TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    fecha_cierre   TIMESTAMP     NULL,
    CONSTRAINT fk_turno_caja_usuario FOREIGN KEY (id_usuario) REFERENCES usuario (id_usuario)
);

-- Un cajero no puede tener más de un turno abierto (protege también contra doble clic / concurrencia)
CREATE UNIQUE INDEX IF NOT EXISTS ux_turno_caja_abierto_por_usuario
    ON turno_caja (id_usuario) WHERE estado = 'ABIERTO';

CREATE INDEX IF NOT EXISTS idx_turno_caja_fecha ON turno_caja (fecha_apertura);

-- Cajero de prueba (cajero / Admin#2026, mismo hash BCrypt que el usuario admin)
INSERT INTO usuario (nombre_completo, nombre_usuario, contrasena_hash, rol, activo)
VALUES ('Cajero de Prueba', 'cajero',
        '$2a$10$BCVcRh7pWds8r/TfLOfJTes/6rpaYr4WxXkpzzA8XPXbNuHd/l.ZW',
        'CAJERO', TRUE)
ON CONFLICT (nombre_usuario) DO NOTHING;
