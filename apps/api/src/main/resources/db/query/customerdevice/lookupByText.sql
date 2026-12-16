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
WHERE (
    :SEARCH_TEXT IS NULL OR :SEARCH_TEXT = ''
    OR (
        SELECT bool_and(
            LOWER(immutable_unaccent(word))
            <% LOWER(immutable_unaccent(c."name"))
        )
        FROM unnest(string_to_array(:SEARCH_TEXT, ' ')) AS word
        WHERE word <> ''
    )
)
ORDER BY
    CASE
        WHEN :SEARCH_TEXT IS NOT NULL AND :SEARCH_TEXT <> ''
         AND LOWER(immutable_unaccent(c."name")) LIKE REPLACE(REPLACE(REPLACE(LOWER(immutable_unaccent(:SEARCH_TEXT)), '\', '\\'), '%', '\%'), '_', '\_') || '%' ESCAPE '\'
        THEN 0
        ELSE 1
    END,
    CASE
        WHEN :SEARCH_TEXT IS NOT NULL AND :SEARCH_TEXT <> ''
        THEN word_similarity(
            LOWER(immutable_unaccent(:SEARCH_TEXT)),
            LOWER(immutable_unaccent(c."name"))
        )
    END DESC NULLS LAST,
    LOWER(immutable_unaccent(c."name")) ASC,
    c.id ASC
LIMIT :PAGE_SIZE OFFSET :OFFSET
