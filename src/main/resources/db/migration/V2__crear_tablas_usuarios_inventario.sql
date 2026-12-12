-- =====================================================================
-- Migración V2: Tablas base para MO_01 (CU-02 a CU-05) y MO_04 (CU-06)
-- Adaptado a PostgreSQL 16
-- =====================================================================

-- 1. Tabla usuario
CREATE TABLE IF NOT EXISTS usuario (
    id_usuario        BIGSERIAL    PRIMARY KEY,
    nombre_completo   VARCHAR(100) NOT NULL,
    nombre_usuario    VARCHAR(50)  NOT NULL UNIQUE,
    contrasena_hash   VARCHAR(255) NOT NULL,
    rol               VARCHAR(30)  NOT NULL CHECK (rol IN ('ADMIN', 'VENDEDOR_VITRINA', 'CAJERO', 'CONTADOR', 'PRODUCCION')),
    activo            BOOLEAN      NOT NULL DEFAULT TRUE,
    intentos_fallidos INT          NOT NULL DEFAULT 0 CHECK (intentos_fallidos >= 0),
    bloqueado_hasta   TIMESTAMP    NULL,
    fecha_creacion    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_usuario_rol    ON usuario (rol);
CREATE INDEX IF NOT EXISTS idx_usuario_activo ON usuario (activo);

-- Usuario administrador inicial (admin / Admin#2026 en BCrypt) y vendedor de prueba
INSERT INTO usuario (nombre_completo, nombre_usuario, contrasena_hash, rol, activo)
VALUES
    ('Administrador del Sistema', 'admin',
     '$2a$10$BCVcRh7pWds8r/TfLOfJTes/6rpaYr4WxXkpzzA8XPXbNuHd/l.ZW',
     'ADMIN', TRUE),
    ('Vendedor de Prueba', 'vendedor',
     '$2a$10$BCVcRh7pWds8r/TfLOfJTes/6rpaYr4WxXkpzzA8XPXbNuHd/l.ZW',
     'VENDEDOR_VITRINA', TRUE)
ON CONFLICT (nombre_usuario) DO NOTHING;

-- 2. Tabla producto (MO_04)
CREATE TABLE IF NOT EXISTS producto (
    id_producto  BIGSERIAL     PRIMARY KEY,
    codigo       VARCHAR(30)   NOT NULL UNIQUE,
    nombre       VARCHAR(120)  NOT NULL,
    presentacion VARCHAR(60)   NOT NULL,
    tipo         VARCHAR(20)   NOT NULL CHECK (tipo IN ('ALIMENTO', 'MEDICAMENTO')),
    peso_kg      NUMERIC(8,3)  NULL     CHECK (peso_kg > 0),
    precio_venta NUMERIC(12,2) NOT NULL CHECK (precio_venta >= 0),
    activo       BOOLEAN       NOT NULL DEFAULT TRUE
);

-- 3. Tabla existencia (stock real por producto)
CREATE TABLE IF NOT EXISTS existencia (
    id_producto  BIGINT        PRIMARY KEY,
    cantidad     NUMERIC(12,3) NOT NULL DEFAULT 0 CHECK (cantidad >= 0),
    stock_minimo NUMERIC(12,3) NOT NULL DEFAULT 0 CHECK (stock_minimo >= 0),
    actualizado  TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_existencia_producto
        FOREIGN KEY (id_producto) REFERENCES producto (id_producto)
        ON DELETE CASCADE
);

-- Datos de prueba para CU-06 (activos, inactivos, alimentos, medicamentos y stock bajo)
INSERT INTO producto (codigo, nombre, presentacion, tipo, peso_kg, precio_venta, activo)
VALUES
    ('ALI-001', 'Alimento Balanceado Pollo Engorda', 'Costal 40 kg',  'ALIMENTO',    40.000, 480.00, TRUE),
    ('ALI-002', 'Alimento Cerdo Iniciador',          'Costal 25 kg',  'ALIMENTO',    25.000, 390.00, TRUE),
    ('ALI-003', 'Maíz Quebrado Premium',             'Costal 50 kg',  'ALIMENTO',    50.000, 520.00, TRUE),
    ('ALI-004', 'Alimento Ganado Lechero',           'Costal 40 kg',  'ALIMENTO',    40.000, 450.00, FALSE),
    ('MED-001', 'Ivermectina 1% Inyectable',         'Frasco 500 ml', 'MEDICAMENTO', NULL,   320.00, TRUE),
    ('MED-002', 'Complejo B Veterinario',            'Frasco 250 ml', 'MEDICAMENTO', NULL,   185.50, TRUE),
    ('MED-003', 'Oxitetraciclina LA',                'Frasco 100 ml', 'MEDICAMENTO', NULL,   210.00, TRUE)
ON CONFLICT (codigo) DO NOTHING;

INSERT INTO existencia (id_producto, cantidad, stock_minimo)
SELECT p.id_producto, v.cantidad, v.stock_minimo
FROM (VALUES
    ('ALI-001', 45.000, 10.000),
    ('ALI-002',  4.000, 10.000),
    ('ALI-003', 30.000,  8.000),
    ('ALI-004',  0.000,  5.000),
    ('MED-001', 15.000,  5.000),
    ('MED-002',  2.000,  5.000),
    ('MED-003', 12.000,  4.000)
) AS v(codigo, cantidad, stock_minimo)
JOIN producto p ON p.codigo = v.codigo
ON CONFLICT (id_producto) DO NOTHING;