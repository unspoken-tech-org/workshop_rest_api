-- Find-or-create an accessory by name_key (decision 12): "Bateria" and "bateria" are one item.
WITH inserted AS (
    INSERT INTO accessories (name) VALUES (:NAME)
    ON CONFLICT (name_key) DO NOTHING
    RETURNING id
)
SELECT id FROM inserted
UNION ALL
SELECT a.id FROM accessories a
WHERE a.name_key = regexp_replace(lower(public.immutable_unaccent(:NAME)), '[^a-z0-9]', '', 'g')
LIMIT 1
