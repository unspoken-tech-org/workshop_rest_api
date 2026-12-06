-- ==============================================================================
-- Script: mask_data_qa.sql
-- Purpose: Sensitive data anonymization (PII / LGPD), production API keys 
--          revocation, and dynamic injection of QA API keys from Infisical.
-- Usage:   psql -v ON_ERROR_STOP=1 -f mask_data_qa.sql   (requires schema V26+)
-- ==============================================================================

BEGIN;

-- 0. Guard: the script reads the V26 names; on an older dump fail loudly instead of
--    rolling back silently and leaving real data in QA.
DO $$
BEGIN
    IF to_regclass('service_orders') IS NULL THEN
        RAISE EXCEPTION 'mask_data_qa: dump anterior a V26; rode o Flyway antes de mascarar';
    END IF;
END $$;

-- 1. Temporary function to generate mathematically valid CPFs (Official DV algorithm)
CREATE OR REPLACE FUNCTION generate_valid_cpf(seq INT) RETURNS VARCHAR AS $$
DECLARE
    base_num BIGINT;
    base_str TEXT;
    d INT[];
    sum1 INT := 0;
    sum2 INT := 0;
    dv1 INT;
    dv2 INT;
    i INT;
BEGIN
    base_num := 100000000 + (seq % 899999999);
    base_str := LPAD(base_num::TEXT, 9, '0');
    
    FOR i IN 1..9 LOOP
        d[i] := CAST(SUBSTRING(base_str FROM i FOR 1) AS INT);
    END LOOP;
    
    -- Calculate First Check Digit (DV1)
    FOR i IN 1..9 LOOP
        sum1 := sum1 + d[i] * (11 - i);
    END LOOP;
    dv1 := 11 - (sum1 % 11);
    IF dv1 >= 10 THEN
        dv1 := 0;
    END IF;
    
    -- Calculate Second Check Digit (DV2)
    FOR i IN 1..9 LOOP
        sum2 := sum2 + d[i] * (12 - i);
    END LOOP;
    sum2 := sum2 + (dv1 * 2);
    dv2 := 11 - (sum2 % 11);
    IF dv2 >= 10 THEN
        dv2 := 0;
    END IF;
    
    RETURN SUBSTRING(base_str FROM 1 FOR 3) || '.' ||
           SUBSTRING(base_str FROM 4 FOR 3) || '.' ||
           SUBSTRING(base_str FROM 7 FOR 3) || '-' ||
           dv1::TEXT || dv2::TEXT;
END;
$$ LANGUAGE plpgsql;

-- 2. Temporary function to generate mathematically valid CNPJs (Official DV algorithm)
CREATE OR REPLACE FUNCTION generate_valid_cnpj(seq INT) RETURNS VARCHAR AS $$
DECLARE
    base_num BIGINT;
    base_str TEXT;
    d INT[];
    weights1 INT[] := ARRAY[5,4,3,2,9,8,7,6,5,4,3,2];
    weights2 INT[] := ARRAY[6,5,4,3,2,9,8,7,6,5,4,3];
    sum1 INT := 0;
    sum2 INT := 0;
    dv1 INT;
    dv2 INT;
    i INT;
BEGIN
    base_num := 100000000000 + (seq % 899999999999);
    base_str := LPAD(base_num::TEXT, 12, '0');

    FOR i IN 1..12 LOOP
        d[i] := CAST(SUBSTRING(base_str FROM i FOR 1) AS INT);
        sum1 := sum1 + d[i] * weights1[i];
    END LOOP;

    dv1 := 11 - (sum1 % 11);
    IF dv1 >= 10 THEN
        dv1 := 0;
    END IF;

    sum2 := dv1 * 2;
    FOR i IN 1..12 LOOP
        sum2 := sum2 + d[i] * weights2[i];
    END LOOP;

    dv2 := 11 - (sum2 % 11);
    IF dv2 >= 10 THEN
        dv2 := 0;
    END IF;

    RETURN SUBSTRING(base_str FROM 1 FOR 2) || '.' ||
           SUBSTRING(base_str FROM 3 FOR 3) || '.' ||
           SUBSTRING(base_str FROM 6 FOR 3) || '/' ||
           SUBSTRING(base_str FROM 9 FOR 4) || '-' ||
           dv1::TEXT || dv2::TEXT;
END;
$$ LANGUAGE plpgsql;

-- 3. Anonymize customers table with valid CPFs/CNPJs and formatted emails.
--    Rows whose original document had 14 characters are companies: they get a valid CNPJ and
--    gender NULL, matching the API rule (gender is only meaningful for a CPF).
UPDATE customers 
SET name = 'QA Customer ' || id,
    email = 'customer_' || id || '@qa.local',
    gender = CASE
                 WHEN length(regexp_replace(COALESCE(cpf, ''), '[^0-9A-Za-z]', '', 'g')) = 14
                     THEN NULL
                 ELSE gender
             END,
    cpf = CASE
              WHEN length(regexp_replace(COALESCE(cpf, ''), '[^0-9A-Za-z]', '', 'g')) = 14
                  THEN generate_valid_cnpj(id)
              ELSE generate_valid_cpf(id)
          END
WHERE email IS NOT NULL OR cpf IS NOT NULL;

-- 4. Anonymize phones table (Ensuring numeric DDD+Number format: '11999999999' for UNIQUE constraint)
UPDATE phones
SET number = '119' || LPAD((80000000 + (id % 9999999))::TEXT, 8, '0'),
    alias = 'QA Phone ' || id;

-- 5. Synchronize customer_contact with the main phone of the order's customer. Since V26
--    (WORKS-51) the order lives in service_orders and its customer comes from customer_devices.
UPDATE customer_contact cc
SET phone = p.number
FROM service_orders so
JOIN customer_devices cd ON cd.id = so.id_customer_device
JOIN customer_phones cp ON cp.id_customer = cd.id_customer
JOIN phones p ON p.id = cp.id_phone
WHERE cc.id_service_order = so.id AND cp.is_main = true;

-- Fallback for contacts whose customers do not have a main phone
UPDATE customer_contact cc
SET phone = p.number
FROM service_orders so
JOIN customer_devices cd ON cd.id = so.id_customer_device
JOIN customer_phones cp ON cp.id_customer = cd.id_customer
JOIN phones p ON p.id = cp.id_phone
WHERE cc.id_service_order = so.id AND (cc.phone IS NULL OR cc.phone NOT LIKE '119%');

-- 5b. Feature 24: regenerate the public OS tokens so production links never work in QA.
-- customer_devices.label/serial_number/physical_notes describe the equipment, not the customer,
-- and stay as they are. Requires a dump at V26 or later (run Flyway on older dumps first).
UPDATE service_orders SET public_token = gen_random_uuid();

-- 5c. D-14: customers.notes is free text written by the shop and may carry personal data,
--     so it is cleared instead of restored. Guarded so the script still runs on dumps taken
--     before V22.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM information_schema.columns
               WHERE table_name = 'customers' AND column_name = 'notes') THEN
        UPDATE customers SET notes = NULL WHERE notes IS NOT NULL;
    END IF;
END
$$;

-- 6. Revoke active session tokens and restored production API Keys
TRUNCATE TABLE refresh_tokens CASCADE;

UPDATE api_keys 
SET active = false,
    key_value = 'revoked_prod_key_' || id;

-- 7. Cleanup temporary document functions
DROP FUNCTION IF EXISTS generate_valid_cpf(INT);
DROP FUNCTION IF EXISTS generate_valid_cnpj(INT);

COMMIT;
