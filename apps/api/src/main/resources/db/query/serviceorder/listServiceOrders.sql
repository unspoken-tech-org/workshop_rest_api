-- Service order list and search (decision 10): :ORDER_ID / :CUSTOMER_DEVICE_ID come from
-- "OS-1423" / "1423" / "AP-1423"; :SEARCH_QUERY is fuzzy over customer, type, brand, model,
-- label and serial number. Same filters as /v1/device/filter plus technician.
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
FROM devices o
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
  AND (:ORDER_ID::int IS NULL OR o.id = :ORDER_ID::int)
  AND (:CUSTOMER_DEVICE_ID::int IS NULL OR cd.id = :CUSTOMER_DEVICE_ID::int)
  AND (:SEARCH_QUERY::text IS NULL
       OR (SELECT bool_and(
                LOWER(immutable_unaccent(word))
                <% LOWER(CONCAT_WS(' ', immutable_unaccent(ty.type), immutable_unaccent(b.brand),
                                   immutable_unaccent(m.model), immutable_unaccent(cu.name),
                                   immutable_unaccent(cd.label), cd.serial_number)))
           FROM unnest(string_to_array(:SEARCH_QUERY::text, ' ')) AS word
           WHERE word <> ''))
ORDER BY
    CASE WHEN :SEARCH_QUERY::text IS NOT NULL
         THEN word_similarity(LOWER(immutable_unaccent(:SEARCH_QUERY::text)),
                  LOWER(CONCAT_WS(' ', immutable_unaccent(ty.type), immutable_unaccent(b.brand),
                                  immutable_unaccent(m.model), immutable_unaccent(cu.name),
                                  immutable_unaccent(cd.label), cd.serial_number))) END DESC NULLS LAST,
    CASE WHEN :ORDER_BY_DIRECTION = 'ASC' THEN
        CASE :ORDER_BY_FIELD
            WHEN 'name' THEN cu.name
            WHEN 'status' THEN o.device_status
            WHEN 'entryDate' THEN to_char(o.entry_date, 'YYYY-MM-DD HH24:MI:SS.US')
            WHEN 'id' THEN lpad(o.id::text, 12, '0')
        END END ASC,
    CASE WHEN :ORDER_BY_DIRECTION = 'DESC' THEN
        CASE :ORDER_BY_FIELD
            WHEN 'name' THEN cu.name
            WHEN 'status' THEN o.device_status
            WHEN 'entryDate' THEN to_char(o.entry_date, 'YYYY-MM-DD HH24:MI:SS.US')
            WHEN 'id' THEN lpad(o.id::text, 12, '0')
        END END DESC,
    o.entry_date DESC,
    o.id DESC
LIMIT :PAGE_SIZE OFFSET :OFFSET
