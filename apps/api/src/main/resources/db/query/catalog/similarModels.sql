SELECT
    c.id,
    c.model AS name,
    c.name_key,
    COUNT(cd.id) AS device_count
FROM models c
LEFT JOIN brands_models_types bmt ON bmt.id_model = c.id AND bmt.id_brand = :BRAND_ID
LEFT JOIN customer_devices cd ON cd.id_brand_model_type = bmt.id
WHERE bmt.id IS NOT NULL OR c.name_key = :NAME_KEY
GROUP BY c.id
