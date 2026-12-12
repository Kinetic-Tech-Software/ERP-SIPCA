-- =====================================================================
-- Migración V7: MO_03 Gestión de Caja y Finanzas
--   CU-14 Consultar Pedidos Pendientes · CU-15 Procesar Cobro · CU-16 Corte de Caja
-- Tablas según el modelo documentado (pago, ticket, movimiento_inventario,
-- orden_preparacion), adaptadas a PostgreSQL.
-- =====================================================================

-- 1. Pedido: quién lo tomó para cobro (EN_COBRO), pago y cancelación
ALTER TABLE pedido ADD COLUMN IF NOT EXISTS id_usuario_cobro   BIGINT       NULL;
ALTER TABLE pedido ADD COLUMN IF NOT EXISTS motivo_cancelacion VARCHAR(255) NULL;
ALTER TABLE pedido ADD COLUMN IF NOT EXISTS fecha_pago         TIMESTAMP    NULL;
ALTER TABLE pedido ADD COLUMN IF NOT EXISTS fecha_cancelacion  TIMESTAMP    NULL;

ALTER TABLE pedido DROP CONSTRAINT IF EXISTS fk_pedido_usuario_cobro;
ALTER TABLE pedido
    ADD CONSTRAINT fk_pedido_usuario_cobro
    FOREIGN KEY (id_usuario_cobro) REFERENCES usuario (id_usuario);

-- 2. Bitácora de pedidos: nuevas acciones de caja (RNF-09)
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
    CHECK (accion IN ('CREACION', 'MODIFICACION', 'INICIO_COBRO', 'LIBERACION_COBRO', 'COBRO', 'CANCELACION'));

-- 3. Turno de caja: cuadre final guardado al cerrar el turno (CU-16)
ALTER TABLE turno_caja ADD COLUMN IF NOT EXISTS total_efectivo        NUMERIC(14,2) NULL;
ALTER TABLE turno_caja ADD COLUMN IF NOT EXISTS total_tarjeta         NUMERIC(14,2) NULL;
ALTER TABLE turno_caja ADD COLUMN IF NOT EXISTS total_transferencia   NUMERIC(14,2) NULL;
ALTER TABLE turno_caja ADD COLUMN IF NOT EXISTS retiros_devoluciones  NUMERIC(14,2) NULL;
ALTER TABLE turno_caja ADD COLUMN IF NOT EXISTS efectivo_esperado     NUMERIC(14,2) NULL;
ALTER TABLE turno_caja ADD COLUMN IF NOT EXISTS efectivo_contado      NUMERIC(14,2) NULL CHECK (efectivo_contado >= 0);
ALTER TABLE turno_caja ADD COLUMN IF NOT EXISTS diferencia            NUMERIC(14,2) NULL;

-- 4. Folio consecutivo del ticket de compra (T-000001, T-000002, ...)
CREATE SEQUENCE IF NOT EXISTS seq_folio_ticket START WITH 1 INCREMENT BY 1;

-- 5. Pago: una fila por método de pago usado en el cobro de un pedido
--    monto          = importe aplicado a la venta (sin el cambio)
--    monto_recibido = lo que entregó el cliente (en efectivo puede ser mayor que monto)
CREATE TABLE IF NOT EXISTS pago (
    id_pago        BIGSERIAL     PRIMARY KEY,
    id_pedido      BIGINT        NOT NULL,
    id_turno       BIGINT        NOT NULL,
    metodo         VARCHAR(15)   NOT NULL CHECK (metodo IN ('EFECTIVO', 'TARJETA', 'TRANSFERENCIA')),
    monto          NUMERIC(12,2) NOT NULL CHECK (monto > 0),
    monto_recibido NUMERIC(12,2) NOT NULL CHECK (monto_recibido >= monto),
    fecha          TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_pago_pedido FOREIGN KEY (id_pedido) REFERENCES pedido (id_pedido),
    CONSTRAINT fk_pago_turno  FOREIGN KEY (id_turno)  REFERENCES turno_caja (id_turno)
);
CREATE INDEX IF NOT EXISTS idx_pago_pedido ON pago (id_pedido);
CREATE INDEX IF NOT EXISTS idx_pago_turno  ON pago (id_turno);

