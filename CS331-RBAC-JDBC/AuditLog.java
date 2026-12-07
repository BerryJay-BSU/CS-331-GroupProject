import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;

public final class AuditLog {
  private final Path path;

  private final Deque<Map<String, String>> recent =
      new ArrayDeque<>();

  public AuditLog(Path path) throws IOException {
    this.path = path.toAbsolutePath();

    // Reload recent history when the application restarts.
    if (Files.exists(this.path)) {
      try (BufferedReader reader = Files.newBufferedReader(
          this.path, StandardCharsets.UTF_8)) {

        String line;

        while ((line = reader.readLine()) != null) {
          remember(Map.of(
              "line", line,
              "status", "HISTORY"));
        }
      }
    }

    // Create the file if needed and check that it is writable.
    try (var ignored = Files.newOutputStream(
        this.path,
        StandardOpenOption.CREATE,
        StandardOpenOption.APPEND)) {
    }
  }

  public synchronized void append(
      String actor,
      String action,
      String outcome) throws IOException {

    String line = Json.stringify(Map.of(
        "time", Instant.now().toString(),
        "actor", actor,
        "action", action,
        "outcome", outcome));

    Files.writeString(
        path,
        line + System.lineSeparator(),
        StandardCharsets.UTF_8,
        StandardOpenOption.CREATE,
        StandardOpenOption.APPEND);

    remember(Map.of(
        "line", line,
        "status", outcome));
  }

  private void remember(Map<String, String> entry) {
    recent.addFirst(entry);

    while (recent.size() > 200) {
      recent.removeLast();
    }
  }

  public synchronized List<Map<String, String>> recent() {
    return List.copyOf(recent);
  }
}
