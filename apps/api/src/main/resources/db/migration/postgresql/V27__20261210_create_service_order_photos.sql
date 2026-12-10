-- F2: photos on the service order (WORKS-105). Additive only: new table plus a nullable
-- author column on the history. Existing rows are not touched.

CREATE TABLE service_order_photos (
    id                   bigserial    PRIMARY KEY,
    id_service_order     int          NOT NULL,
    category             varchar(20)  NOT NULL,
    status               varchar(20)  NOT NULL,
    photo_uuid           uuid         NOT NULL,
    storage_key          varchar(255) NOT NULL,
    thumbnail_key        varchar(255) NOT NULL,
    content_type         varchar(50)  NOT NULL,
    size_bytes           int          NOT NULL,
    thumbnail_size_bytes int          NOT NULL,
    width                int          NOT NULL,
    height               int          NOT NULL,
    id_technician        int          NOT NULL,
    created_at           timestamptz  NOT NULL DEFAULT now(),
    confirmed_at         timestamptz,
    CONSTRAINT fk_service_order_photos_service_orders FOREIGN KEY (id_service_order)
        REFERENCES service_orders (id) ON DELETE CASCADE,
    CONSTRAINT fk_service_order_photos_technicians FOREIGN KEY (id_technician)
        REFERENCES technicians (id),
    CONSTRAINT uq_service_order_photos_photo_uuid UNIQUE (photo_uuid),
    CONSTRAINT ck_service_order_photos_category
        CHECK (category IN ('ENTRADA', 'DEFEITO', 'PRONTO')),
    CONSTRAINT ck_service_order_photos_status CHECK (status IN ('PENDING', 'CONFIRMED')),
    CONSTRAINT ck_service_order_photos_content_type
        CHECK (content_type IN ('image/webp', 'image/jpeg')),
    CONSTRAINT ck_service_order_photos_size_bytes CHECK (size_bytes > 0 AND size_bytes <= 2097152),
    CONSTRAINT ck_service_order_photos_thumbnail_size_bytes
        CHECK (thumbnail_size_bytes > 0 AND thumbnail_size_bytes <= 204800),
    CONSTRAINT ck_service_order_photos_dimensions CHECK (width > 0 AND height > 0)
);

CREATE INDEX ix_service_order_photos_order_status
    ON service_order_photos (id_service_order, status);
CREATE INDEX ix_service_order_photos_status_created_at
    ON service_order_photos (status, created_at);

-- Optional author of a history entry; legacy rows stay NULL.
ALTER TABLE service_order_history ADD COLUMN id_technician int;
ALTER TABLE service_order_history
    ADD CONSTRAINT fk_service_order_history_technicians FOREIGN KEY (id_technician)
        REFERENCES technicians (id);
CREATE INDEX ix_service_order_history_id_technician ON service_order_history (id_technician);
