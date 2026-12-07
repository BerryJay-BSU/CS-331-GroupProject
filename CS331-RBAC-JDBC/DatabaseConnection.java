import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

/**
 * This class is responsible for establishing a connection to the database.
 * It contains a single static method, makeConnection, which returns a
 * Connection
 * object that can be used to interact with the database.
 * Connection settings come from the environment so the same project can use a
 * local MySQL server or an Onyx sandbox.
 */

public class DatabaseConnection {
  /**
   * Establishes a connection to the database.
   * 
   * @return A connection that the caller is responsible for closing.
   * @throws SQLException if the settings are missing or the connection fails.
   */
  public static Connection makeConnection() throws SQLException {
    // Port 13306 is the laptop end of the documented SSH tunnel to Onyx.
    String url = System.getenv().getOrDefault(
        "CS331_DB_URL", "jdbc:mysql://127.0.0.1:13306/cs331_rbac");
    String username = System.getenv("CS331_DB_USER");
    String password = System.getenv("CS331_DB_PASSWORD");
    if (username == null || username.isBlank() || password == null) {
      throw new SQLException("Set CS331_DB_USER and CS331_DB_PASSWORD before running the project.");
    }
    java.util.Properties settings = new java.util.Properties();

    settings.setProperty("user", username);
    settings.setProperty("password", password);
    settings.setProperty("connectTimeout", "5000");
    settings.setProperty("socketTimeout", "10000");

    return DriverManager.getConnection(url, settings);  
  }
}
