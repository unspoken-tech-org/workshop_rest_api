SELECT
    c.id,
    c.name,
    c.cpf,
    c.email,
    c.gender,
    c.notes,
    c.created_at,
    COALESCE(activity.devices_count, 0) AS devices_count,
    COALESCE(activity.open_orders_count, 0) AS open_orders_count,
    activity.last_visit_date,
    (SELECT p.number
     FROM customer_phones cp
     INNER JOIN phones p ON p.id = cp.id_phone
     WHERE cp.id_customer = c.id AND cp.is_main = TRUE
     LIMIT 1) as main_phone
FROM
    customers c
LEFT JOIN (
    SELECT
        cd.id_customer,
        COUNT(DISTINCT cd.id) AS devices_count,
        COUNT(d.id) FILTER (WHERE d.closed_at IS NULL) AS open_orders_count,
        MAX(
            CASE
                WHEN d.device_status = 'ENTREGUE'
                    THEN COALESCE(d.departure_date, d.closed_at, d.entry_date)
                ELSE d.entry_date
            END
        ) AS last_visit_date
    FROM customer_devices cd
    LEFT JOIN service_orders d ON d.id_customer_device = cd.id
    GROUP BY cd.id_customer
) activity ON activity.id_customer = c.id
WHERE
    (:ID IS NULL OR c.id = :ID)
    AND (:CPF IS NULL OR (:CPF != '' AND c.cpf = :CPF))
    AND (
        :PHONE IS NULL
        OR (:PHONE != '' AND EXISTS (
            SELECT 1
            FROM customer_phones cp
            INNER JOIN phones p ON p.id = cp.id_phone
            WHERE cp.id_customer = c.id AND p.number ILIKE '%' || REPLACE(REPLACE(REPLACE(:PHONE, '\', '\\'), '%', '\%'), '_', '\_') || '%' ESCAPE '\'
        ))
    )
    AND (:SEARCH_NAME IS NULL OR :SEARCH_NAME = ''
        OR (
            SELECT bool_and(
                LOWER(immutable_unaccent(word))
                <% LOWER(immutable_unaccent(c.name))
            )
            FROM unnest(string_to_array(:SEARCH_NAME, ' ')) AS word
            WHERE word <> ''
        )
    )
    AND (:SEARCH_EMAIL IS NULL OR :SEARCH_EMAIL = ''
        OR (
            SELECT bool_and(
                LOWER(immutable_unaccent(word))
                <% LOWER(immutable_unaccent(c.email))
            )
            FROM unnest(string_to_array(:SEARCH_EMAIL, ' ')) AS word
            WHERE word <> ''
        )
    )
ORDER BY
    CASE
        WHEN :SEARCH_NAME IS NOT NULL AND :SEARCH_NAME != ''
        AND LOWER(immutable_unaccent(c.name)) LIKE REPLACE(REPLACE(REPLACE(LOWER(immutable_unaccent(:SEARCH_NAME)), '\', '\\'), '%', '\%'), '_', '\_') || '%' ESCAPE '\'
        THEN 0
        ELSE 1
    END,
    CASE
        WHEN :SEARCH_NAME IS NOT NULL AND :SEARCH_NAME != ''
        THEN word_similarity(
            LOWER(immutable_unaccent(:SEARCH_NAME)),
            LOWER(immutable_unaccent(c.name))
        )
    END DESC NULLS LAST,
    CASE
        WHEN :SEARCH_NAME IS NOT NULL AND :SEARCH_NAME != ''
        THEN LENGTH(c.name)
    END ASC NULLS LAST,
    CASE
        WHEN :SEARCH_EMAIL IS NOT NULL AND :SEARCH_EMAIL != ''
        AND LOWER(immutable_unaccent(c.email)) LIKE REPLACE(REPLACE(REPLACE(LOWER(immutable_unaccent(:SEARCH_EMAIL)), '\', '\\'), '%', '\%'), '_', '\_') || '%' ESCAPE '\'
        THEN 0
        ELSE 1
    END,
    CASE
        WHEN :SEARCH_EMAIL IS NOT NULL AND :SEARCH_EMAIL != ''
        THEN word_similarity(
            LOWER(immutable_unaccent(:SEARCH_EMAIL)),
            LOWER(immutable_unaccent(c.email))
        )
    END DESC NULLS LAST,
    CASE
        WHEN :SEARCH_EMAIL IS NOT NULL AND :SEARCH_EMAIL != ''
        THEN LENGTH(c.email)
    END ASC NULLS LAST,
    CASE WHEN :ORDER_BY_DIRECTION = 'ASC' THEN
        CASE :ORDER_BY_FIELD
            WHEN 'name'  THEN LOWER(immutable_unaccent(c.name))
            WHEN 'email' THEN c.email
            WHEN 'cpf'   THEN c.cpf
            WHEN 'id'    THEN lpad(c.id::text, 12, '0')
        END
    END ASC,
    CASE WHEN :ORDER_BY_DIRECTION = 'DESC' THEN
        CASE :ORDER_BY_FIELD
            WHEN 'name'  THEN LOWER(immutable_unaccent(c.name))
            WHEN 'email' THEN c.email
            WHEN 'cpf'   THEN c.cpf
            WHEN 'id'    THEN lpad(c.id::text, 12, '0')
        END
    END DESC,
    LOWER(immutable_unaccent(c.name)) ASC,
    c.id ASC
LIMIT :PAGE_SIZE OFFSET :OFFSET
