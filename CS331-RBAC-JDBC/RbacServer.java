import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.SecureRandom;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;

/** Local web server. Actor IDs come from server-owned sessions. */
public final class RbacServer {
  private static final String COOKIE = "CS331_SESSION";
  private static final SecureRandom RANDOM = new SecureRandom();

  private final Map<String, Integer> sessions = new ConcurrentHashMap<>();
  private final AuditLog audit;
  private final Path webRoot;
  private final String authority;

  private RbacServer(Path webRoot, int port) throws IOException {
    this.webRoot = webRoot.toAbsolutePath().normalize();
    this.authority = "127.0.0.1:" + port;
    this.audit = new AuditLog(Path.of("log.txt"));
  }

  public static void main(String[] args) throws Exception {
    int port = Integer.parseInt(
        System.getenv().getOrDefault("CS331_HTTP_PORT", "8080"));

    if (port < 1024 || port > 65535) {
      throw new IllegalArgumentException(
          "Use a port from 1024 to 65535.");
    }

    Path root = Path.of(
        args.length == 0 ? "../CS331-RBAC-FrontEnd" : args[0]);

    for (String file : List.of("index.html", "app.js", "styles.css")) {
      if (!Files.isRegularFile(root.resolve(file))) {
        throw new IOException("Missing frontend file: " + file);
      }
    }

    // Verify database setup before accepting browser requests.
    try (Connection db = DatabaseConnection.makeConnection();
        Statement stmt = db.createStatement()) {

      try (ResultSet rows = stmt.executeQuery(
          "SELECT COUNT(*) FROM SchemaMigration "
              + "WHERE Name='001_resources'")) {
        rows.next();

        if (rows.getInt(1) != 1) {
          throw new IllegalStateException(
              "Apply resources_migration.sql first.");
        }
      }

      try (ResultSet rows = stmt.executeQuery(
          "SELECT COUNT(*) FROM UserAccount "
              + "WHERE DemoPassword NOT LIKE 'pbkdf2-sha256:%'")) {
        rows.next();

        if (rows.getInt(1) != 0) {
          throw new IllegalStateException(
              "Run PasswordMigration with the server stopped first.");
        }
      }
    }

    RbacServer app = new RbacServer(root, port);

    HttpServer server = HttpServer.create(
        new InetSocketAddress("127.0.0.1", port), 32);

    ExecutorService workers = Executors.newFixedThreadPool(8);
    server.setExecutor(workers);
    server.createContext("/", app::handle);

    Runtime.getRuntime().addShutdownHook(new Thread(() -> {
      server.stop(1);
      workers.shutdown();
    }));

    app.audit.append("SYSTEM", "SERVER_START", "SUCCESS");
    server.start();

    System.out.println(
        "RBAC website ready: http://127.0.0.1:" + port);
    System.out.println(
        "Keep this terminal and the SSH tunnel open. "
            + "Ctrl+C stops the website.");
  }

  private void handle(HttpExchange exchange) throws IOException {
    try {
      exchange.getResponseHeaders().set("Cache-Control", "no-store");
      exchange.getResponseHeaders().set(
          "X-Content-Type-Options", "nosniff");
      exchange.getResponseHeaders().set("X-Frame-Options", "DENY");
      exchange.getResponseHeaders().set(
          "Referrer-Policy", "same-origin");

      // Existing UI uses inline event handlers and styles.
      exchange.getResponseHeaders().set(
          "Content-Security-Policy",
          "default-src 'self'; "
              + "script-src 'self' 'unsafe-inline'; "
              + "style-src 'self' 'unsafe-inline'; "
              + "connect-src 'self'; "
              + "frame-ancestors 'none'; "
              + "base-uri 'none'; "
              + "form-action 'self'");

      if (!authority.equals(
          exchange.getRequestHeaders().getFirst("Host"))) {
        send(exchange, 403, Map.of(
            "error",
            "Open the exact 127.0.0.1 address printed by the server."));
        return;
      }

      String path = exchange.getRequestURI().getPath();

      if (path.startsWith("/api/")) {
        api(exchange, path);
      } else {
        serveStatic(exchange, path);
      }
    } finally {
      exchange.close();
    }
  }

