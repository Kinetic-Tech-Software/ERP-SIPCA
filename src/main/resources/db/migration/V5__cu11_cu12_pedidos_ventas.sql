-- =====================================================================
-- Migración V5: MO_02 Gestión de Ventas
--   CU-11 Tomar Pedido  ·  CU-12 Modificar Pedido
-- =====================================================================

CREATE SEQUENCE IF NOT EXISTS seq_folio_pedido START WITH 1 INCREMENT BY 1;

CREATE TABLE IF NOT EXISTS pedido (
    id_pedido             BIGSERIAL     PRIMARY KEY,
    folio                 VARCHAR(20)   NOT NULL UNIQUE,
    estado                VARCHAR(20)   NOT NULL DEFAULT 'PENDIENTE_COBRO'
                          CHECK (estado IN ('PENDIENTE_COBRO', 'EN_COBRO', 'PAGADO', 'CANCELADO')),
    modalidad             VARCHAR(30)   NOT NULL
                          CHECK (modalidad IN ('MOSTRADOR', 'ENVIO', 'PREPARACION_MEDICAMENTO')),
    cliente_nombre        VARCHAR(120)  NULL,
    cliente_telefono      VARCHAR(20)   NULL,
    cliente_direccion     VARCHAR(255)  NULL,
    peso_total_kg         NUMERIC(12,3) NOT NULL DEFAULT 0 CHECK (peso_total_kg >= 0),
    total                 NUMERIC(14,2) NOT NULL DEFAULT 0 CHECK (total >= 0),
    id_usuario            BIGINT        NOT NULL,
    fecha_creacion        TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    id_usuario_modifico   BIGINT        NULL,
    fecha_modificacion    TIMESTAMP     NULL,
    CONSTRAINT fk_pedido_usuario     FOREIGN KEY (id_usuario)          REFERENCES usuario (id_usuario),
    CONSTRAINT fk_pedido_usuario_mod FOREIGN KEY (id_usuario_modifico) REFERENCES usuario (id_usuario)
);

CREATE INDEX IF NOT EXISTS idx_pedido_estado ON pedido (estado);
CREATE INDEX IF NOT EXISTS idx_pedido_fecha  ON pedido (fecha_creacion);

CREATE TABLE IF NOT EXISTS pedido_detalle (
    id_detalle      BIGSERIAL     PRIMARY KEY,
    id_pedido       BIGINT        NOT NULL,
    id_producto     BIGINT        NOT NULL,
    cantidad        NUMERIC(12,3) NOT NULL CHECK (cantidad > 0),
    precio_unitario NUMERIC(12,2) NOT NULL CHECK (precio_unitario >= 0),
    peso_kg         NUMERIC(12,3) NOT NULL DEFAULT 0 CHECK (peso_kg >= 0),
    subtotal        NUMERIC(14,2) NOT NULL CHECK (subtotal >= 0),
    CONSTRAINT fk_pedido_det_pedido   FOREIGN KEY (id_pedido)   REFERENCES pedido (id_pedido) ON DELETE CASCADE,
    CONSTRAINT fk_pedido_det_producto FOREIGN KEY (id_producto) REFERENCES producto (id_producto)
);

CREATE INDEX IF NOT EXISTS idx_pedido_det_pedido ON pedido_detalle (id_pedido);

-- Auditoría de pedidos: quién, qué y cuándo (creación y modificaciones)
CREATE TABLE IF NOT EXISTS bitacora_pedido (
    id_bitacora BIGSERIAL     PRIMARY KEY,
    id_pedido   BIGINT        NOT NULL,
    id_usuario  BIGINT        NOT NULL,
    accion      VARCHAR(20)   NOT NULL CHECK (accion IN ('CREACION', 'MODIFICACION')),
    detalle     VARCHAR(1000) NULL,
    fecha       TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_bitacora_pedido_pedido  FOREIGN KEY (id_pedido)  REFERENCES pedido (id_pedido),
    CONSTRAINT fk_bitacora_pedido_usuario FOREIGN KEY (id_usuario) REFERENCES usuario (id_usuario)
);

CREATE INDEX IF NOT EXISTS idx_bitacora_pedido_pedido ON bitacora_pedido (id_pedido, fecha DESC);
