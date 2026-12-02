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
    cd.id AS matched_customer_device_id
FROM customer_devices cd
JOIN customers c ON c.id = cd.id_customer
WHERE cd.id = :DEVICE_ID