  private void api(HttpExchange x, String path) throws IOException {
    String method = x.getRequestMethod();

    String action = method + " "
        + (path.length() > 200 ? path.substring(0, 200) : path);

    String actor = "ANONYMOUS";
    int status = 200;
    Object result;

    try {
      if (method.equals("OPTIONS")) {
        throw new ApiError(
            403, "Cross-origin API access is disabled.");
      }

      boolean mutation = !method.equals("GET");

      if (mutation) {
        String origin = x.getRequestHeaders().getFirst("Origin");

        if (!"1".equals(
            x.getRequestHeaders().getFirst("X-RBAC-Request"))
            || (origin != null
                && !origin.equals("http://" + authority))) {
          throw new ApiError(
              403, "Same-origin request header required.");
        }

        String contentType = Optional.ofNullable(
            x.getRequestHeaders().getFirst("Content-Type"))
            .orElse("")
            .split(";", 2)[0]
            .trim();

        if (!"application/json".equalsIgnoreCase(contentType)) {
          throw new ApiError(415, "Send application/json.");
        }
      }

      Integer actorId = sessions.get(sessionCookie(x));

      if (actorId != null) {
        actor = "userId=" + actorId;
      }

      if (method.equals("GET")
          && path.equals("/api/state")
          && actorId == null) {
        result = emptyState();
      } else {
        try (RbacManager manager = new RbacManager()) {
          if (actorId != null) {
            actor = manager.getCurrentUser(actorId).username()
                + "#" + actorId;
          }

          if (method.equals("POST")
              && path.equals("/api/login")) {
            Map<String, Object> body = body(x);

            String username =
                string(body, "username", 80, false).trim();
            String password =
                string(body, "password", 1024, false);

            actor = "login=" + username;
            audit.append(actor, action, "ATTEMPT");

            Optional<RbacManager.User> user =
                manager.authenticate(username, password);

            if (user.isEmpty()) {
              throw new ApiError(
                  401, "Invalid username or password.");
            }

            if (sessions.size() >= 1024 && actorId == null) {
              throw new ApiError(
                  429,
                  "Restart the demo server to clear old sessions.");
            }

            // Invalidate an existing token before creating a new one.
            sessions.remove(sessionCookie(x));

            byte[] bytes = new byte[32];
            RANDOM.nextBytes(bytes);

            String token = Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(bytes);

            sessions.put(token, user.get().id());

            x.getResponseHeaders().add(
                "Set-Cookie",
                COOKIE + "=" + token
                    + "; Path=/; HttpOnly; SameSite=Strict");

            actor = user.get().username() + "#" + user.get().id();
            result = Map.of("ok", true);

          } else if (method.equals("POST")
              && path.equals("/api/logout")) {
            sessions.remove(sessionCookie(x));

            x.getResponseHeaders().add(
                "Set-Cookie",
                COOKIE + "=; Path=/; Max-Age=0; "
                    + "HttpOnly; SameSite=Strict");

            result = Map.of("ok", true);

          } else {
            if (actorId == null) {
              throw new ApiError(401, "Log in first.");
            }

            // Record an attempt before a database mutation.
            if (mutation) {
              audit.append(actor, action, "ATTEMPT");
            }

            result = route(x, manager, actorId, method, path);
          }
        }
      }
    } catch (ApiError e) {
      status = e.status;
      result = Map.of("error", e.getMessage());

    } catch (RbacManager.AccessDeniedException e) {
      status = 403;
      result = Map.of("error", "Access denied.");

    } catch (IllegalArgumentException e) {
      status = 400;
      result = Map.of(
          "error",
          "Invalid input. Check field lengths, IDs, "
              + "and permission codes.");

    } catch (SQLException e) {
      String sqlState = e.getSQLState();
      boolean conflict =
          sqlState != null && sqlState.startsWith("23");

      status = conflict ? 409 : 503;

      result = Map.of(
          "error",
          conflict
              ? "Duplicate name or an invalid role/permission reference."
              : "Database unavailable. Check the Onyx sandbox, "
                  + "SSH tunnel, and server environment settings.");

      System.err.println(
          "Database request failed; SQLState=" + sqlState);

    } catch (Exception e) {
      status = 500;
      result = Map.of(
          "error",
          "Server error. Check the server terminal "
              + "before retrying a change.");

      System.err.println(
          "Request failed: " + e.getClass().getSimpleName());
    }

    try {
      String outcome =
          status < 400 ? "SUCCESS"
              : status < 500 ? "DENIED" : "ERROR";

      audit.append(actor, action, outcome);

    } catch (IOException failure) {
      // A database change may commit before its completion log fails.
      status = 503;

      result = Map.of(
          "error",
          "Audit file write failed. A change may already be saved. "
              + "Refresh and inspect before retrying.");

      System.err.println(
          "Cannot append log.txt. Stop the demo "
              + "and check disk permissions.");
    }

    send(x, status, result);
  }

