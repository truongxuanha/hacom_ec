-- The title and the description of the page of a category; null when it has none of its own.
ALTER TABLE catalog.categories
    ADD COLUMN seo_title       text,
    ADD COLUMN seo_description text;
