-- Full service order as one JSON document (ServiceOrderResponse).
-- warrantyUntil = departure_date + warranty_days (decision 13); 0 or null days = no warranty.
WITH so AS (
    SELECT d.*,
           CASE WHEN d.departure_date IS NOT NULL AND COALESCE(d.warranty_days, 0) > 0
                THEN (d.departure_date::date + d.warranty_days) END AS warranty_until,
           d.closed_at + make_interval(secs => :UNDO_WINDOW_SECONDS) AS undo_until
    FROM service_orders d
    WHERE d.id = :ORDER_ID
)
SELECT jsonb_build_object(
    'id', so.id,
    'code', 'OS-' || so.id,
    'status', so.device_status,
    'problem', so.problem,
    'observation', so.observation,
    'budget', so.budget,
    'budgetFee', so.budget_fee,
    'serviceValue', so.service_value,
    'budgetFeeCollected', so.budget_fee_collected,
    'urgency', so.has_urgency,
    'revision', so.is_revision,
    'originOrderId', so.id_origin_order,
    'warrantyDays', so.warranty_days,
    'warrantyUntil', so.warranty_until,
    'inWarranty', COALESCE(CURRENT_DATE <= so.warranty_until, false),
    'entryDate', so.entry_date,
    'departureDate', so.departure_date,
    'closedAt', so.closed_at,
    'canUndoClose', (
        so.device_status IN ('ENTREGUE', 'DESCARTADO')
        AND so.closed_at IS NOT NULL
        AND so.undo_until >= LOCALTIMESTAMP
        AND NOT EXISTS (
            SELECT 1 FROM service_orders o
            WHERE o.id <> so.id
              AND (o.id_origin_order = so.id
                   OR (o.id_customer_device = so.id_customer_device
                       AND (o.entry_date > so.entry_date
                            OR o.device_status NOT IN ('ENTREGUE', 'DESCARTADO'))))
        )
    ),
    'undoCloseUntil', CASE WHEN so.device_status IN ('ENTREGUE', 'DESCARTADO') THEN so.undo_until END,
    'lastUpdate', so.last_update,
    'technician', (SELECT jsonb_build_object('id', t.id, 'name', t.technician_name)
                   FROM technicians t WHERE t.id = so.id_technician),
    'accessories', COALESCE((
        SELECT jsonb_agg(jsonb_build_object('id', a.id, 'name', a.name) ORDER BY a.name)
        FROM service_order_accessories soa
        JOIN accessories a ON a.id = soa.id_accessory
        WHERE soa.id_service_order = so.id), '[]'::jsonb),
    'customerDevice', (
        SELECT jsonb_build_object(
            'id', cd.id, 'code', 'AP-' || cd.id,
            'type', ty.type, 'brand', b.brand, 'model', m.model,
            'colors', COALESCE((SELECT jsonb_agg(c.color ORDER BY c.color) FROM colors c
                                WHERE c.id = ANY(cd.color_ids)), '[]'::jsonb),
            'serialNumber', cd.serial_number, 'label', cd.label,
            'physicalNotes', cd.physical_notes, 'voltage', cd.voltage)
        FROM customer_devices cd
        JOIN brands_models_types bmt ON bmt.id = cd.id_brand_model_type
        JOIN brands b ON b.id = bmt.id_brand
        JOIN models m ON m.id = bmt.id_model
        JOIN "types" ty ON ty.id = bmt.id_type
        WHERE cd.id = so.id_customer_device),
    'customer', (
        SELECT jsonb_build_object(
            'id', cu.id, 'name', cu.name, 'cpf', cu.cpf, 'notes', cu.notes,
            'phones', COALESCE((
                SELECT jsonb_agg(jsonb_build_object('id', p.id, 'number', p.number,
                                                    'main', cp.is_main, 'name', cp.alias)
                                 ORDER BY cp.is_main DESC, p.id)
                FROM customer_phones cp JOIN phones p ON p.id = cp.id_phone
                WHERE cp.id_customer = cu.id), '[]'::jsonb))
        FROM customer_devices cd JOIN customers cu ON cu.id = cd.id_customer
        WHERE cd.id = so.id_customer_device),
    'payments', COALESCE((
        SELECT jsonb_agg(jsonb_build_object(
            'id', p.id, 'paymentDate', p.payment_date, 'paymentType', p.payment_type,
            'paymentValue', p.payment_value, 'category', p.category, 'receivedBy', p.received_by)
            ORDER BY p.payment_date DESC, p.id DESC)
        FROM payments p WHERE p.id_service_order = so.id), '[]'::jsonb),
    'customerContacts', COALESCE((
        SELECT jsonb_agg(jsonb_build_object(
            'id', cc.id, 'technicianId', cc.id_technician, 'technicianName', t.technician_name,
            'phone', cc.phone,
            'phoneLabel', CASE
                WHEN cc.phone IS NULL AND cc.phone_id IS NULL THEN NULL
                ELSE COALESCE(NULLIF(cph.alias, ''),
                              CASE WHEN cph.is_main OR cc.phone_id IS NULL
                                   THEN 'Telefone principal' ELSE ph.number END,
                              'Telefone principal')
            END,
            'mainPhone', CASE
                WHEN cc.phone IS NULL AND cc.phone_id IS NULL THEN false
                ELSE COALESCE(cph.is_main, cc.phone_id IS NULL, false)
            END,
            'automated', cc.automated, 'deliveryStatus', cc.delivery_status,
            'deviceStatus', cc.device_status, 'type', cc.type,
            'hasMadeContact', cc.has_made_contact, 'lastContact', cc.last_contact,
            'conversation', cc.conversation)
            ORDER BY cc.last_contact DESC, cc.id DESC)
        FROM customer_contact cc
        LEFT JOIN technicians t ON t.id = cc.id_technician
        LEFT JOIN phones ph ON ph.id = cc.phone_id
        LEFT JOIN customer_devices ocd ON ocd.id = so.id_customer_device
        LEFT JOIN customer_phones cph
               ON cph.id_phone = cc.phone_id AND cph.id_customer = ocd.id_customer
        WHERE cc.id_service_order = so.id), '[]'::jsonb),
    'history', COALESCE((
        SELECT jsonb_agg(jsonb_build_object(
            'field', h.field_name, 'oldValue', h.old_value, 'newValue', h.new_value,
            'date', h.history_date)
            ORDER BY h.history_date DESC, h.id DESC)
        FROM service_order_history h WHERE h.id_service_order = so.id), '[]'::jsonb),
    'otherOrdersOfSameDevice', COALESCE((
        SELECT jsonb_agg(jsonb_build_object(
            'id', o.id, 'code', 'OS-' || o.id,
            'customerDeviceId', o.id_customer_device, 'customerDeviceCode', 'AP-' || o.id_customer_device,
            'customerId', cd.id_customer, 'customerName', cu.name,
            'type', ty.type, 'brand', b.brand, 'model', m.model,
            'label', cd.label, 'serialNumber', cd.serial_number,
            'status', o.device_status, 'problem', o.problem,
            'budgetFee', o.budget_fee, 'serviceValue', o.service_value,
            'urgency', o.has_urgency, 'revision', o.is_revision,
            'technicianId', o.id_technician, 'technicianName', t.technician_name,
            'entryDate', o.entry_date, 'departureDate', o.departure_date,
            'warrantyDays', o.warranty_days,
            'warrantyUntil', CASE WHEN o.departure_date IS NOT NULL AND COALESCE(o.warranty_days, 0) > 0
                                  THEN o.departure_date::date + o.warranty_days END,
            'inWarranty', COALESCE(o.departure_date IS NOT NULL AND COALESCE(o.warranty_days, 0) > 0
                                   AND CURRENT_DATE <= o.departure_date::date + o.warranty_days, false))
            ORDER BY o.entry_date DESC, o.id DESC)
        FROM service_orders o
        JOIN customer_devices cd ON cd.id = o.id_customer_device
        JOIN customers cu ON cu.id = cd.id_customer
        JOIN brands_models_types bmt ON bmt.id = cd.id_brand_model_type
        JOIN brands b ON b.id = bmt.id_brand
        JOIN models m ON m.id = bmt.id_model
        JOIN "types" ty ON ty.id = bmt.id_type
        LEFT JOIN technicians t ON t.id = o.id_technician
        WHERE o.id_customer_device = so.id_customer_device AND o.id <> so.id), '[]'::jsonb),
    'otherCustomerDevices', COALESCE((
        SELECT jsonb_agg(jsonb_build_object(
            'id', cd.id, 'code', 'AP-' || cd.id,
            'type', ty.type, 'brand', b.brand, 'model', m.model,
            'label', cd.label, 'serialNumber', cd.serial_number,
            'lastOrderId', last_o.id, 'lastOrderStatus', last_o.device_status)
            ORDER BY cd.id DESC)
        FROM customer_devices cd
        JOIN brands_models_types bmt ON bmt.id = cd.id_brand_model_type
        JOIN brands b ON b.id = bmt.id_brand
        JOIN models m ON m.id = bmt.id_model
        JOIN "types" ty ON ty.id = bmt.id_type
        LEFT JOIN LATERAL (
            SELECT o.id, o.device_status FROM service_orders o
            WHERE o.id_customer_device = cd.id
            ORDER BY o.entry_date DESC, o.id DESC LIMIT 1) last_o ON true
        WHERE cd.id_customer = (SELECT id_customer FROM customer_devices WHERE id = so.id_customer_device)
          AND cd.id <> so.id_customer_device), '[]'::jsonb),
    'warnings', '[]'::jsonb
)::text AS body
FROM so
