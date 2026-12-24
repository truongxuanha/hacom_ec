-- For every slug of an entity: uq_slugs_current only has the current ones
CREATE INDEX idx_slugs_entity ON routing.slugs (entity_type, entity_id);
