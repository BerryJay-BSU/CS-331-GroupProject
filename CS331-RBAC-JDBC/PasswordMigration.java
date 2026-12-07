import java.sql.*;
import java.util.*;

/**
 * Converts existing plaintext demo passwords into salted hashes.
 * Run with the old CLI and web application stopped.
 */
public final class PasswordMigration {

  public static void main(String[] args) throws Exception {
    try (Connection db = DatabaseConnection.makeConnection()) {
      db.setAutoCommit(false);

      try {
        List<Map.Entry<Integer, String>> changes = new ArrayList<>();

        // Lock the account rows while preparing their updated values.
        try (PreparedStatement select = db.prepareStatement(
            "SELECT ID, DemoPassword FROM UserAccount FOR UPDATE");
            ResultSet rows = select.executeQuery()) {

          while (rows.next()) {
            String storedPassword = rows.getString("DemoPassword");

            // Skip already encoded values so rerunning does not hash a hash.
            if (storedPassword.startsWith("pbkdf2-sha256:")) {
              continue;
            }

            if (storedPassword.isEmpty()) {
              throw new IllegalStateException(
                  "An account has an empty password. Migration cancelled.");
            }

            changes.add(Map.entry(
                rows.getInt("ID"),
                PasswordHasher.hash(storedPassword)));
          }
        }

        // Store the encoded values using the existing column.
        try (PreparedStatement update = db.prepareStatement(
            "UPDATE UserAccount SET DemoPassword = ? WHERE ID = ?")) {

          for (var change : changes) {
            update.setString(1, change.getValue());
            update.setInt(2, change.getKey());
            update.executeUpdate();
          }
        }

        db.commit();

        System.out.println(
            "Password migration complete. Accounts converted: "
                + changes.size());

      } catch (Exception failure) {
        db.rollback();
        throw failure;
      }
    }
  }
}
