SELECT
  c.id,
  c."name",
  c.cpf,
  c.email,
  c.gender,
  c.notes,
  c.created_at,
  customer_phones_data.customer_phones AS phones,
  customer_devices.customer_devices
FROM customers c
LEFT JOIN LATERAL (
  SELECT COALESCE(json_agg(jsonb_build_object(
      'id', p.id,
      'number', p.number,
      'main', cp.is_main,
      'name', cp.alias
  ) ORDER BY p.id), '[]'::json) AS customer_phones
  FROM customer_phones cp
  INNER JOIN phones p ON p.id = cp.id_phone
  WHERE cp.id_customer = c.id
) customer_phones_data ON true
LEFT JOIN LATERAL (
 SELECT COALESCE(json_agg(jsonb_build_object(
      'deviceId', d.id,
      'customerId', cd.id_customer,
      'typeBrandModel', (select concat_ws(' ', t."type", b.brand, '|', m.model)),
      'deviceStatus', d.device_status,
      'problem', d.problem,
      'hasUrgency', d.has_urgency,
      'revision', d.is_revision,
      'entryDate', d.entry_date,
       'departureDate', d.departure_date
  ) order by d.entry_date desc), '[]'::json) AS customer_devices
  FROM service_orders d
  JOIN customer_devices cd on cd.id = d.id_customer_device
  LEFT JOIN brands_models_types bmt on bmt.id = cd.id_brand_model_type
  LEFT JOIN brands b on b.id = bmt.id_brand
  LEFT JOIN models m on m.id = bmt.id_model
  LEFT JOIN "types" t on t.id = bmt.id_type
  WHERE cd.id_customer = c.id
) customer_devices ON TRUE
WHERE (:CUSTOMER_ID IS NULL OR c.id = :CUSTOMER_ID)