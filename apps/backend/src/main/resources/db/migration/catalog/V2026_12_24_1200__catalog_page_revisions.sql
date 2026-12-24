-- Where product_page_view.revision comes from. Not a counter in the row: the row goes away with a product that is no longer
-- published, and a counter that started again would give a new page the ETag of an old one.
-- The app role may use it through the default privileges of the schema.
CREATE SEQUENCE catalog.product_page_revision AS bigint;
