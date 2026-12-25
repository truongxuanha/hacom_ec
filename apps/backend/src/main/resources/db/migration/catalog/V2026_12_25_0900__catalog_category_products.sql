-- Waits for every change to the catalogue under way and holds off the next (AdvisoryLock.CATALOG_TAXONOMY): the rows below
-- are then made from data nobody is changing.
-- It relies on every transaction that takes this lock doing so before it writes to the catalogue or reads
-- product_page_view. One that has read that table and then waits for the lock ends in a deadlock with the ALTER TABLE at the
-- end. PostgreSQL then stops one of the two; if that is this migration, nothing of it is left and it can be run again.
SELECT pg_advisory_xact_lock(7100002);

-- What the page of a category lists: a row for each published product and each category it is in, or that such a category is
-- inside of. Rebuilt with product_page_view and by the same code. The key also gives the newest first: ids go up with time.
CREATE TABLE catalog.category_products (
    category_id uuid                    NOT NULL REFERENCES catalog.categories (id),
    product_id  uuid                    NOT NULL REFERENCES catalog.product_page_view (product_id) ON DELETE CASCADE,
    -- A copy of product_page_view.name, to read a list in the order of the names from one index
    name        text COLLATE "vi-x-icu" NOT NULL,
    PRIMARY KEY (category_id, product_id)
);

CREATE INDEX idx_category_products_name ON catalog.category_products (category_id, name, product_id);
CREATE INDEX idx_category_products_product ON catalog.category_products (product_id);

INSERT INTO catalog.category_products (category_id, product_id, name)
WITH RECURSIVE listed AS (
    SELECT placed.product_id, placed.category_id
    FROM catalog.product_categories placed
    JOIN catalog.product_page_view page ON page.product_id = placed.product_id
    -- Not union all: a product can reach a category in two ways, and this ends even if the stored tree had a loop
    UNION
    SELECT listed.product_id, category.parent_id
    FROM listed
    JOIN catalog.categories category ON category.id = listed.category_id
    WHERE category.parent_id IS NOT NULL
)
SELECT listed.category_id, listed.product_id, page.card ->> 'name'
FROM listed
JOIN catalog.product_page_view page ON page.product_id = listed.product_id;

-- Last, because from here to the end nobody can read the pages of products. Until then they can be read, but not written.
--
-- Generated, so that an instance of the previous version, which does not know the column, keeps it right as well.
-- Sorted by the rules for Vietnamese, whatever collation the database was created with.
--
-- Whoever reads the table, such as a backup, keeps the ALTER TABLE waiting, and every reader that comes later waits behind
-- it. So it gives up soon: nothing of this migration is left then, and it can be run again.
SET LOCAL lock_timeout = '3s';
ALTER TABLE catalog.product_page_view
    ADD COLUMN name text COLLATE "vi-x-icu" GENERATED ALWAYS AS (card ->> 'name') STORED;

CREATE INDEX idx_product_page_view_name ON catalog.product_page_view (name, product_id);
