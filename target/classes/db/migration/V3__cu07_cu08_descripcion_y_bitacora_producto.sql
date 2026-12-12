-- =====================================================================
-- Migración V3: soporte para CU-07 (Registrar Producto) y CU-08 (Editar Producto)
--   * Agrega la descripción del producto (campo requerido por CU-07 / CU-08).
--   * Crea la bitácora de auditoría de productos (AT-06): usuario ejecutor,
--     fecha y hora de cada alta / edición. Incluye 'BAJA' para que CU-09
--     pueda reutilizar la misma tabla sin otra migración.
-- =====================================================================

ALTER TABLE producto
    ADD COLUMN IF NOT EXISTS descripcion VARCHAR(255) NULL;

CREATE TABLE IF NOT EXISTS bitacora_producto (
    id_bitacora BIGSERIAL     PRIMARY KEY,
    id_producto BIGINT        NOT NULL,
    id_usuario  BIGINT        NOT NULL,
    accion      VARCHAR(20)   NOT NULL CHECK (accion IN ('ALTA', 'EDICION', 'BAJA')),
    detalle     VARCHAR(1000) NULL,
    fecha       TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_bitacora_producto_producto
        FOREIGN KEY (id_producto) REFERENCES producto (id_producto),
    CONSTRAINT fk_bitacora_producto_usuario
        FOREIGN KEY (id_usuario) REFERENCES usuario (id_usuario)
);

CREATE INDEX IF NOT EXISTS idx_bitacora_producto_producto ON bitacora_producto (id_producto, fecha DESC);
