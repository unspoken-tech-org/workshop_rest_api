SELECT
    c.id AS customer_id,
    c."name",
    c.cpf,
    c.notes,
    (SELECT p.number
     FROM customer_phones cp
     INNER JOIN phones p ON p.id = cp.id_phone
     WHERE cp.id_customer = c.id AND cp.is_main = TRUE
     LIMIT 1) AS primary_phone
FROM customers c
WHERE (:EXCLUDE_CUSTOMER_ID IS NULL OR c.id <> :EXCLUDE_CUSTOMER_ID)
  AND (
      regexp_replace(COALESCE(c.cpf, ''), '[^0-9A-Za-z]', '', 'g') ILIKE '%' || :DIGITS || '%'
      OR EXISTS (
          SELECT 1
          FROM customer_phones cp
          INNER JOIN phones p ON p.id = cp.id_phone
          WHERE cp.id_customer = c.id
            AND regexp_replace(p.number, '\D', '', 'g') LIKE '%' || :DIGITS || '%'
      )
  )
ORDER BY LOWER(immutable_unaccent(c."name")) ASC, c.id ASC
LIMIT :PAGE_SIZE OFFSET :OFFSET
