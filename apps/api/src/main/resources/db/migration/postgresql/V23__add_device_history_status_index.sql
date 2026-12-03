-- V23 - Indice do historico de status da OS (alertas operacionais e ciclo medio de reparo)
--
-- Os alertas operacionais (OS pronta aguardando retirada) e o ciclo medio de reparo leem, por OS,
-- as transicoes de status registradas em device_history. O indice composto cobre o filtro
-- (id_device, field_name) e a leitura da transicao mais antiga/mais recente para PRONTO
-- (history_date DESC) sem varrer a tabela inteira.
CREATE INDEX IF NOT EXISTS ix_device_history_device_field_date
    ON device_history (id_device, field_name, history_date DESC);
