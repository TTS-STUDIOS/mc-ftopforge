package com.ttsstudio.ftopforge.config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class YamlPatch {

    private static final Pattern KEY = Pattern.compile(
        "^( *)(?:\"([^\"]+)\"|'([^']+)'|([^\\s#:'\"\\-][^:#]*?)) *:(?=\\s|$)(.*)$");
    private static final Pattern PLAIN = Pattern.compile("[A-Za-z_][A-Za-z0-9_-]*");
    private static final Pattern WORDS = Pattern.compile("(?i)true|false|yes|no|on|off|null|y|n");
    private static final Pattern PLAIN_KEY = Pattern.compile("[A-Za-z0-9_][A-Za-z0-9_-]*");

    private YamlPatch() {}

    private static final class Key {
        private final int line;
        private final int end;
        private final int indent;
        private final int valueAt;

        private Key(int line, int end, int indent, int valueAt) {
            this.line = line;
            this.end = end;
            this.indent = indent;
            this.valueAt = valueAt;
        }

        int line() { return line; }
        int end() { return end; }
        int indent() { return indent; }
        int valueAt() { return valueAt; }
    }

    static String patch(String text, Map<String, Object> changes) {
        boolean windows = text.contains("\r\n");
        List<String> lines = new ArrayList<>(Arrays.asList((windows ? text.replace("\r\n", "\n") : text).split("\n", -1)));
        for (Map.Entry<String, Object> change : changes.entrySet()) {
            String[] path = change.getKey().split("\\.");
            boolean done = change.getValue() == null
                ? remove(lines, path)
                : set(lines, path, change.getValue());
            if (!done) return null;
        }
        return String.join(windows ? "\r\n" : "\n", lines);
    }

    static int openQuote(String text, int upTo) {
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < Math.min(upTo, lines.length); i++) {
            Matcher m = content(lines[i]) ? KEY.matcher(stripTrailing(lines[i])) : null;
            if (m == null || !m.matches()) continue;
            String value = m.group(5).trim();
            if (!value.isEmpty() && (value.charAt(0) == '"' || value.charAt(0) == '\'') && valueLength(value) == 0) return i + 1;
        }
        return 0;
    }

    private static boolean set(List<String> lines, String[] path, Object value) {
        List<String> items = value instanceof List<?> ? items((List<?>) value) : null;
        String scalar = items != null ? "[" + String.join(", ", items) + "]" : scalar(value);
        if (scalar == null) return false;
        Key parent = null;
        for (int depth = 0; depth < path.length; depth++) {
            Key found = child(lines, parent, path[depth]);
            if (found == null) return insert(lines, parent, path, depth, scalar, items);
            parent = found;
        }
        String line = lines.get(parent.line());
        String rest = line.substring(parent.valueAt());
        String old = stripLeading(rest);
        if (items != null) return setList(lines, parent, line, old, scalar, items);
        if (old.isEmpty() || "#{[|>&*!".indexOf(old.charAt(0)) >= 0) return false;
        int start = line.length() - old.length();
        int end = start + valueLength(old);
        if (end <= start) return false;
        lines.set(parent.line(), line.substring(0, start) + scalar + line.substring(end));
        return true;
    }

    private static boolean setList(List<String> lines, Key at, String line, String old, String flow, List<String> items) {
        int next = nextContent(lines, at);
        if (old.startsWith("[")) {
            int close = old.indexOf(']');
            if (next >= 0 || close < 0 || old.indexOf('"') >= 0 || old.indexOf('\'') >= 0) return false;
            String tail = old.substring(close + 1);
            if (!tail.trim().isEmpty() && !(tail.startsWith(" ") && tail.trim().startsWith("#"))) return false;
            lines.set(at.line(), line.substring(0, line.length() - old.length()) + flow + tail);
            return true;
        }
        if (!old.isEmpty() && old.charAt(0) != '#' || next < 0) return false;
        int indent = indentOf(lines.get(next));
        for (int i = next; i < at.end(); i++) {
            String l = lines.get(i);
            if (!content(l)) return false;
            if (indentOf(l) != indent || !l.startsWith("- ", indent)) return false;
        }
        if (items.isEmpty()) {
            if (!old.isEmpty()) return false;
            lines.subList(next, at.end()).clear();
            lines.set(at.line(), stripTrailing(line) + " []");
            return true;
        }
        List<String> kept = new ArrayList<>(lines.subList(next, at.end()));
        List<String> out = new ArrayList<>();
        for (String item : items) {
            String same = null;
            for (String k : kept) {
                if (itemOf(k, indent).equals(plain(item))) {
                    same = k;
                    break;
                }
            }
            if (same != null) kept.remove(same);
            out.add(same != null ? same : repeat(indent) + "- " + item);
        }
        lines.subList(next, at.end()).clear();
        lines.addAll(next, out);
        return true;
    }

    private static String itemOf(String line, int indent) {
        String v = line.substring(indent + 2).trim();
        int length = v.isEmpty() ? 0 : valueLength(v);
        return plain(v.substring(0, length));
    }

    private static String plain(String v) {
        if (v.length() > 1 && (v.charAt(0) == '"' || v.charAt(0) == '\'') && v.charAt(v.length() - 1) == v.charAt(0)
            && v.indexOf('\\') < 0) return v.substring(1, v.length() - 1);
        return v;
    }

    private static int nextContent(List<String> lines, Key at) {
        for (int i = at.line() + 1; i < at.end(); i++) if (content(lines.get(i))) return i;
        return -1;
    }

    private static List<String> items(List<?> values) {
        List<String> out = new ArrayList<>();
        for (Object v : values) {
            String s = scalar(v);
            if (s == null) return null;
            out.add(s);
        }
        return out;
    }

    private static boolean insert(List<String> lines, Key parent, String[] path, int depth, String scalar, List<String> items) {
        int at;
        int indent;
        if (parent == null) {
            at = lines.size();
            while (at > 0 && lines.get(at - 1).trim().isEmpty()) at--;
            indent = 0;
        } else {
            String rest = lines.get(parent.line()).substring(parent.valueAt()).trim();
            if (!rest.isEmpty() && rest.charAt(0) != '#') return false;
            at = parent.end();
            int inside = childIndent(lines, parent);
            indent = inside < 0 ? parent.indent() + 2 : inside;
        }
        for (int i = depth; i < path.length; i++) {
            String key = PLAIN_KEY.matcher(path[i]).matches() ? path[i] : quote(path[i]);
            boolean last = i == path.length - 1;
            boolean block = last && items != null && !items.isEmpty();
            lines.add(at++, repeat(indent) + key + ":" + (last && !block ? " " + scalar : ""));
            if (block) for (String item : items) lines.add(at++, repeat(indent + 2) + "- " + item);
            indent += 2;
        }
        return true;
    }

    private static boolean remove(List<String> lines, String[] path) {
        for (int length = path.length; length > 0; length--) {
            Key found = null;
            for (int depth = 0; depth < length; depth++) {
                found = child(lines, found, path[depth]);
                if (found == null) break;
            }
            if (found == null) {
                if (length == path.length) return false;
                continue;
            }
            if (length < path.length && (childIndent(lines, found) >= 0
                || !lines.get(found.line()).substring(found.valueAt()).trim().isEmpty())) return true;
            lines.subList(found.line(), found.end()).clear();
        }
        return true;
    }

    private static Key child(List<String> lines, Key parent, String name) {
        int from = parent == null ? 0 : parent.line() + 1;
        int to = parent == null ? lines.size() : parent.end();
        int indent = parent == null ? 0 : childIndent(lines, parent);
        if (indent < 0) return null;
        for (int i = from; i < to; i++) {
            String line = lines.get(i);
            if (!content(line) || indentOf(line) != indent) continue;
            Matcher m = KEY.matcher(line);
            if (!m.matches()) continue;
            String key = m.group(2) != null ? m.group(2) : m.group(3) != null ? m.group(3) : m.group(4);
            if (key.equals(name)) return new Key(i, end(lines, i, to, indent), indent, m.start(5));
        }
        return null;
    }

    private static int end(List<String> lines, int line, int limit, int indent) {
        int last = line;
        for (int i = line + 1; i < limit; i++) {
            String next = lines.get(i);
            if (!content(next)) continue;
            int in = indentOf(next);
            if (in < indent || in == indent && !next.startsWith("-", in)) break;
            last = i;
        }
        return last + 1;
    }

    private static int childIndent(List<String> lines, Key parent) {
        for (int i = parent.line() + 1; i < parent.end(); i++) {
            if (content(lines.get(i))) return indentOf(lines.get(i));
        }
        return -1;
    }

    private static boolean content(String line) {
        String s = line.trim();
        return !s.isEmpty() && s.charAt(0) != '#';
    }

    private static int indentOf(String line) {
        int i = 0;
        while (i < line.length() && line.charAt(i) == ' ') i++;
        return i;
    }

    private static int valueLength(String value) {
        char first = value.charAt(0);
        if (first == '"' || first == '\'') {
            for (int i = 1; i < value.length(); i++) {
                char c = value.charAt(i);
                if (first == '"' && c == '\\') i++;
                else if (c == first) {
                    if (first == '\'' && i + 1 < value.length() && value.charAt(i + 1) == '\'') i++;
                    else return i + 1;
                }
            }
            return 0;
        }
        int comment = value.indexOf(" #");
        return stripTrailing(comment < 0 ? value : value.substring(0, comment)).length();
    }

    private static String scalar(Object value) {
        if (value instanceof Boolean || value instanceof Number) return String.valueOf(value);
        if (!(value instanceof String)) return null;
        String s = (String) value;
        if (s.chars().anyMatch(c -> c < ' ')) return null;
        return PLAIN.matcher(s).matches() && !WORDS.matcher(s).matches() ? s : quote(s);
    }

    private static String repeat(int spaces) {
        char[] c = new char[spaces];
        Arrays.fill(c, ' ');
        return new String(c);
    }

    private static String stripLeading(String s) {
        int i = 0;
        while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        return s.substring(i);
    }

    private static String stripTrailing(String s) {
        int i = s.length();
        while (i > 0 && Character.isWhitespace(s.charAt(i - 1))) i--;
        return s.substring(0, i);
    }

    private static String quote(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}
