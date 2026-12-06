-- Operational alerts of the workshop (WORKS-11) and the repair cycle. Thresholds come from
-- workshop.service-order.alerts, so the same values drive the list filter (listServiceOrders.sql).
--
-- Ready time: latest transition to PRONTO in service_order_history, falling back to last_update/created_at
-- for legacy orders without that transition (the column last_update is the legacy updated_at).
-- The average uses the FIRST transition to PRONTO within the last 90 days (or the same fallback
-- for legacy orders that are PRONTO), as the useful cycle of the workshop, discounting every
-- interval the order spent in AGUARDANDO.
WITH last_ready AS (
    SELECT h.id_service_order, MAX(h.history_date) AS ready_at
    FROM service_order_history h
    WHERE h.field_name = 'device_status'
      AND h.new_value = 'PRONTO'
    GROUP BY h.id_service_order
),
first_ready AS (
    SELECT h.id_service_order, MIN(h.history_date) AS ready_at
    FROM service_order_history h
    WHERE h.field_name = 'device_status'
      AND h.new_value = 'PRONTO'
    GROUP BY h.id_service_order
),
legacy_ready AS (
    -- Legacy orders that are PRONTO but never recorded the transition: fall back to the
    -- updated_at/created_at pair (last_update is the legacy updated_at).
    SELECT o.id AS id_service_order,
           COALESCE(o.last_update, o.created_at) AS ready_at
    FROM service_orders o
    WHERE o.device_status = 'PRONTO'
      AND NOT EXISTS (
          SELECT 1
          FROM service_order_history h
          WHERE h.id_service_order = o.id
            AND h.field_name = 'device_status'
            AND h.new_value = 'PRONTO'
      )
),
ready_awaiting_pickup AS (
    SELECT o.id
    FROM service_orders o
    LEFT JOIN last_ready lr ON lr.id_service_order = o.id
    WHERE o.device_status = 'PRONTO'
      AND o.departure_date IS NULL
      AND COALESCE(lr.ready_at, o.last_update, o.created_at)
          < CURRENT_TIMESTAMP - make_interval(days => :READY_DAYS::int)
),
without_contact AS (
    -- Failed automatic attempts never reached the customer: only non-FAILED contacts count.
    SELECT o.id,
           o.device_status,
           COALESCE(
               (SELECT MAX(cc.last_contact)
                FROM customer_contact cc
                WHERE cc.id_service_order = o.id
                  AND cc.delivery_status <> 'FAILED'),
               o.entry_date) AS last_contact_at
    FROM service_orders o
    WHERE o.device_status IN ('AGUARDANDO', 'NAO_APROVADO')
),
without_contact_stale AS (
    SELECT id, device_status
    FROM without_contact
    WHERE last_contact_at < CURRENT_TIMESTAMP - make_interval(days => :NO_CONTACT_DAYS::int)
),
recent_ready AS (
    SELECT id_service_order, ready_at
    FROM first_ready
    WHERE ready_at >= CURRENT_TIMESTAMP - INTERVAL '90 days'
    UNION ALL
    SELECT id_service_order, ready_at
    FROM legacy_ready
    WHERE ready_at >= CURRENT_TIMESTAMP - INTERVAL '90 days'
),
status_events AS (
    SELECT h.id_service_order,
           h.history_date AS changed_at,
           h.new_value AS status,
           LEAD(h.history_date) OVER (
               PARTITION BY h.id_service_order ORDER BY h.history_date, h.id
           ) AS next_changed_at
    FROM service_order_history h
    JOIN recent_ready rr ON rr.id_service_order = h.id_service_order
    WHERE h.field_name = 'device_status'
),
waiting_days AS (
    SELECT e.id_service_order,
           SUM(GREATEST(0,
               EXTRACT(EPOCH FROM (
                   LEAST(COALESCE(e.next_changed_at, fr.ready_at), fr.ready_at)
                   - GREATEST(e.changed_at, o.entry_date)
               )) / 86400.0
           )) AS waiting_days
    FROM status_events e
    JOIN recent_ready fr ON fr.id_service_order = e.id_service_order
    JOIN service_orders o ON o.id = e.id_service_order
    WHERE e.status = 'AGUARDANDO'
      AND e.changed_at < fr.ready_at
    GROUP BY e.id_service_order
),
repair_cycles AS (
    SELECT ty.id AS device_type_id,
           ty.type AS device_type_name,
           GREATEST(0,
               EXTRACT(EPOCH FROM (fr.ready_at - o.entry_date)) / 86400.0
               - COALESCE(wd.waiting_days, 0)) AS repair_days
    FROM recent_ready fr
    JOIN service_orders o ON o.id = fr.id_service_order
    JOIN customer_devices cd ON cd.id = o.id_customer_device
    JOIN brands_models_types bmt ON bmt.id = cd.id_brand_model_type
    JOIN "types" ty ON ty.id = bmt.id_type
    LEFT JOIN waiting_days wd ON wd.id_service_order = o.id
    WHERE fr.ready_at >= o.entry_date
)
SELECT jsonb_build_object(
    'readyAwaitingPickupCount', (SELECT COUNT(*) FROM ready_awaiting_pickup),
    'withoutContactCount', (SELECT COUNT(*) FROM without_contact_stale),
    'withoutContactWaitingCount',
        (SELECT COUNT(*) FROM without_contact_stale WHERE device_status = 'AGUARDANDO'),
    'withoutContactNotApprovedCount',
        (SELECT COUNT(*) FROM without_contact_stale WHERE device_status = 'NAO_APROVADO'),
    'averageRepairDays', (SELECT ROUND(AVG(repair_days), 1) FROM repair_cycles),
    'averageRepairDaysByDeviceType', COALESCE(
        (SELECT jsonb_agg(
                    jsonb_build_object(
                        'deviceTypeId', d.device_type_id,
                        'deviceTypeName', d.device_type_name,
                        'averageDays', d.average_days,
                        'sampleCount', d.sample_count)
                    ORDER BY d.sample_count DESC, d.device_type_name)
         FROM (
             SELECT device_type_id,
                    device_type_name,
                    ROUND(AVG(repair_days), 1) AS average_days,
                    COUNT(*)::int AS sample_count
             FROM repair_cycles
             GROUP BY device_type_id, device_type_name
         ) d),
        '[]'::jsonb),
    'thresholds', jsonb_build_object(
        'readyDays', :READY_DAYS::int,
        'noContactDays', :NO_CONTACT_DAYS::int,
        'discardNoticeDays', :DISCARD_NOTICE_DAYS::int)
)::text AS operational_alerts
