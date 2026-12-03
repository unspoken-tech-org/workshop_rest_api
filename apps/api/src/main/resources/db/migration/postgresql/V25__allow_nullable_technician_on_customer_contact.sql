-- Contatos automáticos podem existir sem técnico responsável: a Nova OS do app não envia
-- technicianId no intake e a notificação de criação (SERVICE_ORDER_CREATED) precisa ser
-- registrada mesmo assim. Contatos manuais continuam exigindo técnico na validação do endpoint.
ALTER TABLE customer_contact ALTER COLUMN id_technician DROP NOT NULL;
