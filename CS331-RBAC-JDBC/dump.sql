-- Run once after schema.sql on a fresh RBAC database.
-- Uses fictional plaintext passwords for the classroom prototype.
-- A duplicate seed causes an error instead of resetting existing data.
USE cs331_rbac;
START TRANSACTION;

INSERT INTO Permission (Code, Description) VALUES
('users.manage', 'Create accounts, list accounts, and assign roles'),
('roles.manage', 'Create roles, select permissions, and edit role permissions');

INSERT INTO Role (Name) VALUES ('Admin'), ('Developer'), ('User');

INSERT INTO RolePermission (RoleID, PermissionCode)
SELECT r.ID, p.Code FROM Role r CROSS JOIN Permission p WHERE r.Name = 'Admin';

INSERT INTO UserAccount (Username, DemoPassword, RoleID)
SELECT 'admin_demo', 'AdminDemo331!', ID FROM Role WHERE Name = 'Admin';
INSERT INTO UserAccount (Username, DemoPassword, RoleID)
SELECT 'developer_demo', 'DeveloperDemo331!', ID FROM Role WHERE Name = 'Developer';
INSERT INTO UserAccount (Username, DemoPassword, RoleID)
SELECT 'user_demo', 'UserDemo331!', ID FROM Role WHERE Name = 'User';

COMMIT;
