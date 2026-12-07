import java.lang.reflect.RecordComponent;
import java.util.*;

/** Small dependency-free JSON codec for the classroom API. */
public final class Json {
  private Json() {}

  public static String stringify(Object value) {
    if (value == null) return "null";

    if (value instanceof String s) {
      StringBuilder out = new StringBuilder("\"");

      for (char c : s.toCharArray()) {
        switch (c) {
          case '"' -> out.append("\\\"");
          case '\\' -> out.append("\\\\");
          case '\n' -> out.append("\\n");
          case '\r' -> out.append("\\r");
          case '\t' -> out.append("\\t");
          default -> {
            if (c < 32) {
              out.append(String.format("\\u%04x", (int) c));
            } else {
              out.append(c);
            }
          }
        }
      }

      return out.append('"').toString();
    }

    if (value instanceof Boolean || value instanceof Number) {
      return value.toString();
    }

    if (value instanceof Map<?, ?> map) {
      StringJoiner out = new StringJoiner(",", "{", "}");

      map.forEach((key, item) ->
          out.add(stringify(key.toString()) + ":" + stringify(item)));

      return out.toString();
    }

    if (value instanceof Iterable<?> items) {
      StringJoiner out = new StringJoiner(",", "[", "]");

      for (Object item : items) {
        out.add(stringify(item));
      }

      return out.toString();
    }

    if (value.getClass().isRecord()) {
      Map<String, Object> map = new LinkedHashMap<>();

      try {
        for (RecordComponent component
            : value.getClass().getRecordComponents()) {
          map.put(
              component.getName(),
              component.getAccessor().invoke(value));
        }
      } catch (ReflectiveOperationException e) {
        throw new IllegalStateException(e);
      }

      return stringify(map);
    }

    throw new IllegalArgumentException("Unsupported JSON type.");
  }

  public static Map<String, Object> object(String input) {
    Parser parser = new Parser(input);
    Object result = parser.value(0);
    parser.space();

    if (parser.index != input.length()
        || !(result instanceof Map<?, ?>)) {
      throw bad();
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> map = (Map<String, Object>) result;

    return map;
  }

  private static IllegalArgumentException bad() {
    return new IllegalArgumentException("Invalid JSON request.");
  }

  private static final class Parser {
    final String text;
    int index;

    Parser(String text) {
      this.text = text;
    }

    void space() {
      while (index < text.length()
          && " \t\n\r".indexOf(text.charAt(index)) >= 0) {
        index++;
      }
    }

    char take() {
      if (index == text.length()) throw bad();
      return text.charAt(index++);
    }

    boolean eat(char expected) {
      space();

      if (index < text.length()
          && text.charAt(index) == expected) {
        index++;
        return true;
      }

      return false;
    }

    Object value(int depth) {
      if (depth > 16) throw bad();

      space();
      if (index == text.length()) throw bad();

      char c = text.charAt(index);

      if (c == '"') return string();

      if (c == '{') {
        index++;
        Map<String, Object> map = new LinkedHashMap<>();

        if (eat('}')) return map;

        do {
          space();

          if (index == text.length()
              || text.charAt(index) != '"') {
            throw bad();
          }

          String key = string();

          if (!eat(':') || map.containsKey(key)) {
            throw bad();
          }

          map.put(key, value(depth + 1));

          if (eat('}')) return map;
        } while (eat(','));

        throw bad();
      }

      if (c == '[') {
        index++;
        List<Object> list = new ArrayList<>();

        if (eat(']')) return list;

        do {
          list.add(value(depth + 1));
          if (eat(']')) return list;
        } while (eat(','));

        throw bad();
      }

      for (String literal : List.of("true", "false", "null")) {
        if (text.startsWith(literal, index)) {
          index += literal.length();

          return literal.equals("null")
              ? null
              : Boolean.valueOf(literal);
        }
      }

      int start = index;

      if (c == '-') index++;

      if (index == text.length()
          || !Character.isDigit(text.charAt(index))) {
        throw bad();
      }

      if (text.charAt(index) == '0') {
        index++;
      } else {
        while (index < text.length()
            && text.charAt(index) >= '0'
            && text.charAt(index) <= '9') {
          index++;
        }
      }

      // API IDs are integers; fractions/exponents are unsupported.
      try {
        return Long.parseLong(text.substring(start, index));
      } catch (NumberFormatException e) {
        throw bad();
      }
    }

    String string() {
      if (take() != '"') throw bad();

      StringBuilder out = new StringBuilder();

      while (true) {
        char c = take();

        if (c == '"') return out.toString();
        if (c < 32) throw bad();

        if (c != '\\') {
          out.append(c);
          continue;
        }

        switch (take()) {
          case '"' -> out.append('"');
          case '\\' -> out.append('\\');
          case '/' -> out.append('/');
          case 'b' -> out.append('\b');
          case 'f' -> out.append('\f');
          case 'n' -> out.append('\n');
          case 'r' -> out.append('\r');
          case 't' -> out.append('\t');

          case 'u' -> {
            if (index + 4 > text.length()) throw bad();

            for (int digit = index; digit < index + 4; digit++) {
              char hex = text.charAt(digit);

              if (!((hex >= '0' && hex <= '9')
                  || (hex >= 'a' && hex <= 'f')
                  || (hex >= 'A' && hex <= 'F'))) {
                throw bad();
              }
            }

            try {
              out.append((char) Integer.parseInt(
                  text.substring(index, index + 4), 16));
            } catch (NumberFormatException e) {
              throw bad();
            }

            index += 4;
          }

          default -> throw bad();
        }
      }
    }
  }
}