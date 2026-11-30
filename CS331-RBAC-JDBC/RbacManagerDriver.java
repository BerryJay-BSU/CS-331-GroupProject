import java.io.Console;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Scanner;

/** Adapts GradeManagerDriver's command loop into a database review tool. */
public class RbacManagerDriver {
  public static void main(String[] args) {
    try (Scanner shell = new Scanner(System.in); RbacManager manager = new RbacManager()) {
      RbacManager.User currentUser = null;
      System.out.println("RBAC database connected. Type help for commands.");
      while (shell.hasNextLine()) {
        String command = shell.nextLine().trim();
        try {
          if (command.equals("exit")) {
            break;
          }
          if (command.equals("help")) {
            printHelp();
            continue;
          }
          if (command.equals("login")) {
            if (currentUser != null) {
              System.out.println("Log out before signing in to another account.");
              continue;
            }
            String username = readLine(shell, "Username: ");
            String password = readPassword(shell);
            currentUser = manager.authenticate(username, password).orElse(null);
            System.out.println(currentUser == null ? "Login failed." : "Signed in as " + currentUser.username());
            continue;
          }
          if (command.equals("logout")) {
            currentUser = null;
            System.out.println("Signed out.");
            continue;
          }
          if (command.isBlank()) {
            continue;
          }
          if (currentUser == null) {
            System.out.println("Log in first.");
            continue;
          }
          int actorId = currentUser.id();
          switch (command) {
            case "whoami":
              System.out.println(manager.getCurrentUser(actorId));
              break;
            case "permissions":
              System.out.println(manager.getPermissions(actorId));
              break;
            case "resources":
              for (RbacManager.Resource resource : manager.listResources(actorId)) {
                System.out.println(resource.id() + " - " + resource.title());
              }
              break;
            case "view-resource": {
              int resourceId = readId(shell, "Resource ID: ");
              RbacManager.Resource resource = manager.getResource(actorId, resourceId);
              System.out.println(resource.title());
              System.out.println(resource.content());
              break;
            }
            case "edit-resource": {
              int resourceId = readId(shell, "Resource ID: ");
              String content = readLine(shell, "New content (one line): ");
              manager.updateResource(actorId, resourceId, content);
              System.out.println("Resource content saved.");
              break;
            }
            case "users":
              manager.listUsers(actorId).forEach(System.out::println);
              break;
            case "roles":
              manager.listRoles(actorId).forEach(System.out::println);
              break;
            case "permission-catalog":
              manager.listPermissions(actorId).forEach(System.out::println);
              break;
            case "create-user": {
              String username = readLine(shell, "New username: ");
              String password = readPassword(shell);
              int roleId = readId(shell, "Role ID: ");
              int userId = manager.createUser(actorId, username, password, roleId);
              System.out.println("Created user " + userId);
              break;
            }
            case "create-role": {
              String name = readLine(shell, "Role name: ");
              List<String> permissions = readPermissions(shell);
              int roleId = manager.createRole(actorId, name, permissions);
              System.out.println("Created role " + roleId);
              break;
            }
            case "assign-role": {
              int userId = readId(shell, "User ID: ");
              int roleId = readId(shell, "Role ID: ");
              manager.assignRole(actorId, userId, roleId);
              System.out.println("Role assignment saved.");
              break;
            }
            case "role-permissions":
              System.out.println(manager.getRolePermissions(actorId, readId(shell, "Role ID: ")));
              break;
            case "edit-role-permissions": {
              int roleId = readId(shell, "Role ID: ");
              manager.updateRolePermissions(actorId, roleId, readPermissions(shell));
              System.out.println("Role permissions saved.");
              break;
            }
            default:
              System.out.println("Unknown command. Type help for commands.");
          }
        } catch (SQLException failure) {
          System.out.println("Database operation failed (SQLState " + failure.getSQLState() + ").");
        } catch (IllegalArgumentException | RbacManager.AccessDeniedException failure) {
          System.out.println(failure.getMessage());
        }
      }
    } catch (SQLException failure) {
      System.out.println("Database connection failed. Check the SSH tunnel and CS331_DB settings.");
      System.out.println("SQLState: " + failure.getSQLState());
    }
  }

  private static String readLine(Scanner shell, String prompt) {
    System.out.print(prompt);
    if (!shell.hasNextLine()) {
      throw new IllegalArgumentException("Input ended before the command was complete.");
    }
    return shell.nextLine();
  }

  private static String readPassword(Scanner shell) {
    Console console = System.console();
    if (console == null) {
      return readLine(shell, "Demo password (visible in this console): ");
    }
    char[] password = console.readPassword("Demo password: ");
    if (password == null) {
      throw new IllegalArgumentException("Input ended before a password was provided.");
    }
    String value = new String(password);
    Arrays.fill(password, '\0');
    return value;
  }

  private static int readId(Scanner shell, String prompt) {
    return Integer.parseInt(readLine(shell, prompt).trim());
  }

  private static List<String> readPermissions(Scanner shell) {
    String input = readLine(shell, "Permission codes, separated by commas (blank for none): ");
    return Arrays.stream(input.split(","))
        .map(String::trim)
        .filter(code -> !code.isEmpty())
        .toList();
  }

  private static void printHelp() {
    System.out.println("""
        login
        logout
        whoami
        permissions
        resources
        view-resource
        edit-resource
        users
        roles
        permission-catalog
        create-user
        create-role
        assign-role
        role-permissions
        edit-role-permissions
        help
        exit
        """);
  }
}
