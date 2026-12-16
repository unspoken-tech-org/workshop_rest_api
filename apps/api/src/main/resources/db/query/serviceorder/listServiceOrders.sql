-- Service order list and search (decision 10, rule of 01/12). ServiceOrderSearchQuery
-- classifies q and sets at most one kind of lookup:
--   :ORDER_ID / :CUSTOMER_DEVICE_ID  exact OS / AP id;
--   :PHONE_SUFFIX                    8-9 digits: a customer phone ending with them;
--   :PHONE_FULL / :DOCUMENT          a phone equal to the digits or the exact CPF/CNPJ (either);
--   :TEXT_QUERY                      each word fuzzy over customer name, type and brand.
-- Model, label and serial number are not searchable. Stored phones and documents are compared
-- without punctuation. The structured filters mirror the physical-device filters plus technician
-- and the operational alert filter (same criteria and thresholds as
-- serviceorder/operationalAlerts.sql).
SELECT o.id,
       'OS-' || o.id AS code,
       cd.id AS customer_device_id,
       'AP-' || cd.id AS customer_device_code,
       cu.id AS customer_id,
       cu.name AS customer_name,
       ty.type, b.brand, m.model,
       cd.label, cd.serial_number,
       o.device_status AS status,
       o.problem,
       o.budget_fee,
       o.service_value,
       o.has_urgency AS urgency,
       o.is_revision AS revision,
       o.id_technician AS technician_id,
       t.technician_name,
       o.entry_date,
       o.departure_date,
       o.warranty_days,
       CASE WHEN o.departure_date IS NOT NULL AND COALESCE(o.warranty_days, 0) > 0
            THEN o.departure_date::date + o.warranty_days END AS warranty_until,
       COALESCE(o.departure_date IS NOT NULL AND COALESCE(o.warranty_days, 0) > 0
                AND CURRENT_DATE <= o.departure_date::date + o.warranty_days, false) AS in_warranty,
       COUNT(*) OVER () AS total_count
