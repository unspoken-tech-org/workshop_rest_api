-- Top accessories for the device type (decision 12), completed with the workshop's most used.
WITH by_type AS (
    SELECT a.id, a.name, COUNT(*) AS uses, 0 AS tier
    FROM service_order_accessories soa
    JOIN accessories a ON a.id = soa.id_accessory
    JOIN service_orders d ON d.id = soa.id_service_order
    JOIN customer_devices cd ON cd.id = d.id_customer_device
    JOIN brands_models_types bmt ON bmt.id = cd.id_brand_model_type
    WHERE :TYPE_ID::int IS NOT NULL AND bmt.id_type = :TYPE_ID::int
    GROUP BY a.id, a.name
),
overall AS (
    SELECT a.id, a.name, COUNT(*) AS uses, 1 AS tier
    FROM service_order_accessories soa
    JOIN accessories a ON a.id = soa.id_accessory
    GROUP BY a.id, a.name
),
ranked AS (
    SELECT DISTINCT ON (id) id, name, uses, tier
    FROM (SELECT * FROM by_type UNION ALL SELECT * FROM overall) u
    ORDER BY id, tier
)
SELECT id, name FROM ranked ORDER BY tier, uses DESC, name LIMIT :LIMIT
