SELECT
    c.id,
    c.type AS name,
    c.name_key,
    COUNT(cd.id) AS device_count
FROM types c
LEFT JOIN brands_models_types bmt ON bmt.id_type = c.id
LEFT JOIN customer_devices cd ON cd.id_brand_model_type = bmt.id
GROUP BY c.id
