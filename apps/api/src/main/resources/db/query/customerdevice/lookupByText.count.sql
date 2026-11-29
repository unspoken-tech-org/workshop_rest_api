SELECT COUNT(*)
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