  private Object route(
      HttpExchange x,
      RbacManager manager,
      int actor,
      String method,
      String path) throws SQLException, IOException {

    if (method.equals("GET") && path.equals("/api/state")) {
      return state(manager, actor);
    }

    if (path.matches("/api/resources/[1-9][0-9]*")) {
      int id = pathId(path);

      if (method.equals("GET")) {
        return manager.getResource(actor, id);
      }

      if (method.equals("PUT")) {
        manager.updateResource(
            actor,
            id,
            string(body(x), "content", 12000, true));

        return Map.of("ok", true);
      }
    }

    if (method.equals("POST") && path.equals("/api/users")) {
      Map<String, Object> b = body(x);

      int id = manager.createUser(
          actor,
          string(b, "username", 80, false).trim(),
          string(b, "password", 1024, false),
          number(b, "roleId"));

      return Map.of("id", id);
    }

    if (method.equals("PUT")
        && path.matches("/api/users/[1-9][0-9]*/role")) {
      manager.assignRole(
          actor,
          Integer.parseInt(path.split("/")[3]),
          number(body(x), "roleId"));

      return Map.of("ok", true);
    }

    if (method.equals("POST") && path.equals("/api/roles")) {
      Map<String, Object> b = body(x);

      int id = manager.createRole(
          actor,
          string(b, "name", 80, false).trim(),
          permissions(b));

      return Map.of("id", id);
    }

    if (method.equals("PUT")
        && path.matches("/api/roles/[1-9][0-9]*/permissions")) {
      manager.updateRolePermissions(
          actor,
          Integer.parseInt(path.split("/")[3]),
          permissions(body(x)));

      return Map.of("ok", true);
    }

    throw new ApiError(404, "Unknown API endpoint or method.");
  }

  private Map<String, Object> state(
      RbacManager manager, int actor) throws SQLException {

    Set<String> perms = manager.getPermissions(actor);
    Map<String, Object> state = new LinkedHashMap<>();

    state.put("currentUser", manager.getCurrentUser(actor));
    state.put("permissions", perms);
    state.put("resources", manager.listResources(actor));

    state.put(
        "users",
        perms.contains("users.manage")
            ? manager.listUsers(actor) : List.of());

    List<Map<String, Object>> roles = new ArrayList<>();

    if (perms.contains("users.manage")
        || perms.contains("roles.manage")) {
      for (var role : manager.listRoles(actor)) {
        roles.add(Map.of(
            "id", role.id(),
            "name", role.name(),
            "permissions",
            perms.contains("roles.manage")
                ? manager.getRolePermissions(actor, role.id())
                : List.of()));
      }
    }

    state.put("roles", roles);

    state.put(
        "permissionsCatalog",
        perms.contains("roles.manage")
            ? manager.listPermissions(actor) : List.of());

    // Audit viewing uses the existing roles.manage permission.
    state.put(
        "auditLogs",
        perms.contains("roles.manage")
            ? audit.recent() : List.of());

    return state;
  }

