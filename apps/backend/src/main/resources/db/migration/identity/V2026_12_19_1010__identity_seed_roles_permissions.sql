-- The role codes are the names of the RoleCode enum.
INSERT INTO identity.roles (code, display_name)
VALUES ('ADMINISTRATOR', 'Administrator'),
       ('PRODUCT_MANAGER', 'Product Manager'),
       ('CONTENT_EDITOR', 'Content Editor'),
       ('CONTENT_APPROVER', 'Content Approver'),
       ('SALES', 'Sales');

INSERT INTO identity.permissions (code, description)
VALUES ('identity:manage', 'Manage admin accounts and their roles'),
       ('catalog:read', 'View the product catalogue in the admin'),
       ('catalog:write', 'Create and change products, categories and brands'),
       ('content:write', 'Write and edit content'),
       ('content:publish', 'Approve and publish content'),
       ('quotation:manage', 'Handle quotation requests');

-- The administrator may do everything; a migration that adds a permission grants it here too. What the other roles may do
-- is decided with the module that owns the permission.
INSERT INTO identity.role_permissions (role_code, permission_code)
SELECT 'ADMINISTRATOR', code
FROM identity.permissions;
