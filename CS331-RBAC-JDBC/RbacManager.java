import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Adapts GradeManager's connection, prepared statements, and result processing
 * to the RBAC database. Results are returned so a web backend can use them.
 * Use a separate manager per web request, and close it with try-with-resources.
 */
public class RbacManager implements AutoCloseable {
  private final Connection connection;

  // User records never contain the stored password.
  public record User(int id, String username, int roleId, String roleName) {}
  public record Role(int id, String name) {}
  public record Permission(String code, String description) {}
  public record Resource(int id, String title, String content, String viewPermission, String editPermission) {}

  public static class AccessDeniedException extends SecurityException {
    public AccessDeniedException() {
      super("Access denied.");
    }
  }

  public RbacManager() throws SQLException {
    this.connection = DatabaseConnection.makeConnection();
  }

  @Override
  public void close() throws SQLException {
    connection.close();
  }

  /** Basic classroom login. Compare in Java so password checks are case-sensitive. */
  public Optional<User> authenticate(String username, String password) throws SQLException {
    String query = """
        SELECT u.ID, u.Username, u.DemoPassword, u.RoleID, r.Name AS RoleName
        FROM UserAccount u JOIN Role r ON r.ID = u.RoleID
        WHERE u.Username = ?
        """;
    try (PreparedStatement stmt = connection.prepareStatement(query)) {
      stmt.setString(1, username);
      try (ResultSet results = stmt.executeQuery()) {
        if (results.next() && PasswordHasher.verify(password, results.getString("DemoPassword"))) {
          return Optional.of(readUser(results));
        }
        return Optional.empty();
      }
    }
  }

  /** actorId must come from the authenticated session maintained by the caller. */
  public User getCurrentUser(int actorId) throws SQLException {
    String query = """
        SELECT u.ID, u.Username, u.RoleID, r.Name AS RoleName
        FROM UserAccount u JOIN Role r ON r.ID = u.RoleID WHERE u.ID = ?
        """;
    try (PreparedStatement stmt = connection.prepareStatement(query)) {
      stmt.setInt(1, actorId);
      try (ResultSet results = stmt.executeQuery()) {
        if (!results.next()) {
          throw new AccessDeniedException();
        }
        return readUser(results);
      }
    }
  }

  /** Fresh database lookup means role changes take effect on the next operation. */
  public Set<String> getPermissions(int actorId) throws SQLException {
    String query = """
        SELECT rp.PermissionCode FROM UserAccount u
        JOIN RolePermission rp ON rp.RoleID = u.RoleID
        WHERE u.ID = ? ORDER BY rp.PermissionCode
        """;
    try (PreparedStatement stmt = connection.prepareStatement(query)) {
      stmt.setInt(1, actorId);
      try (ResultSet results = stmt.executeQuery()) {
        Set<String> permissions = new LinkedHashSet<>();
        while (results.next()) {
          permissions.add(results.getString("PermissionCode"));
        }
        return permissions;
      }
    }
  }

  public boolean hasPermission(int actorId, String permissionCode) throws SQLException {
    return getPermissions(actorId).contains(permissionCode);
  }

  private void requirePermission(int actorId, String permissionCode) throws SQLException {
    if (!hasPermission(actorId, permissionCode)) {
      throw new AccessDeniedException();
    }
  }

  /** Returns only pages the authenticated account has permission to view. */
  public List<Resource> listResources(int actorId) throws SQLException {
    getCurrentUser(actorId);
    String query = """
        SELECT r.ID, r.Title, r.Content, r.ViewPermission, r.EditPermission
        FROM Resource r
        JOIN UserAccount u ON u.ID = ?
        JOIN RolePermission rp ON rp.RoleID = u.RoleID AND rp.PermissionCode = r.ViewPermission
        ORDER BY r.ID
        """;
    try (PreparedStatement stmt = connection.prepareStatement(query)) {
      stmt.setInt(1, actorId);
      try (ResultSet results = stmt.executeQuery()) {
        List<Resource> resources = new ArrayList<>();
        while (results.next()) {
          resources.add(readResource(results));
        }
        return resources;
      }
    }
  }

  /** Missing and inaccessible pages both produce AccessDeniedException. */
  public Resource getResource(int actorId, int resourceId) throws SQLException {
    String query = """
        SELECT r.ID, r.Title, r.Content, r.ViewPermission, r.EditPermission
        FROM Resource r
        JOIN UserAccount u ON u.ID = ?
        JOIN RolePermission rp ON rp.RoleID = u.RoleID AND rp.PermissionCode = r.ViewPermission
        WHERE r.ID = ?
        """;
    try (PreparedStatement stmt = connection.prepareStatement(query)) {
      stmt.setInt(1, actorId);
      stmt.setInt(2, resourceId);
      try (ResultSet results = stmt.executeQuery()) {
        if (!results.next()) {
          throw new AccessDeniedException();
        }
        return readResource(results);
      }
    }
  }

