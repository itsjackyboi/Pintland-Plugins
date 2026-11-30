package gg.pintland.audio;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Small dependency-free JSON reader/writer.
 *
 * <p><b>Why this is a real parser and not the v1.0 string-scanner.</b> In v1.0
 * this only ever read messages the relay produced, so a scanner that looked for
 * {@code "key"} and grabbed what followed was adequate. In v1.1 the plugin is
 * the server, and this code parses frames from anyone who can open a TCP socket
 * to the game host. Two habits that were harmless became defects the moment that
 * trust boundary moved:
 *
 * <ul>
 *   <li>{@code Integer.parseInt(s.substring(i+1, i+5), 16)} on a {@code \\u}
 *       escape had no guard, so {@code {"type":"\\uZZZZ"}} threw
 *       NumberFormatException on the WebSocket decoder thread.</li>
 *   <li>Key lookup was {@code indexOf("\"" + key + "\"")}, which matches a key
 *       <em>anywhere</em> — including inside another field's string value — so a
 *       client could smuggle in a field the server would then read.</li>
 * </ul>
 *
 * <p>So: a real recursive-descent parser, bounded in both input length and
 * nesting depth, that never throws. Malformed input yields {@code null} and the
 * caller drops the frame.
 */
final class Json {

    /** Frames are tiny; anything larger is not a legitimate control message. */
    static final int MAX_INPUT = 8 * 1024;
    /** Guards against {@code [[[[[[...} exhausting the stack. */
    static final int MAX_DEPTH = 16;

    private Json() {}

    // ---- reading ------------------------------------------------------------

    /**
     * Parse a JSON object. Returns null for anything malformed, oversized, too
     * deeply nested, or not an object at the top level. Never throws.
     */
    @SuppressWarnings("unchecked")
    static Map<String, Object> parse(String json) {
        if (json == null || json.length() > MAX_INPUT) return null;
        try {
            Parser p = new Parser(json);
            Object v = p.value(0);
            p.skipWs();
            // Trailing content means we did not understand the frame; treat the
            // whole thing as untrustworthy rather than using the prefix.
            if (!p.done() || !(v instanceof Map)) return null;
            return (Map<String, Object>) v;
        } catch (RuntimeException e) {
            return null;
        }
    }

    static String str(Map<String, Object> o, String key) {
        Object v = o == null ? null : o.get(key);
        return v instanceof String ? (String) v : null;
    }

    static boolean bool(Map<String, Object> o, String key, boolean def) {
        Object v = o == null ? null : o.get(key);
        return v instanceof Boolean ? (Boolean) v : def;
    }

    static double num(Map<String, Object> o, String key, double def) {
        Object v = o == null ? null : o.get(key);
        return v instanceof Number ? ((Number) v).doubleValue() : def;
    }

