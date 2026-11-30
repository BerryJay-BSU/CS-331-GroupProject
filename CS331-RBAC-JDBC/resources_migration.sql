-- Apply to the existing cs331_rbac database after importing the original schema.
-- Also run after schema.sql and dump.sql when setting up a fresh database.
USE cs331_rbac;

CREATE TABLE IF NOT EXISTS Resource (
    ID INT PRIMARY KEY AUTO_INCREMENT,
    Title VARCHAR(120) NOT NULL UNIQUE,
    Content TEXT NOT NULL,
    ViewPermission VARCHAR(80) NOT NULL,
    EditPermission VARCHAR(80) NOT NULL,
    FOREIGN KEY (ViewPermission) REFERENCES Permission(Code),
    FOREIGN KEY (EditPermission) REFERENCES Permission(Code)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS SchemaMigration (
    Name VARCHAR(80) PRIMARY KEY,
    AppliedAt TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB;

START TRANSACTION;

INSERT INTO SchemaMigration (Name)
SELECT '001_resources'
WHERE NOT EXISTS (SELECT 1 FROM SchemaMigration WHERE Name = '001_resources');
SET @apply_resources = (ROW_COUNT() = 1);

INSERT INTO Permission (Code, Description)
SELECT additions.Code, additions.Description
FROM (
    SELECT 'general.view' AS Code, 'View the general information page' AS Description
    UNION ALL SELECT 'general.edit', 'Edit the general information page'
    UNION ALL SELECT 'staff.view', 'View the staff notes page'
    UNION ALL SELECT 'staff.edit', 'Edit the staff notes page'
) AS additions
WHERE @apply_resources
  AND NOT EXISTS (SELECT 1 FROM Permission p WHERE p.Code = additions.Code);

-- Add the agreed defaults by role name rather than assuming numerical role IDs.
-- Existing administrative permissions, custom roles, and account assignments remain.
INSERT INTO RolePermission (RoleID, PermissionCode)
SELECT r.ID, p.Code
FROM Role r CROSS JOIN Permission p
WHERE @apply_resources
  AND (
      (r.Name IN ('Admin', 'Developer')
       AND p.Code IN ('general.view', 'general.edit', 'staff.view', 'staff.edit'))
      OR (r.Name = 'User' AND p.Code = 'general.view')
  )
  AND NOT EXISTS (
      SELECT 1 FROM RolePermission rp WHERE rp.RoleID = r.ID AND rp.PermissionCode = p.Code
  );

INSERT INTO Resource (Title, Content, ViewPermission, EditPermission)
SELECT additions.Title, additions.Content, additions.ViewPermission, additions.EditPermission
FROM (
    SELECT 'General information' AS Title,
           'Welcome to C-Smooth LLC. This page contains fictional company announcements.' AS Content,
           'general.view' AS ViewPermission, 'general.edit' AS EditPermission
    UNION ALL
    SELECT 'Staff notes',
           'Fictional internal notes: prepare the RBAC demonstration and review the project schedule.',
           'staff.view', 'staff.edit'
) AS additions
WHERE @apply_resources
  AND NOT EXISTS (SELECT 1 FROM Resource r WHERE r.Title = additions.Title);

COMMIT;
