-- Execute using the Onyx sandbox account that can create databases and tables.
CREATE DATABASE IF NOT EXISTS cs331_rbac CHARACTER SET utf8mb4;
USE cs331_rbac;

CREATE TABLE IF NOT EXISTS Role (
    ID INT PRIMARY KEY AUTO_INCREMENT,
    Name VARCHAR(80) NOT NULL UNIQUE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS Permission (
    Code VARCHAR(80) PRIMARY KEY,
    Description VARCHAR(255) NOT NULL
) ENGINE=InnoDB;

-- One role can have any combination of the available permissions.
CREATE TABLE IF NOT EXISTS RolePermission (
    RoleID INT NOT NULL,
    PermissionCode VARCHAR(80) NOT NULL,
    PRIMARY KEY (RoleID, PermissionCode),
    FOREIGN KEY (RoleID) REFERENCES Role(ID),
    FOREIGN KEY (PermissionCode) REFERENCES Permission(Code)
) ENGINE=InnoDB;

-- Draft model: one role per account.
CREATE TABLE IF NOT EXISTS UserAccount (
    ID INT PRIMARY KEY AUTO_INCREMENT,
    Username VARCHAR(80) NOT NULL UNIQUE,
    DemoPassword VARCHAR(255) NOT NULL,
    RoleID INT NOT NULL,
    FOREIGN KEY (RoleID) REFERENCES Role(ID)
) ENGINE=InnoDB;

-- Each editable text page requires its own view and edit permissions.
CREATE TABLE IF NOT EXISTS Resource (
    ID INT PRIMARY KEY AUTO_INCREMENT,
    Title VARCHAR(120) NOT NULL UNIQUE,
    Content TEXT NOT NULL,
    ViewPermission VARCHAR(80) NOT NULL,
    EditPermission VARCHAR(80) NOT NULL,
    FOREIGN KEY (ViewPermission) REFERENCES Permission(Code),
    FOREIGN KEY (EditPermission) REFERENCES Permission(Code)
) ENGINE=InnoDB;

-- Records completed migrations so rerunning one preserves later role/page edits.
CREATE TABLE IF NOT EXISTS SchemaMigration (
    Name VARCHAR(80) PRIMARY KEY,
    AppliedAt TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB;
