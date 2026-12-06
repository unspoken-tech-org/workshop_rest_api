SELECT
    d.id,
    d.id_customer_device AS customer_device_id,
    d.device_status,
    d.entry_date,
    d.departure_date,
    d.closed_at,
    d.problem,
    d.observation,
    d.budget,
    d.budget_fee,
    d.service_value,
    d.is_revision,
    d.has_urgency,
    d.id_origin_order AS origin_order_id,
    d.warranty_days,
    tec.technician_name
FROM service_orders d
LEFT JOIN technicians tec ON tec.id = d.id_technician
WHERE d.id_customer_device IN (:DEVICE_IDS)
ORDER BY d.entry_date DESC, d.id DESC
