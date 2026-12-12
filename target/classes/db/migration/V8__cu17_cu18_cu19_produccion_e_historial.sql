-- =====================================================================
-- Migración V8: MO_05 Órdenes de Producción y Módulo de Reportes
--   CU-17 Consultar Tickets de Producción · CU-18 Marcar Pedido Listo
--   CU-19 Historial de Ventas y Cortes
-- =====================================================================

-- 1. orden_preparacion: nuevo estado CON_INCIDENCIA (CU-18 FA-001)
DO $$
DECLARE
    r RECORD;
BEGIN
    FOR r IN
        SELECT conname
        FROM pg_constraint
        WHERE conrelid = 'orden_preparacion'::regclass
          AND contype = 'c'
          AND pg_get_constraintdef(oid) ILIKE '%EN_PREPARACION%'
    LOOP
        EXECUTE format('ALTER TABLE orden_preparacion DROP CONSTRAINT %I', r.conname);
    END LOOP;
END $$;
ALTER TABLE orden_preparacion
    ADD CONSTRAINT orden_preparacion_estado_check
    CHECK (estado IN ('PENDIENTE', 'EN_PREPARACION', 'LISTA', 'ENTREGADA', 'CON_INCIDENCIA'));

-- 2. Incidencias de Producción (faltante físico o mercancía dañada)
CREATE TABLE IF NOT EXISTS incidencia_produccion (
    id_incidencia       BIGSERIAL    PRIMARY KEY,
    id_orden            BIGINT       NOT NULL,
    id_usuario          BIGINT       NOT NULL,
    motivo              VARCHAR(500) NOT NULL CHECK (char_length(btrim(motivo)) > 0),
    fecha               TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    atendida            BOOLEAN      NOT NULL DEFAULT FALSE,
    id_usuario_atencion BIGINT       NULL,
    fecha_atencion      TIMESTAMP    NULL,
    CONSTRAINT fk_incidencia_orden   FOREIGN KEY (id_orden)            REFERENCES orden_preparacion (id_orden),
    CONSTRAINT fk_incidencia_usuario FOREIGN KEY (id_usuario)          REFERENCES usuario (id_usuario),
    CONSTRAINT fk_incidencia_atencion FOREIGN KEY (id_usuario_atencion) REFERENCES usuario (id_usuario),
    CONSTRAINT ck_incidencia_atencion CHECK (
        (atendida = TRUE  AND fecha_atencion IS NOT NULL AND id_usuario_atencion IS NOT NULL) OR
        (atendida = FALSE AND fecha_atencion IS NULL)
    )
);
CREATE INDEX IF NOT EXISTS idx_incidencia_orden     ON incidencia_produccion (id_orden);
CREATE INDEX IF NOT EXISTS idx_incidencia_pendiente ON incidencia_produccion (atendida, fecha DESC);

-- 3. Bitácora de pedidos: acciones de Producción (RNF-06, RNF-09)
ALTER TABLE bitacora_pedido ALTER COLUMN accion TYPE VARCHAR(30);
DO $$
DECLARE
    r RECORD;
BEGIN
    FOR r IN
        SELECT conname
        FROM pg_constraint
        WHERE conrelid = 'bitacora_pedido'::regclass
          AND contype = 'c'
          AND pg_get_constraintdef(oid) ILIKE '%accion%'
    LOOP
        EXECUTE format('ALTER TABLE bitacora_pedido DROP CONSTRAINT %I', r.conname);
    END LOOP;
END $$;
ALTER TABLE bitacora_pedido
    ADD CONSTRAINT bitacora_pedido_accion_check
    CHECK (accion IN ('CREACION', 'MODIFICACION', 'INICIO_COBRO', 'LIBERACION_COBRO', 'COBRO', 'CANCELACION',
                      'PRODUCCION_LISTO', 'INCIDENCIA_PRODUCCION', 'INCIDENCIA_ATENDIDA'));

-- 4. Índices para las consultas del historial (CU-19)
CREATE INDEX IF NOT EXISTS idx_ticket_fecha        ON ticket (fecha DESC);
CREATE INDEX IF NOT EXISTS idx_turno_fecha_cierre  ON turno_caja (fecha_cierre DESC);