-- 6. Ticket / Nota de compra (un ticket por pedido pagado)
CREATE TABLE IF NOT EXISTS ticket (
    id_ticket      BIGSERIAL     PRIMARY KEY,
    folio          VARCHAR(12)   NOT NULL UNIQUE,
    id_pedido      BIGINT        NOT NULL UNIQUE,
    id_turno       BIGINT        NOT NULL,
    id_cajero      BIGINT        NOT NULL,
    fecha          TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    subtotal       NUMERIC(14,2) NOT NULL CHECK (subtotal >= 0),
    impuestos      NUMERIC(14,2) NOT NULL CHECK (impuestos >= 0),
    total          NUMERIC(14,2) NOT NULL CHECK (total >= 0),
    monto_recibido NUMERIC(14,2) NOT NULL CHECK (monto_recibido >= 0),
    cambio         NUMERIC(14,2) NOT NULL DEFAULT 0 CHECK (cambio >= 0),
    CONSTRAINT fk_ticket_pedido FOREIGN KEY (id_pedido) REFERENCES pedido (id_pedido),
    CONSTRAINT fk_ticket_turno  FOREIGN KEY (id_turno)  REFERENCES turno_caja (id_turno),
    CONSTRAINT fk_ticket_cajero FOREIGN KEY (id_cajero) REFERENCES usuario (id_usuario)
);
CREATE INDEX IF NOT EXISTS idx_ticket_turno ON ticket (id_turno);

-- 7. Movimientos de inventario (salida por venta al confirmar el cobro, RF-13)
CREATE TABLE IF NOT EXISTS movimiento_inventario (
    id_movimiento BIGSERIAL     PRIMARY KEY,
    id_producto   BIGINT        NOT NULL,
    tipo          VARCHAR(15)   NOT NULL CHECK (tipo IN ('ENTRADA', 'SALIDA_VENTA', 'AJUSTE')),
    cantidad      NUMERIC(12,3) NOT NULL CHECK (cantidad > 0),
    id_pedido     BIGINT        NULL,
    fecha         TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_mov_producto FOREIGN KEY (id_producto) REFERENCES producto (id_producto),
    CONSTRAINT fk_mov_pedido   FOREIGN KEY (id_pedido)   REFERENCES pedido (id_pedido),
    CONSTRAINT ck_mov_venta_con_pedido CHECK (tipo <> 'SALIDA_VENTA' OR id_pedido IS NOT NULL)
);
CREATE INDEX IF NOT EXISTS idx_mov_producto ON movimiento_inventario (id_producto, fecha DESC);

-- 8. Orden de preparación / remisión para Producción (RF-18, RF-29); la consume MO_05
CREATE TABLE IF NOT EXISTS orden_preparacion (
    id_orden       BIGSERIAL   PRIMARY KEY,
    id_pedido      BIGINT      NOT NULL UNIQUE,
    id_responsable BIGINT      NULL,
    estado         VARCHAR(20) NOT NULL DEFAULT 'PENDIENTE'
                   CHECK (estado IN ('PENDIENTE', 'EN_PREPARACION', 'LISTA', 'ENTREGADA')),
    fecha_creacion TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    fecha_entrega  TIMESTAMP   NULL,
    CONSTRAINT fk_orden_pedido      FOREIGN KEY (id_pedido)      REFERENCES pedido (id_pedido),
    CONSTRAINT fk_orden_responsable FOREIGN KEY (id_responsable) REFERENCES usuario (id_usuario),
    CONSTRAINT ck_orden_entrega CHECK (
        (estado = 'ENTREGADA' AND fecha_entrega IS NOT NULL) OR
        (estado <> 'ENTREGADA' AND fecha_entrega IS NULL)
    )
);
CREATE INDEX IF NOT EXISTS idx_orden_estado ON orden_preparacion (estado);