    static int intOf(Map<String, Object> o, String key, int def) {
        Object v = o == null ? null : o.get(key);
        return v instanceof Number ? ((Number) v).intValue() : def;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> obj(Map<String, Object> o, String key) {
        Object v = o == null ? null : o.get(key);
        return v instanceof Map ? (Map<String, Object>) v : null;
    }

    @SuppressWarnings("unchecked")
    static List<Object> arr(Map<String, Object> o, String key) {
        Object v = o == null ? null : o.get(key);
        return v instanceof List ? (List<Object>) v : null;
    }

    private static final class Parser {
        private final String s;
        private int i;

        Parser(String s) { this.s = s; }

        boolean done() { return i >= s.length(); }

        void skipWs() {
            while (i < s.length()) {
                char c = s.charAt(i);
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') i++;
                else break;
            }
        }

        private char peek() {
            if (i >= s.length()) throw new IllegalStateException("eof");
            return s.charAt(i);
        }

        private void expect(char c) {
            if (i >= s.length() || s.charAt(i) != c) throw new IllegalStateException("expected " + c);
            i++;
        }

        Object value(int depth) {
            if (depth > MAX_DEPTH) throw new IllegalStateException("too deep");
            skipWs();
            char c = peek();
            switch (c) {
                case '{': return object(depth);
                case '[': return array(depth);
                case '"': return string();
                case 't':
                    if (!s.startsWith("true", i)) throw new IllegalStateException("bad literal");
                    i += 4; return Boolean.TRUE;
                case 'f':
                    if (!s.startsWith("false", i)) throw new IllegalStateException("bad literal");
                    i += 5; return Boolean.FALSE;
                case 'n':
                    if (!s.startsWith("null", i)) throw new IllegalStateException("bad literal");
                    i += 4; return null;
                default: return number();
            }
        }

        private Map<String, Object> object(int depth) {
            expect('{');
            Map<String, Object> out = new LinkedHashMap<>();
            skipWs();
            if (peek() == '}') { i++; return out; }
            while (true) {
                skipWs();
                String k = string();
                skipWs();
                expect(':');
                out.put(k, value(depth + 1));
                skipWs();
                char c = peek();
                if (c == ',') { i++; continue; }
                if (c == '}') { i++; return out; }
                throw new IllegalStateException("expected , or }");
            }
        }

        private List<Object> array(int depth) {
            expect('[');
            List<Object> out = new ArrayList<>();
            skipWs();
            if (peek() == ']') { i++; return out; }
            while (true) {
                out.add(value(depth + 1));
                skipWs();
                char c = peek();
                if (c == ',') { i++; continue; }
                if (c == ']') { i++; return out; }
                throw new IllegalStateException("expected , or ]");
            }
        }

        private String string() {
            expect('"');
            StringBuilder sb = new StringBuilder();
            while (true) {
                if (i >= s.length()) throw new IllegalStateException("unterminated string");
                char c = s.charAt(i++);
                if (c == '"') return sb.toString();
                if (c != '\\') { sb.append(c); continue; }
                if (i >= s.length()) throw new IllegalStateException("dangling escape");
                char e = s.charAt(i++);
                switch (e) {
                    case 'n': sb.append('\n'); break;
                    case 'r': sb.append('\r'); break;
                    case 't': sb.append('\t'); break;
                    case 'b': sb.append('\b'); break;
                    case 'f': sb.append('\f'); break;
                    case '"': sb.append('"'); break;
                    case '\\': sb.append('\\'); break;
                    case '/': sb.append('/'); break;
                    case 'u': {
                        // The v1.0 crash. Every one of these four characters must
                        // be validated before parsing, not after.
                        if (i + 4 > s.length()) throw new IllegalStateException("short \\u");
                        int cp = 0;
                        for (int k = 0; k < 4; k++) {
                            int d = Character.digit(s.charAt(i + k), 16);
                            if (d < 0) throw new IllegalStateException("bad \\u digit");
                            cp = (cp << 4) | d;
                        }
                        sb.append((char) cp);
                        i += 4;
                        break;
                    }
                    default: throw new IllegalStateException("bad escape");
                }
            }
        }

        private Number number() {
            int start = i;
            if (i < s.length() && (s.charAt(i) == '-' || s.charAt(i) == '+')) i++;
            while (i < s.length()) {
                char c = s.charAt(i);
                if ((c >= '0' && c <= '9') || c == '.' || c == 'e' || c == 'E' || c == '-' || c == '+') i++;
                else break;
            }
            if (i == start) throw new IllegalStateException("not a number");
            try {
                return Double.valueOf(s.substring(start, i));
            } catch (NumberFormatException e) {
                throw new IllegalStateException("bad number");
            }
        }
    }

    // ---- writing ------------------------------------------------------------

    /**
     * Build a JSON object from alternating key/value pairs. Values may be
     * String, Number, Boolean, null, Map or List — nesting is supported, which
     * v1.0's writer could not do and which the v1.1 protocol needs for the
     * {@code source.tracks} array.
     */
    static String object(Object... kv) {
        if (kv.length % 2 != 0) throw new IllegalArgumentException("expected key/value pairs");
        StringBuilder sb = new StringBuilder("{");
        for (int i = 0; i < kv.length; i += 2) {
            if (i > 0) sb.append(',');
            sb.append('"').append(escape(String.valueOf(kv[i]))).append("\":");
            appendValue(sb, kv[i + 1], 0);
        }
        return sb.append('}').toString();
    }

    private static void appendValue(StringBuilder sb, Object v, int depth) {
        if (depth > MAX_DEPTH) throw new IllegalArgumentException("too deep");
        if (v == null) {
            sb.append("null");
        } else if (v instanceof Number) {
            double d = ((Number) v).doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) sb.append("null");
            else if (v instanceof Integer || v instanceof Long || d == Math.rint(d) && Math.abs(d) < 1e15) {
                sb.append(Long.toString((long) d));
            } else {
                sb.append(v);
            }
        } else if (v instanceof Boolean) {
            sb.append(v);
        } else if (v instanceof Map) {
            sb.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> e : ((Map<?, ?>) v).entrySet()) {
                if (!first) sb.append(',');
                first = false;
                sb.append('"').append(escape(String.valueOf(e.getKey()))).append("\":");
                appendValue(sb, e.getValue(), depth + 1);
            }
            sb.append('}');
        } else if (v instanceof Iterable) {
            sb.append('[');
            boolean first = true;
            for (Object o : (Iterable<?>) v) {
                if (!first) sb.append(',');
                first = false;
                appendValue(sb, o, depth + 1);
            }
            sb.append(']');
        } else {
            sb.append('"').append(escape(String.valueOf(v))).append('"');
        }
    }

    private static String escape(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':  sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                default:
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        return sb.toString();
    }
}
