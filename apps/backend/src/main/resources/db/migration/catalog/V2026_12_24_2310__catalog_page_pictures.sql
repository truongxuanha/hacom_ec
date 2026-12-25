-- The addresses the pictures of a product were taken from, those of its description included: with them the products are
-- found when one of its pictures is ready, or cannot be had. Of drafts too, whose pictures are copied like all others.
CREATE TABLE catalog.product_pictures (
    product_id uuid NOT NULL REFERENCES catalog.products (id) ON DELETE CASCADE,
    url        text NOT NULL,
    PRIMARY KEY (product_id, url)
);

-- With the product, so that the table itself is not read
CREATE INDEX idx_product_pictures_url ON catalog.product_pictures (url, product_id);
