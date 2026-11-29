WITH normalized AS (
    SELECT
        cd.id,
        cd.id_customer,
        cd.id_brand_model_type,
        COALESCE(
            (SELECT array_agg(x ORDER BY x) FROM unnest(cd.color_ids) AS x),
            '{}'::integer[]
        ) AS sorted_color_ids
    FROM customer_devices cd
),
buckets AS (
    SELECT id_customer, id_brand_model_type, sorted_color_ids
    FROM normalized
    GROUP BY id_customer, id_brand_model_type, sorted_color_ids
    HAVING COUNT(*) > 1
)
SELECT
    cd.id,
    cd.id_customer AS customer_id,
    c."name" AS customer_name,
    cd.id_brand_model_type AS brand_model_type_id,
    t.id AS type_id,
    t."type" AS type_name,
    b.id AS brand_id,
    b.brand AS brand_name,
    m.id AS model_id,
    m.model AS model_name,
    cd.color_ids,
    cd.serial_number,
    cd.label,
    cd.physical_notes,
    COALESCE(color_data.colors_json, '[]'::json) AS colors_json
FROM normalized n
JOIN buckets bk
  ON bk.id_customer = n.id_customer
 AND bk.id_brand_model_type = n.id_brand_model_type
 AND bk.sorted_color_ids = n.sorted_color_ids
JOIN customer_devices cd ON cd.id = n.id
JOIN customers c ON c.id = cd.id_customer
JOIN brands_models_types bmt ON bmt.id = cd.id_brand_model_type
JOIN "types" t ON t.id = bmt.id_type
JOIN brands b ON b.id = bmt.id_brand
JOIN models m ON m.id = bmt.id_model
LEFT JOIN LATERAL (
    SELECT json_agg(jsonb_build_object('id', clr.id, 'name', clr.color) ORDER BY clr.color) AS colors_json
    FROM colors clr
    WHERE clr.id = ANY(cd.color_ids)
) color_data ON TRUE
ORDER BY cd.id_customer ASC, cd.id_brand_model_type ASC, cd.id ASC
