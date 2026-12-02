-- ============================================================
-- V22 — CPF ou CNPJ (numérico e alfanumérico) no cliente (Feature 25)
-- 1. Sexo passa a ser opcional no banco: obrigatório para CPF, NULL para CNPJ.
-- 2. Observações permanentes do cliente (D-14), limite de 500 validado na API.
-- 3. Unicidade do documento passa a preservar letras do CNPJ alfanumérico:
--    a normalização anterior ('\D') apagava as letras e podia fundir documentos distintos.
-- ============================================================

-- 1. Gender nullable
ALTER TABLE customers ALTER COLUMN gender DROP NOT NULL;

-- 2. Permanent customer notes (D-14)
ALTER TABLE customers ADD COLUMN IF NOT EXISTS notes TEXT;

-- 3. Recreate the unique document index preserving [0-9A-Z], case-insensitive.
--    The partial predicate keeps blank legacy documents out of the index.
DROP INDEX IF EXISTS idx_customers_cpf_unique;
CREATE UNIQUE INDEX idx_customers_cpf_unique
    ON customers (regexp_replace(upper(cpf), '[^0-9A-Z]', '', 'g'))
    WHERE regexp_replace(upper(cpf), '[^0-9A-Z]', '', 'g') <> '';
