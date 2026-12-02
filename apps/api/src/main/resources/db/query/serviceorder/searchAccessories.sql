-- Registered accessories matching :QUERY (by name_key prefix/substring), most used first.
SELECT a.id, a.name
FROM accessories a
LEFT JOIN service_order_accessories soa ON soa.id_accessory = a.id
WHERE :QUERY_KEY::text IS NULL OR a.name_key LIKE '%' || :QUERY_KEY::text || '%'
GROUP BY a.id, a.name
ORDER BY (a.name_key LIKE COALESCE(:QUERY_KEY::text, '') || '%') DESC, COUNT(soa.id_service_order) DESC, a.name
LIMIT :LIMIT
