-- Órdenes B2B del agente de correo y su bitácora de eventos.
-- Etapas: 1 Recibida · 2 En revisión · 3 Aprobada · 4 En ERP
CREATE TABLE IF NOT EXISTS orders (
    id BIGSERIAL PRIMARY KEY,
    email_id BIGINT REFERENCES emails(id),
    customer_email VARCHAR(255),
    product_id BIGINT REFERENCES products(id),
    product_name VARCHAR(255),
    quantity INTEGER NOT NULL,
    unit_price NUMERIC(38, 2) NOT NULL,
    subtotal NUMERIC(38, 2) NOT NULL,
    iva NUMERIC(38, 2) NOT NULL,
    total NUMERIC(38, 2) NOT NULL,
    stage INTEGER NOT NULL DEFAULT 2,
    status VARCHAR(40) NOT NULL DEFAULT 'PENDIENTE_APROBACION',
    guardian_status VARCHAR(20),
    sale_id BIGINT REFERENCES sales(id),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP,
    approved_at TIMESTAMP,
    approved_by VARCHAR(80)
);

CREATE INDEX IF NOT EXISTS idx_orders_email_id ON orders(email_id);
CREATE INDEX IF NOT EXISTS idx_orders_status ON orders(status);

CREATE TABLE IF NOT EXISTS order_events (
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    event_type VARCHAR(40) NOT NULL,
    from_stage INTEGER,
    to_stage INTEGER,
    actor VARCHAR(40) NOT NULL,
    detail TEXT,
    created_at TIMESTAMP NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_order_events_order_id ON order_events(order_id);
