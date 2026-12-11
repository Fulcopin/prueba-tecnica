-- ============================================================================
-- Tabla de ventas
-- Ejecutar una vez sobre products_db (el backend usa ddl-auto=none).
-- ============================================================================

CREATE TABLE IF NOT EXISTS public.sales (
    id          bigserial      NOT NULL,
    product_id  integer        NOT NULL,
    quantity    integer        NOT NULL,
    unit_price  numeric(38, 2) NOT NULL,
    subtotal    numeric(38, 2) NOT NULL,
    iva         numeric(38, 2) NOT NULL,
    total       numeric(38, 2) NOT NULL,
    sold_at     timestamp(6)   NOT NULL,
    CONSTRAINT sales_pkey              PRIMARY KEY (id),
    CONSTRAINT sales_product_fk        FOREIGN KEY (product_id) REFERENCES public.products (id),
    CONSTRAINT sales_quantity_check    CHECK (quantity >= 1),
    CONSTRAINT sales_unit_price_check  CHECK (unit_price >= 0),
    CONSTRAINT sales_subtotal_check    CHECK (subtotal >= 0),
    CONSTRAINT sales_iva_check         CHECK (iva >= 0),
    CONSTRAINT sales_total_check       CHECK (total >= 0)
);

CREATE INDEX IF NOT EXISTS idx_sales_product_id ON public.sales (product_id);
CREATE INDEX IF NOT EXISTS idx_sales_sold_at    ON public.sales (sold_at);
