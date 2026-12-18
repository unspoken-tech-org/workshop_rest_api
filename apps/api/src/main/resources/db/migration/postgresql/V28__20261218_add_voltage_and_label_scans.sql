-- V28 - A1: device voltage and label scan log (WORKS-161). Additive only: nullable column,
-- expression index for serial lookups and a new table. Existing rows are not touched.

ALTER TABLE customer_devices
    ADD COLUMN voltage varchar(20) NULL
        CONSTRAINT ck_customer_devices_voltage
        CHECK (voltage IN ('V127', 'V220', 'BIVOLT', 'BATTERY_DC'));

CREATE INDEX ix_customer_devices_serial_number_normalized
    ON customer_devices (lower(trim(serial_number)));

CREATE TABLE label_scans (
    id                     uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    id_customer            int          NOT NULL,
    extracted              jsonb        NOT NULL,
    suggestion             jsonb        NOT NULL,
    llm_model              varchar(120) NOT NULL,
    latency_ms             int          NOT NULL,
    tokens_in              int          NULL,
    tokens_out             int          NULL,
    cost_micros            bigint       NULL,
    consumed_at            timestamptz  NULL,
    id_customer_device     int          NULL,
    saved_snapshot         jsonb        NULL,
    sample_saved_at        timestamptz  NULL,
    sample_sha256          char(64)     NULL,
    sample_size_bytes      int          NULL,
    sample_content_type    varchar(20)  NULL,
    sample_trigger_reason  varchar(30)  NULL,
    sample_quality_issue   varchar(20)  NULL,
    sample_expires_at      timestamptz  NULL,
    created_at             timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT fk_label_scans_customers
        FOREIGN KEY (id_customer) REFERENCES customers (id),
    CONSTRAINT fk_label_scans_customer_devices
        FOREIGN KEY (id_customer_device) REFERENCES customer_devices (id) ON DELETE SET NULL
);

CREATE INDEX ix_label_scans_created_at ON label_scans (created_at);
CREATE INDEX ix_label_scans_id_customer_device ON label_scans (id_customer_device);
CREATE INDEX ix_label_scans_sample_expires_at
    ON label_scans (sample_expires_at) WHERE sample_expires_at IS NOT NULL;
