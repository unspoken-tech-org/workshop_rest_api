SELECT
    c.id,
    c.brand AS name,
    c.name_key,
    COUNT(cd.id) AS device_count
FROM brands c
LEFT JOIN brands_models_types bmt ON bmt.id_brand = c.id
LEFT JOIN customer_devices cd ON cd.id_brand_model_type = bmt.id
GROUP BY c.id