  private static Map<String, Object> emptyState() {
    Map<String, Object> state = new LinkedHashMap<>();
    state.put("currentUser", null);

    for (String key : List.of(
        "permissions",
        "resources",
        "users",
        "roles",
        "permissionsCatalog",
        "auditLogs")) {
      state.put(key, List.of());
    }

    return state;
  }

  private static String sessionCookie(HttpExchange x) {
    String cookies = x.getRequestHeaders().getFirst("Cookie");

    if (cookies != null) {
      for (String part : cookies.split(";")) {
        String[] pair = part.trim().split("=", 2);

        if (pair.length == 2 && pair[0].equals(COOKIE)) {
          return pair[1];
        }
      }
    }

    return "";
  }

  private static int pathId(String path) {
    return Integer.parseInt(
        path.substring(path.lastIndexOf('/') + 1));
  }

  private static Map<String, Object> body(
      HttpExchange x) throws IOException {
    byte[] bytes = x.getRequestBody().readNBytes(65537);

    if (bytes.length > 65536) {
      throw new ApiError(413, "Request exceeds 64 KiB.");
    }

    return Json.object(
        new String(bytes, StandardCharsets.UTF_8));
  }

  private static String string(
      Map<String, Object> b,
      String key,
      int max,
      boolean emptyAllowed) {

    Object value = b.get(key);

    if (!(value instanceof String s)
        || s.length() > max
        || (!emptyAllowed && s.isBlank())) {
      throw new IllegalArgumentException("Invalid " + key);
    }

    return s;
  }

  private static int number(
      Map<String, Object> b, String key) {
    Object value = b.get(key);

    if (!(value instanceof Long n)
        || n < 1
        || n > Integer.MAX_VALUE) {
      throw new IllegalArgumentException("Invalid ID");
    }

    return n.intValue();
  }

  private static List<String> permissions(
      Map<String, Object> b) {
    Object value = b.get("permissions");

    if (!(value instanceof List<?> list) || list.size() > 100) {
      throw new IllegalArgumentException("Invalid permissions");
    }

    List<String> result = new ArrayList<>();

    for (Object item : list) {
      if (!(item instanceof String s)
          || s.isBlank()
          || s.length() > 80) {
        throw new IllegalArgumentException("Invalid permission");
      }

      result.add(s);
    }

    return result;
  }

  private void serveStatic(
      HttpExchange x, String path) throws IOException {

    String file = switch (path) {
      case "/", "/index.html" -> "index.html";
      case "/app.js" -> "app.js";
      case "/styles.css" -> "styles.css";
      default -> null;
    };

    if (!x.getRequestMethod().equals("GET") || file == null) {
      send(x, 404, Map.of("error", "Not found."));
      return;
    }

    byte[] bytes = Files.readAllBytes(webRoot.resolve(file));

    String contentType = switch (file) {
      case "app.js" -> "text/javascript; charset=utf-8";
      case "styles.css" -> "text/css; charset=utf-8";
      default -> "text/html; charset=utf-8";
    };

    x.getResponseHeaders().set("Content-Type", contentType);
    x.sendResponseHeaders(200, bytes.length);
    x.getResponseBody().write(bytes);
  }

  private static void send(
      HttpExchange x, int status, Object data) throws IOException {

    byte[] bytes = Json.stringify(data)
        .getBytes(StandardCharsets.UTF_8);

    x.getResponseHeaders().set(
        "Content-Type", "application/json; charset=utf-8");

    x.sendResponseHeaders(status, bytes.length);
    x.getResponseBody().write(bytes);
  }

  private static final class ApiError extends RuntimeException {
    final int status;

    ApiError(int status, String message) {
      super(message);
      this.status = status;
    }
  }
}