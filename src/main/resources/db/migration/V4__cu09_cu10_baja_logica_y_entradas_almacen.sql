-- =====================================================================
-- Migración V4: soporte para CU-09 (Eliminar Producto - baja lógica)
--               y CU-10 (Registrar Entrada de Almacén) - MO_04
--   * La bitácora de producto admite la acción 'ENTRADA' (movimiento de inventario).
--   * Tablas de cabecera y detalle de entradas de almacén con folio único.
-- =====================================================================

-- 1. Bitácora: permitir la acción ENTRADA (ALTA, EDICION y BAJA ya existían en V3)
DO $$
DECLARE
    r RECORD;
BEGIN
    FOR r IN
        SELECT conname
        FROM pg_constraint
        WHERE conrelid = 'bitacora_producto'::regclass
          AND contype = 'c'
          AND pg_get_constraintdef(oid) ILIKE '%accion%'
    LOOP
        EXECUTE format('ALTER TABLE bitacora_producto DROP CONSTRAINT %I', r.conname);
    END LOOP;
END $$;
ALTER TABLE bitacora_producto
    ADD CONSTRAINT bitacora_producto_accion_check
    CHECK (accion IN ('ALTA', 'EDICION', 'BAJA', 'ENTRADA'));

-- 2. Secuencia para el folio único de recepción (ENT-000001, ENT-000002, ...)
CREATE SEQUENCE IF NOT EXISTS seq_folio_entrada_almacen START WITH 1 INCREMENT BY 1;

-- 3. Cabecera de la entrada de almacén
CREATE TABLE IF NOT EXISTS entrada_almacen (
    id_entrada      BIGSERIAL     PRIMARY KEY,
    folio           VARCHAR(20)   NOT NULL UNIQUE,
    proveedor       VARCHAR(120)  NOT NULL,
    folio_documento VARCHAR(60)   NOT NULL,
    fecha_recepcion DATE          NOT NULL,
    id_usuario      BIGINT        NOT NULL,
    total           NUMERIC(14,2) NOT NULL CHECK (total >= 0),
    fecha_registro  TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_entrada_almacen_usuario
        FOREIGN KEY (id_usuario) REFERENCES usuario (id_usuario)
);

-- 4. Detalle (una partida por producto recibido)
CREATE TABLE IF NOT EXISTS entrada_almacen_detalle (
    id_detalle     BIGSERIAL     PRIMARY KEY,
    id_entrada     BIGINT        NOT NULL,
    id_producto    BIGINT        NOT NULL,
    cantidad       NUMERIC(12,3) NOT NULL CHECK (cantidad > 0),
    costo_unitario NUMERIC(12,2) NOT NULL CHECK (costo_unitario > 0),
    subtotal       NUMERIC(14,2) NOT NULL CHECK (subtotal >= 0),
    CONSTRAINT fk_entrada_detalle_entrada
        FOREIGN KEY (id_entrada) REFERENCES entrada_almacen (id_entrada) ON DELETE CASCADE,
    CONSTRAINT fk_entrada_detalle_producto
        FOREIGN KEY (id_producto) REFERENCES producto (id_producto)
);

CREATE INDEX IF NOT EXISTS idx_entrada_detalle_entrada  ON entrada_almacen_detalle (id_entrada);
CREATE INDEX IF NOT EXISTS idx_entrada_detalle_producto ON entrada_almacen_detalle (id_producto);
