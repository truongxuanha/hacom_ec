-- The addresses the pictures of the page were taken from, those of the description included: with them the pages are found
-- that have to be built again when a picture is ready. Empty for the pages there are, until they are built again.
ALTER TABLE catalog.product_page_view ADD COLUMN picture_urls text[] NOT NULL DEFAULT '{}';

CREATE INDEX idx_product_page_view_pictures ON catalog.product_page_view USING gin (picture_urls);
