-- Row-level ACL on kb_document (tenant_id + visibility_scope) and mandate anti-replay columns.
-- Defaults preserve backward compatibility for existing documents (default tenant, public scope)
-- and enforce single-use mandates by default (max_uses = 1).

ALTER TABLE kb_document
  ADD COLUMN tenant_id TEXT NOT NULL DEFAULT 'default',
  ADD COLUMN visibility_scope TEXT[] NOT NULL DEFAULT ARRAY['public']::TEXT[];

CREATE INDEX idx_kb_document_tenant_acl
  ON kb_document (tenant_id);

CREATE INDEX idx_kb_document_visibility_scope
  ON kb_document USING gin (visibility_scope);

ALTER TABLE mandate
  ADD COLUMN max_uses INT NOT NULL DEFAULT 1,
  ADD COLUMN use_count INT NOT NULL DEFAULT 0,
  ADD COLUMN bound_subject TEXT;

ALTER TABLE mandate
  ADD CONSTRAINT ck_mandate_max_uses CHECK (max_uses >= 1 AND max_uses <= 1000),
  ADD CONSTRAINT ck_mandate_use_count CHECK (use_count >= 0 AND use_count <= max_uses);
