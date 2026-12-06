-- V26 - Contracao da Feature 24 (WORKS-51): fim do dual-write e devices -> service_orders
--
-- A V20 separou o aparelho fisico (customer_devices) da OS (devices) e manteve, por compatibilidade
-- com a imagem anterior da API, as colunas legadas de cliente, tipo/marca/modelo e cores na OS,
-- mais um trigger que criava o aparelho quando uma OS chegava sem id_customer_device. A API agora
-- le esses dados so via customer_devices, entao esta migration:
--   1. remove o trigger/funcao de compatibilidade da V20;
--   2. remove as colunas legadas da OS (os indices da V15 sobre elas caem junto; os equivalentes
--      vivem em customer_devices desde a V20);
--   3. renomeia tabelas, colunas, sequences, constraints e indices para o vocabulario de OS.
--
-- Nenhum dado de negocio e alterado: so DDL. RENAME preserva linhas, ids, o valor atual das
-- sequences de identidade e as FKs (que referenciam OIDs, nao nomes). As OS abertas com data de
-- saida ficam como estao e nenhum CHECK novo e criado.

-- 0. Guardas ------------------------------------------------------------------------------------
-- Falha rapido se outra sessao segurar as tabelas, em vez de enfileirar a API atras do lock.
SET LOCAL lock_timeout = '5s';

-- O dual-write deveria manter as colunas legadas iguais a customer_devices. Se alguma OS divergir,
-- o DROP abaixo apagaria a unica copia do valor: aborta para decisao humana.
DO $$
DECLARE
    divergent integer;
BEGIN
    SELECT count(*) INTO divergent
    FROM devices d
    JOIN customer_devices cd ON cd.id = d.id_customer_device
    WHERE d.id_customer IS DISTINCT FROM cd.id_customer
       OR d.id_brand_model_type IS DISTINCT FROM cd.id_brand_model_type
       OR d.color_ids IS DISTINCT FROM cd.color_ids;
    IF divergent > 0 THEN
        RAISE EXCEPTION 'V26 abortada: % OS com cliente/catalogo/cores divergentes de customer_devices', divergent;
    END IF;
END $$;

-- 1. Compatibilidade da V20 ----------------------------------------------------------------------
DROP TRIGGER trg_devices_fill_customer_device ON devices;
DROP FUNCTION devices_fill_customer_device();

-- 2. Fim do dual-write --------------------------------------------------------------------------
ALTER TABLE devices
    DROP COLUMN id_customer,
    DROP COLUMN id_brand_model_type,
    DROP COLUMN color_ids;

-- 3. Renomeio ------------------------------------------------------------------------------------
-- 3.1 Ordem de servico
ALTER TABLE devices RENAME TO service_orders;
ALTER SEQUENCE devices_id_seq RENAME TO service_orders_id_seq;
ALTER TABLE service_orders RENAME CONSTRAINT devices_pkey TO service_orders_pkey;
ALTER TABLE service_orders RENAME CONSTRAINT chk_devices_budget_fee_non_negative
    TO chk_service_orders_budget_fee_non_negative;
ALTER TABLE service_orders RENAME CONSTRAINT chk_devices_service_value_non_negative
    TO chk_service_orders_service_value_non_negative;
ALTER TABLE service_orders RENAME CONSTRAINT chk_devices_status_valid
    TO chk_service_orders_status_valid;
ALTER TABLE service_orders RENAME CONSTRAINT chk_devices_departure_after_entry
    TO chk_service_orders_departure_after_entry;
ALTER TABLE service_orders RENAME CONSTRAINT chk_devices_warranty_days_non_negative
    TO chk_service_orders_warranty_days_non_negative;
ALTER TABLE service_orders RENAME CONSTRAINT fk_devices_customer_devices
    TO fk_service_orders_customer_devices;
ALTER TABLE service_orders RENAME CONSTRAINT fk_devices_origin_order
    TO fk_service_orders_origin_order;
ALTER TABLE service_orders RENAME CONSTRAINT fk_devices_technician
    TO fk_service_orders_technician;
ALTER TABLE service_orders RENAME CONSTRAINT uq_devices_public_token
    TO uq_service_orders_public_token;
ALTER INDEX ix_devices_id_technician RENAME TO ix_service_orders_id_technician;
ALTER INDEX ix_devices_last_viewed_at RENAME TO ix_service_orders_last_viewed_at;
ALTER INDEX ix_devices_id_customer_device RENAME TO ix_service_orders_id_customer_device;
ALTER INDEX ix_devices_id_origin_order RENAME TO ix_service_orders_id_origin_order;
ALTER INDEX idx_devices_one_open_order_per_customer_device
    RENAME TO idx_service_orders_one_open_order_per_customer_device;

-- 3.2 Historico da OS
ALTER TABLE device_history RENAME TO service_order_history;
ALTER TABLE service_order_history RENAME COLUMN id_device TO id_service_order;
ALTER SEQUENCE device_history_id_seq RENAME TO service_order_history_id_seq;
ALTER TABLE service_order_history RENAME CONSTRAINT device_history_pkey
    TO service_order_history_pkey;
ALTER TABLE service_order_history RENAME CONSTRAINT fk_device_history_devices
    TO fk_service_order_history_service_orders;
ALTER INDEX ix_device_history_id_device RENAME TO ix_service_order_history_id_service_order;
ALTER INDEX ix_device_history_history_date RENAME TO ix_service_order_history_history_date;
ALTER INDEX ix_device_history_device_field_date
    RENAME TO ix_service_order_history_order_field_date;

-- 3.3 Pagamentos
ALTER TABLE payments RENAME COLUMN id_device TO id_service_order;
ALTER TABLE payments RENAME CONSTRAINT fk_payments_devices TO fk_payments_service_orders;
ALTER INDEX ix_payments_id_device RENAME TO ix_payments_id_service_order;

-- 3.4 Contatos com o cliente
ALTER TABLE customer_contact RENAME COLUMN id_device TO id_service_order;
ALTER TABLE customer_contact RENAME CONSTRAINT fk_customer_contact_devices
    TO fk_customer_contact_service_orders;
ALTER INDEX ix_customer_contact_id_device_last_contact
    RENAME TO ix_customer_contact_id_service_order_last_contact;

-- 3.5 Acessorios da OS
ALTER TABLE service_order_accessories RENAME CONSTRAINT fk_service_order_accessories_devices
    TO fk_service_order_accessories_service_orders;
