WITH found AS (
    SELECT
        m.id,
        m.model,
        m.name_key,
        bool_or(:TYPE_ID IS NOT NULL AND bmt.id_type = :TYPE_ID) AS in_selected_type
    FROM models m
    INNER JOIN brands_models_types bmt ON bmt.id_model = m.id
    WHERE
        bmt.id_brand = :BRAND_ID
        AND (:TYPE_ID IS NULL OR :INCLUDE_OTHER_TYPES OR bmt.id_type = :TYPE_ID)
        AND (:QUERY IS NULL OR :QUERY = ''
            OR (
                SELECT bool_and(
                    LOWER(immutable_unaccent(word))
                    <% LOWER(immutable_unaccent(m.model))
                )
                FROM unnest(string_to_array(:QUERY, ' ')) AS word
                WHERE word <> ''
            )
        )
    GROUP BY m.id
),
page AS (
    SELECT
        f.id,
        f.model,
        f.in_selected_type,
        ROW_NUMBER() OVER (
            ORDER BY
                CASE
                    WHEN (:TYPE_ID IS NULL OR :INCLUDE_OTHER_TYPES)
                    AND f.name_key <> ''
                    AND f.name_key = regexp_replace(LOWER(immutable_unaccent(:QUERY)), '[^a-z0-9]', '', 'g')
                    THEN 0
                    WHEN :QUERY IS NOT NULL AND :QUERY != ''
                    AND LOWER(immutable_unaccent(f.model)) LIKE REPLACE(REPLACE(REPLACE(LOWER(immutable_unaccent(:QUERY)), '\', '\\'), '%', '\%'), '_', '\_') || '%' ESCAPE '\'
                    THEN 1
                    ELSE 2
                END,
                f.in_selected_type DESC,
                CASE
                    WHEN :QUERY IS NOT NULL AND :QUERY != ''
                    THEN word_similarity(
                        LOWER(immutable_unaccent(:QUERY)),
                        LOWER(immutable_unaccent(f.model))
                    )
                END DESC NULLS LAST,
                LENGTH(f.model) ASC,
                f.model ASC,
                f.id ASC
        ) AS position
    FROM found f
    ORDER BY position
    LIMIT :PAGE_SIZE OFFSET :OFFSET
)
SELECT
    p.id AS id_model,
    p.model,
    p.in_selected_type,
    ARRAY(
        SELECT t.type::text
        FROM brands_models_types bmt
        INNER JOIN types t ON t.id = bmt.id_type
        WHERE
            NOT p.in_selected_type
            AND bmt.id_brand = :BRAND_ID
            AND bmt.id_model = p.id
        ORDER BY
            (SELECT COUNT(*) FROM customer_devices cd WHERE cd.id_brand_model_type = bmt.id) DESC,
            t.type ASC
    ) AS type_names
FROM page p
ORDER BY p.position
