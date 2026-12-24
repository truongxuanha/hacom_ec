-- An existing database does not get new schemas from Flyway's configuration (see the routing schema).
CREATE SCHEMA IF NOT EXISTS catalog;

GRANT USAGE ON SCHEMA catalog TO ${app_role};
ALTER DEFAULT PRIVILEGES IN SCHEMA catalog GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO ${app_role};
ALTER DEFAULT PRIVILEGES IN SCHEMA catalog GRANT USAGE, SELECT ON SEQUENCES TO ${app_role};

-- source_id, here and below: the id in the system the record was imported from, so that importing again updates it.

CREATE TABLE catalog.brands (
    id         uuid        NOT NULL,
    name       text        NOT NULL,
    source_id  text,
    version    bigint      NOT NULL,
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    created_by uuid,
    updated_by uuid,
    PRIMARY KEY (id),
    CONSTRAINT uq_brands_source UNIQUE (source_id)
);

CREATE TABLE catalog.categories (
    id         uuid        NOT NULL,
    name       text        NOT NULL,
    -- The routing module decides who has a slug; this is the copy that is read with the category
    slug       text        NOT NULL,
    parent_id  uuid REFERENCES catalog.categories (id),
    -- Order among the categories with the same parent
    position   integer     NOT NULL,
    source_id  text,
    version    bigint      NOT NULL,
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    created_by uuid,
    updated_by uuid,
    PRIMARY KEY (id),
    CONSTRAINT uq_categories_slug UNIQUE (slug),
    CONSTRAINT uq_categories_source UNIQUE (source_id),
    CONSTRAINT ck_categories_parent CHECK (parent_id <> id)
);

CREATE INDEX idx_categories_parent ON catalog.categories (parent_id, position);

CREATE TABLE catalog.products (
    id                  uuid        NOT NULL,
    name                text        NOT NULL,
    -- As for categories: a copy of what the routing module holds
    slug                text        NOT NULL,
    status              text        NOT NULL CHECK (status IN ('DRAFT', 'PUBLISHED')),
    brand_id            uuid REFERENCES catalog.brands (id),
    -- The category of the breadcrumb and of the related products; also one of product_categories
    primary_category_id uuid REFERENCES catalog.categories (id),
    summary             text,
    -- Sanitised before it is stored: the storefront puts it into the page as it is
    description_html    text,
    -- [{"label": ..., "value": ...}], in the order they are shown
    specs               jsonb       NOT NULL,
    seo_title           text,
    seo_description     text,
    source_id           text,
    version             bigint      NOT NULL,
    created_at          timestamptz NOT NULL,
    updated_at          timestamptz NOT NULL,
    created_by          uuid,
    updated_by          uuid,
    PRIMARY KEY (id),
    CONSTRAINT uq_products_slug UNIQUE (slug),
    CONSTRAINT uq_products_source UNIQUE (source_id),
    CONSTRAINT ck_products_specs CHECK (jsonb_typeof(specs) = 'array')
);

CREATE INDEX idx_products_brand ON catalog.products (brand_id);
CREATE INDEX idx_products_primary_category ON catalog.products (primary_category_id);

CREATE TABLE catalog.product_categories (
    product_id  uuid NOT NULL REFERENCES catalog.products (id) ON DELETE CASCADE,
    category_id uuid NOT NULL REFERENCES catalog.categories (id),
    PRIMARY KEY (product_id, category_id)
);

CREATE INDEX idx_product_categories_category ON catalog.product_categories (category_id);

-- A variant has an id of its own, because baskets and quotation requests refer to it: its position may change.
CREATE TABLE catalog.product_variants (
    product_id    uuid    NOT NULL REFERENCES catalog.products (id) ON DELETE CASCADE,
    id            uuid    NOT NULL,
    position      integer NOT NULL,
    name          text,
    -- Not unique until the real data has been checked: two brands may use the same code
    sku           text,
    -- Null: the price is given on request
    price         numeric(18, 2),
    currency      text,
    price_visible boolean NOT NULL,
    source_id     text,
    PRIMARY KEY (product_id, id),
    CONSTRAINT uq_product_variants_id UNIQUE (id),
    CONSTRAINT ck_product_variants_price CHECK (price > 0),
    CONSTRAINT ck_product_variants_currency CHECK ((price IS NULL) = (currency IS NULL))
);

CREATE INDEX idx_product_variants_sku ON catalog.product_variants (sku) WHERE sku IS NOT NULL;

CREATE TABLE catalog.product_media (
    product_id uuid    NOT NULL REFERENCES catalog.products (id) ON DELETE CASCADE,
    position   integer NOT NULL,
    url        text    NOT NULL,
    alt        text,
    -- Pixels; both or neither
    width      integer,
    height     integer,
    PRIMARY KEY (product_id, position),
    CONSTRAINT ck_product_media_url CHECK (url LIKE 'https://%'),
    CONSTRAINT ck_product_media_size CHECK ((width IS NULL) = (height IS NULL) AND width > 0 AND height > 0)
);

CREATE TABLE catalog.product_documents (
    product_id uuid    NOT NULL REFERENCES catalog.products (id) ON DELETE CASCADE,
    position   integer NOT NULL,
    name       text    NOT NULL,
    url        text    NOT NULL,
    PRIMARY KEY (product_id, position),
    CONSTRAINT ck_product_documents_url CHECK (url LIKE 'https://%')
);

-- What the storefront reads: one row for each published product, rebuilt in the transaction of every change.
CREATE TABLE catalog.product_page_view (
    product_id          uuid        NOT NULL REFERENCES catalog.products (id) ON DELETE CASCADE,
    slug                text        NOT NULL,
    primary_category_id uuid,
    brand_id            uuid,
    -- The product as it is shown in a list
    card                jsonb       NOT NULL,
    -- Everything on the page of the product
    page                jsonb       NOT NULL,
    -- Raised when the content changes: the ETag of the page
    revision            bigint      NOT NULL,
    updated_at          timestamptz NOT NULL,
    PRIMARY KEY (product_id),
    CONSTRAINT uq_product_page_view_slug UNIQUE (slug)
);

CREATE INDEX idx_product_page_view_related
    ON catalog.product_page_view (primary_category_id, brand_id, product_id);