  /** Requires both view and edit permissions, even when saving identical content. */
  public void updateResource(int actorId, int resourceId, String content) throws SQLException {
    if (content == null || content.length() > 12000) {
      throw new IllegalArgumentException("Resource content is required.");
    }
    connection.setAutoCommit(false);
    try {
      // Hold the account, relevant grants, and page stable until the write commits.
      String accessQuery = """
          SELECT r.ID FROM Resource r
          JOIN UserAccount u ON u.ID = ?
          JOIN RolePermission viewGrant
            ON viewGrant.RoleID = u.RoleID AND viewGrant.PermissionCode = r.ViewPermission
          JOIN RolePermission editGrant
            ON editGrant.RoleID = u.RoleID AND editGrant.PermissionCode = r.EditPermission
          WHERE r.ID = ? FOR UPDATE
          """;
      try (PreparedStatement stmt = connection.prepareStatement(accessQuery)) {
        stmt.setInt(1, actorId);
        stmt.setInt(2, resourceId);
        try (ResultSet results = stmt.executeQuery()) {
          if (!results.next()) {
            throw new AccessDeniedException();
          }
        }
      }
      try (PreparedStatement stmt = connection.prepareStatement("UPDATE Resource SET Content = ? WHERE ID = ?")) {
        stmt.setString(1, content);
        stmt.setInt(2, resourceId);
        stmt.executeUpdate();
      }
      connection.commit();
    } catch (SQLException | RuntimeException failure) {
      rollback(failure);
      throw failure;
    } finally {
      if (!connection.isClosed()) {
        connection.setAutoCommit(true);
      }
    }
  }

  public List<User> listUsers(int actorId) throws SQLException {
    requirePermission(actorId, "users.manage");
    String query = """
        SELECT u.ID, u.Username, u.RoleID, r.Name AS RoleName
        FROM UserAccount u JOIN Role r ON r.ID = u.RoleID ORDER BY u.Username
        """;
    try (PreparedStatement stmt = connection.prepareStatement(query);
        ResultSet results = stmt.executeQuery()) {
      List<User> users = new ArrayList<>();
      while (results.next()) {
        users.add(readUser(results));
      }
      return users;
    }
  }

  /** Either management permission permits loading the role dropdown. */
  public List<Role> listRoles(int actorId) throws SQLException {
    Set<String> permissions = getPermissions(actorId);
    if (!permissions.contains("users.manage") && !permissions.contains("roles.manage")) {
      throw new AccessDeniedException();
    }
    try (PreparedStatement stmt = connection.prepareStatement("SELECT ID, Name FROM Role ORDER BY Name");
        ResultSet results = stmt.executeQuery()) {
      List<Role> roles = new ArrayList<>();
      while (results.next()) {
        roles.add(new Role(results.getInt("ID"), results.getString("Name")));
      }
      return roles;
    }
  }

  public List<Permission> listPermissions(int actorId) throws SQLException {
    requirePermission(actorId, "roles.manage");
    try (PreparedStatement stmt = connection.prepareStatement(
        "SELECT Code, Description FROM Permission ORDER BY Code");
        ResultSet results = stmt.executeQuery()) {
      List<Permission> permissions = new ArrayList<>();
      while (results.next()) {
        permissions.add(new Permission(results.getString("Code"), results.getString("Description")));
      }
      return permissions;
    }
  }

  /** Provides the selected checkboxes when an administrator edits an existing role. */
  public Set<String> getRolePermissions(int actorId, int roleId) throws SQLException {
    requirePermission(actorId, "roles.manage");
    try (PreparedStatement stmt = connection.prepareStatement(
        "SELECT PermissionCode FROM RolePermission WHERE RoleID = ? ORDER BY PermissionCode")) {
      stmt.setInt(1, roleId);
      try (ResultSet results = stmt.executeQuery()) {
        Set<String> permissions = new LinkedHashSet<>();
        while (results.next()) {
          permissions.add(results.getString("PermissionCode"));
        }
        return permissions;
      }
    }
  }