FROM service_orders o
JOIN customer_devices cd ON cd.id = o.id_customer_device
JOIN customers cu ON cu.id = cd.id_customer
JOIN brands_models_types bmt ON bmt.id = cd.id_brand_model_type
JOIN brands b ON b.id = bmt.id_brand
JOIN models m ON m.id = bmt.id_model
JOIN "types" ty ON ty.id = bmt.id_type
LEFT JOIN technicians t ON t.id = o.id_technician
WHERE (COALESCE(array_length(:STATUS::text[], 1), 0) = 0 OR o.device_status = ANY(:STATUS::text[]))
  AND (:TECHNICIAN_ID::int IS NULL OR o.id_technician = :TECHNICIAN_ID::int)
  AND (:HAS_URGENCY::boolean IS NULL OR o.has_urgency = :HAS_URGENCY::boolean)
  AND (:HAS_REVISION::boolean IS NULL OR o.is_revision = :HAS_REVISION::boolean)
  AND (COALESCE(array_length(:DEVICE_TYPES::int[], 1), 0) = 0 OR ty.id = ANY(:DEVICE_TYPES::int[]))
  AND (COALESCE(array_length(:DEVICE_BRANDS::int[], 1), 0) = 0 OR b.id = ANY(:DEVICE_BRANDS::int[]))
  AND (:INITIAL_ENTRY_DATE::date IS NULL OR o.entry_date >= :INITIAL_ENTRY_DATE::date)
  AND (:FINAL_ENTRY_DATE::date IS NULL OR o.entry_date < :FINAL_ENTRY_DATE::date + 1)
  AND (:INITIAL_DEPARTURE_DATE::date IS NULL
       OR (o.device_status IN ('ENTREGUE', 'DESCARTADO')
           AND COALESCE(
                  o.departure_date::date,
                  (SELECT MAX(h.history_date)::date
                   FROM service_order_history h
                   WHERE h.id_service_order = o.id
                     AND h.field_name = 'device_status'
                     AND h.new_value IN ('ENTREGUE', 'DESCARTADO'))
              ) >= :INITIAL_DEPARTURE_DATE::date))
  AND (:FINAL_DEPARTURE_DATE::date IS NULL
       OR (o.device_status IN ('ENTREGUE', 'DESCARTADO')
           AND COALESCE(
                  o.departure_date::date,
                  (SELECT MAX(h.history_date)::date
                   FROM service_order_history h
                   WHERE h.id_service_order = o.id
                     AND h.field_name = 'device_status'
                     AND h.new_value IN ('ENTREGUE', 'DESCARTADO'))
              ) <= :FINAL_DEPARTURE_DATE::date))
  AND (:ALERT::text IS NULL
       OR (:ALERT::text = 'READY_AWAITING_PICKUP'
           AND o.device_status = 'PRONTO'
           AND o.departure_date IS NULL
           AND COALESCE(
                   (SELECT MAX(h.history_date)
                    FROM service_order_history h
                    WHERE h.id_service_order = o.id
                      AND h.field_name = 'device_status'
                      AND h.new_value = 'PRONTO'),
                   o.last_update,
                   o.created_at)
               < CURRENT_TIMESTAMP - make_interval(days => :READY_DAYS::int))
       OR (:ALERT::text = 'WITHOUT_CONTACT'
           AND o.device_status IN ('AGUARDANDO', 'NAO_APROVADO')
           AND COALESCE(
                   (SELECT MAX(cc.last_contact)
                    FROM customer_contact cc
                    WHERE cc.id_service_order = o.id
                      AND cc.delivery_status <> 'FAILED'),
                   o.entry_date)
               < CURRENT_TIMESTAMP - make_interval(days => :NO_CONTACT_DAYS::int))
       OR (:ALERT::text = 'NEEDS_ATTENTION'
           AND o.device_status NOT IN ('ENTREGUE', 'DESCARTADO')
           AND (o.has_urgency = TRUE OR o.is_revision = TRUE)))
  AND (:ORDER_ID::int IS NULL OR o.id = :ORDER_ID::int)
  AND (:CUSTOMER_DEVICE_ID::int IS NULL OR cd.id = :CUSTOMER_DEVICE_ID::int)
  AND (:PHONE_SUFFIX::text IS NULL
       OR EXISTS (SELECT 1
                  FROM customer_phones cp
                  JOIN phones p ON p.id = cp.id_phone
                  WHERE cp.id_customer = cu.id
                    AND regexp_replace(p.number, '\D', '', 'g') LIKE '%' || :PHONE_SUFFIX::text))
  AND ((:PHONE_FULL::text IS NULL AND :DOCUMENT::text IS NULL)
       OR (:PHONE_FULL::text IS NOT NULL
           AND EXISTS (SELECT 1
                       FROM customer_phones cp
                       JOIN phones p ON p.id = cp.id_phone
                       WHERE cp.id_customer = cu.id
                         AND regexp_replace(p.number, '\D', '', 'g') = :PHONE_FULL::text))
       OR (:DOCUMENT::text IS NOT NULL
           AND regexp_replace(UPPER(COALESCE(cu.cpf, '')), '[^0-9A-Z]', '', 'g') = :DOCUMENT::text))
  AND (:TEXT_QUERY::text IS NULL
       OR COALESCE((SELECT bool_and(
                w.normalized_word
                <% regexp_replace(
                       LOWER(CONCAT_WS(' ',
                           immutable_unaccent(ty.type),
                           immutable_unaccent(b.brand),
                           immutable_unaccent(cu.name))),
                       '[^0-9a-z ]', '', 'g'))
           FROM (
               SELECT regexp_replace(LOWER(immutable_unaccent(word)), '[^0-9a-z]', '', 'g')
                          AS normalized_word
               FROM unnest(string_to_array(:TEXT_QUERY::text, ' ')) AS word
               WHERE word <> ''
           ) w
           WHERE w.normalized_word <> ''), TRUE))
ORDER BY
    CASE WHEN :TEXT_QUERY::text IS NOT NULL
         THEN word_similarity(LOWER(immutable_unaccent(:TEXT_QUERY::text)),
                  LOWER(CONCAT_WS(' ', immutable_unaccent(ty.type), immutable_unaccent(b.brand),
                                  immutable_unaccent(cu.name)))) END DESC NULLS LAST,
    CASE WHEN :ORDER_BY_DIRECTION = 'ASC' THEN
        CASE :ORDER_BY_FIELD
            WHEN 'name' THEN LOWER(immutable_unaccent(cu.name))
            WHEN 'status' THEN o.device_status
            WHEN 'entryDate' THEN to_char(o.entry_date, 'YYYY-MM-DD HH24:MI:SS.US')
            WHEN 'id' THEN lpad(o.id::text, 12, '0')
        END END ASC,
    CASE WHEN :ORDER_BY_DIRECTION = 'DESC' THEN
        CASE :ORDER_BY_FIELD
            WHEN 'name' THEN LOWER(immutable_unaccent(cu.name))
            WHEN 'status' THEN o.device_status
            WHEN 'entryDate' THEN to_char(o.entry_date, 'YYYY-MM-DD HH24:MI:SS.US')
            WHEN 'id' THEN lpad(o.id::text, 12, '0')
        END END DESC,
    o.entry_date DESC,
    o.id DESC
LIMIT :PAGE_SIZE OFFSET :OFFSET
