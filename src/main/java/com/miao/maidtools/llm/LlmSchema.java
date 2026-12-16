package com.miao.maidtools.llm;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Strict single-line pipe protocol parser for constrained model output.
 * Any input that does not match the declared fields is rejected with Optional.empty(); it never throws.
 */
public final class LlmSchema {
    public enum Kind { ENUM, TEXT, NUMBER, REF }

    public record Field(String name, Kind kind, List<String> allowed, int maxLen, double min, double max) {
        public Field {
            if (name == null || name.isBlank()) throw new IllegalArgumentException("blank field name");
            if (kind == null) throw new IllegalArgumentException("null kind");
            allowed = allowed == null ? List.of() : List.copyOf(allowed);
        }

        public static Field enumOf(String name, String... allowed) {
            if (allowed == null || allowed.length == 0) throw new IllegalArgumentException("enum needs values");
            var values = new ArrayList<String>();
            for (var value : allowed) {
                if (value == null || value.isBlank()) throw new IllegalArgumentException("blank enum value");
                if (!values.contains(value)) values.add(value);
            }
            return new Field(name, Kind.ENUM, values, 0, 0, 0);
        }

        public static Field text(String name, int maxLen) {
            if (maxLen < 1) throw new IllegalArgumentException("maxLen must be >= 1");
            return new Field(name, Kind.TEXT, List.of(), maxLen, 0, 0);
        }

        public static Field number(String name, double min, double max) {
            if (!Double.isFinite(min) || !Double.isFinite(max) || min > max) throw new IllegalArgumentException("bad number range");
            return new Field(name, Kind.NUMBER, List.of(), 0, min, max);
        }

        public static Field ref(String name) {
            return new Field(name, Kind.REF, List.of(), 0, 0, 0);
        }
    }

    private static final Pattern REF = Pattern.compile("^e([1-9]|[1-9][0-9])$");
    private final String id;
    private final List<Field> fields;

    private LlmSchema(String id, List<Field> fields) {
        this.id = id;
        this.fields = List.copyOf(fields);
    }

    public static LlmSchema of(String id, Field... fields) {
        if (fields == null || fields.length == 0) throw new IllegalArgumentException("schema needs fields");
        var names = new HashSet<String>();
        var list = new ArrayList<Field>(fields.length);
        for (var field : fields) {
            if (field == null) throw new IllegalArgumentException("null field");
            if (!names.add(field.name())) throw new IllegalArgumentException("duplicate field " + field.name());
            list.add(field);
        }
        return new LlmSchema(id == null ? "" : id, list);
    }

    public String id() { return id; }

    public String formatHint() {
        var hint = new StringBuilder();
        for (var field : fields) {
            if (hint.length() > 0) hint.append('|');
            hint.append(field.name());
        }
        return hint.toString();
    }

    /** Allowed source lines after removing outer whitespace, BOM and Markdown fence lines. */
    private static List<String> candidateLines(String raw) {
        String text = raw;
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        text = text.strip().replace('｜', '|');
        var result = new ArrayList<String>();
        for (var line : text.split("\\R", -1)) {
            String trimmed = line.strip();
            if (trimmed.isEmpty()) continue;
            if (trimmed.startsWith("```")) {
                trimmed = trimmed.substring(3).strip();
                if (trimmed.endsWith("```")) trimmed = trimmed.substring(0, trimmed.length() - 3).strip();
                if (trimmed.isEmpty()) continue;
                // A bare fence language marker such as "```json" is not content.
                if (line.strip().startsWith("```") && !line.strip().contains("|") && !trimmed.isEmpty()
                        && trimmed.matches("[A-Za-z0-9_-]+") && !line.strip().endsWith("```")) continue;
            }
            if (trimmed.endsWith("```")) {
                trimmed = trimmed.substring(0, trimmed.length() - 3).strip();
                if (trimmed.isEmpty()) continue;
            }
            result.add(trimmed);
        }
        return result;
    }

    public Optional<Map<String, String>> parse(String raw) {
        if (raw == null) return Optional.empty();
        try {
            var lines = candidateLines(raw);
            if (lines.isEmpty()) return Optional.empty();
            String chosen = null;
            if (fields.size() == 1) {
                chosen = lines.getFirst();
            } else {
                for (var line : lines) {
                    if (line.indexOf('|') >= 0) { chosen = line; break; }
                }
            }
            if (chosen == null) return Optional.empty();
            String[] parts = chosen.split("\\|", -1);
            if (parts.length != fields.size()) return Optional.empty();
            if (parts.length == 1 && fields.getFirst().kind() != Kind.REF && chosen.indexOf('|') >= 0) return Optional.empty();
            var values = new LinkedHashMap<String, String>();
            for (int i = 0; i < parts.length; i++) {
                var field = fields.get(i);
                String value = parts[i].strip();
                if (!valid(field, value)) return Optional.empty();
                values.put(field.name(), value);
            }
            return Optional.of(Collections.unmodifiableMap(values));
        } catch (RuntimeException ex) {
            return Optional.empty();
        }
    }

    private static boolean valid(Field field, String value) {
        return switch (field.kind()) {
            case ENUM -> field.allowed().contains(value);
            case TEXT -> {
                if (value.isEmpty()) yield false;
                int length = value.codePointCount(0, value.length());
                if (length > field.maxLen()) yield false;
                String lower = value.toLowerCase(Locale.ROOT);
                if (lower.contains("http://") || lower.contains("https://")) yield false;
                for (int i = 0; i < value.length(); ) {
                    int cp = value.codePointAt(i);
                    i += Character.charCount(cp);
                    if (Character.isISOControl(cp) || cp == '\u00A7' || cp == '|' || cp == '\uFF5C') yield false;
                }
                yield true;
            }
            case NUMBER -> {
                if (value.isEmpty()) yield false;
                try {
                    double number = Double.parseDouble(value);
                    yield Double.isFinite(number) && number >= field.min() && number <= field.max();
                } catch (NumberFormatException ex) {
                    yield false;
                }
            }
            case REF -> value.equals("-") || REF.matcher(value).matches();
        };
    }

    @Override
    public String toString() {
        return "LlmSchema[" + id + ":" + formatHint() + "]";
    }
}
