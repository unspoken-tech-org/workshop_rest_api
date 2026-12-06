SELECT
    c.id AS customer_id,
    c."name",
    c.cpf,
    c.notes,
    (SELECT p.number
     FROM customer_phones cp
     INNER JOIN phones p ON p.id = cp.id_phone
     WHERE cp.id_customer = c.id AND cp.is_main = TRUE
     LIMIT 1) AS primary_phone,
    d.id_customer_device AS matched_customer_device_id,
    d.id AS matched_service_order_id
FROM service_orders d
JOIN customer_devices cd ON cd.id = d.id_customer_device
JOIN customers c ON c.id = cd.id_customer
WHERE d.id = :ORDER_ID
