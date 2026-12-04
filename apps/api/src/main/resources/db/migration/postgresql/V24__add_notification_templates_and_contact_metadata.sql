-- ============================================================
-- V24 — Templates editáveis de notificação (8.5) e vínculo de telefone em contatos (8.19)
-- 100% aditivo: nenhuma coluna existente muda de tipo, nome ou obrigatoriedade.
--
-- 1. notification_templates: texto editável por chave, com toggle (enabled) e texto padrão
--    preservado no código (NotificationTemplateKey). Os seeds abaixo são os textos padrão e
--    nascem DESABILITADOS: nenhuma mensagem automática é enviada até o usuário habilitar.
-- 2. customer_contact: vínculo opcional ao telefone cadastrado (phone_id), indicação de
--    contato automatizado e status de envio. Contatos legados ficam MANUAL/automated = false
--    e sem vínculo (phone_id nulo), o que a API lê como "Telefone principal".
-- ============================================================

-- 1. Templates de notificação ------------------------------------------------
CREATE TABLE notification_templates (
    "key"      varchar(64) NOT NULL,
    body       text        NOT NULL,
    enabled    boolean     NOT NULL DEFAULT false,
    updated_at timestamp   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT notification_templates_pkey PRIMARY KEY ("key")
);

INSERT INTO notification_templates ("key", body, enabled)
VALUES
    ('SERVICE_ORDER_CREATED',
     'Olá {cliente}, recebemos seu {aparelho} (OS #{os}). Assim que houver novidade, avisaremos por aqui!',
     false),
    ('SERVICE_ORDER_READY',
     'Olá {cliente}, seu {aparelho} (OS #{os}) está pronto para retirada! Valor: {valor}.',
     false)
ON CONFLICT ("key") DO NOTHING;

-- 2. Metadados do contato ----------------------------------------------------
-- phone_id: telefone utilizado no contato; nulo em registros legados.
ALTER TABLE customer_contact ADD COLUMN IF NOT EXISTS phone_id integer;

-- automated: contato disparado por template/notificação, não digitado por um técnico.
ALTER TABLE customer_contact
    ADD COLUMN IF NOT EXISTS automated boolean NOT NULL DEFAULT false;

-- delivery_status: SENT / FAILED / MANUAL. MANUAL é o padrão compatível com o legado.
ALTER TABLE customer_contact
    ADD COLUMN IF NOT EXISTS delivery_status varchar(16) NOT NULL DEFAULT 'MANUAL';

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'fk_customer_contact_phones'
          AND conrelid = 'customer_contact'::regclass
    ) THEN
        ALTER TABLE customer_contact
            ADD CONSTRAINT fk_customer_contact_phones
            FOREIGN KEY (phone_id) REFERENCES phones (id) ON DELETE SET NULL;
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_customer_contact_phone_id
    ON customer_contact (phone_id);