  public int createUser(int actorId, String username, String demoPassword, int roleId) throws SQLException {
    requirePermission(actorId, "users.manage");
if (username == null || username.isBlank() || username.length() > 80 || demoPassword == null || demoPassword.isBlank() || demoPassword.length() > 1024) {
  throw new IllegalArgumentException(
      "A username and demo password are required.");
}
    String query = "INSERT INTO UserAccount (Username, DemoPassword, RoleID) VALUES (?, ?, ?)";
    try (PreparedStatement stmt = connection.prepareStatement(query, Statement.RETURN_GENERATED_KEYS)) {
      stmt.setString(1, username);
      stmt.setString(2, PasswordHasher.hash(demoPassword));
      stmt.setInt(3, roleId);
      stmt.executeUpdate();
      return generatedId(stmt);
    }
  }

  public void assignRole(int actorId, int userId, int roleId) throws SQLException {
    requirePermission(actorId, "users.manage");
    // Check existence first so assigning an already assigned role also succeeds.
    getCurrentUser(userId);
    try (PreparedStatement stmt = connection.prepareStatement("UPDATE UserAccount SET RoleID = ? WHERE ID = ?")) {
      stmt.setInt(1, roleId);
      stmt.setInt(2, userId);
      stmt.executeUpdate();
    }
  }

  /** Creating the role and adding its permission memberships is one transaction. */
  public int createRole(int actorId, String name, Collection<String> permissions) throws SQLException {
    requirePermission(actorId, "roles.manage");
    if (name == null || name.isBlank() || name.length() > 80) {
      throw new IllegalArgumentException("A role name is required.");
    }
    Set<String> selected = new LinkedHashSet<>(permissions);
    connection.setAutoCommit(false);
    try {
      int roleId;
      try (PreparedStatement stmt = connection.prepareStatement(
          "INSERT INTO Role (Name) VALUES (?)", Statement.RETURN_GENERATED_KEYS)) {
        stmt.setString(1, name);
        stmt.executeUpdate();
        roleId = generatedId(stmt);
      }
      addRolePermissions(roleId, selected);
      connection.commit();
      return roleId;
    } catch (SQLException | RuntimeException failure) {
      rollback(failure);
      throw failure;
    } finally {
      if (!connection.isClosed()) {
        connection.setAutoCommit(true);
      }
    }
  }

  /** A failed replacement restores the original permission set on rollback. */
  public void updateRolePermissions(int actorId, int roleId, Collection<String> permissions) throws SQLException {
    requirePermission(actorId, "roles.manage");
    Set<String> selected = new LinkedHashSet<>(permissions);
    connection.setAutoCommit(false);
    try {
      // Serialize concurrent edits to the same role.
      try (PreparedStatement stmt = connection.prepareStatement("SELECT ID FROM Role WHERE ID = ? FOR UPDATE")) {
        stmt.setInt(1, roleId);
        try (ResultSet results = stmt.executeQuery()) {
          if (!results.next()) {
            throw new IllegalArgumentException("Role does not exist.");
          }
        }
      }
      try (PreparedStatement stmt = connection.prepareStatement("DELETE FROM RolePermission WHERE RoleID = ?")) {
        stmt.setInt(1, roleId);
        stmt.executeUpdate();
      }
      addRolePermissions(roleId, selected);
      connection.commit();
    } catch (SQLException | RuntimeException failure) {
      rollback(failure);
      throw failure;
    } finally {
      if (!connection.isClosed()) {
        connection.setAutoCommit(true);
      }
    }
  }

  private void addRolePermissions(int roleId, Set<String> permissions) throws SQLException {
    try (PreparedStatement stmt = connection.prepareStatement(
        "INSERT INTO RolePermission (RoleID, PermissionCode) VALUES (?, ?)")) {
      for (String permission : permissions) {
        stmt.setInt(1, roleId);
        stmt.setString(2, permission);
        stmt.executeUpdate();
      }
    }
  }

  private void rollback(Exception failure) {
    try {
      connection.rollback();
    } catch (SQLException rollbackFailure) {
      failure.addSuppressed(rollbackFailure);
      // Closing prevents an uncertain transaction from being reused or committed.
      try {
        connection.close();
      } catch (SQLException closeFailure) {
        failure.addSuppressed(closeFailure);
      }
    }
  }

  private int generatedId(PreparedStatement stmt) throws SQLException {
    try (ResultSet results = stmt.getGeneratedKeys()) {
      if (!results.next()) {
        throw new SQLException("The database did not return the new record ID.");
      }
      return results.getInt(1);
    }
  }

  private User readUser(ResultSet results) throws SQLException {
    return new User(results.getInt("ID"), results.getString("Username"),
        results.getInt("RoleID"), results.getString("RoleName"));
  }

  private Resource readResource(ResultSet results) throws SQLException {
    return new Resource(results.getInt("ID"), results.getString("Title"), results.getString("Content"),
        results.getString("ViewPermission"), results.getString("EditPermission"));
  }
}
