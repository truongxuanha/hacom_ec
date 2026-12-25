-- Gives up when somebody has been reading the table for that long, because every later reader waits behind it. Nothing is
-- changed then, and it can be run again.
SET LOCAL lock_timeout = '3s';

-- The title and the description of the page of a category; null when it has none of its own.
ALTER TABLE catalog.categories
    ADD COLUMN seo_title       text,
    ADD COLUMN seo_description text;
