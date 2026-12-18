package com.securedoc.platform.application.record;

import java.util.ArrayList;
import java.util.List;

/**
 * A small JSON writer for the records about the work (the redaction record, the search record): the application module
 * has no JSON library, and each record's layout is fixed.
 */
public final class RecordJson {
    private final StringBuilder out = new StringBuilder();
    private final List<Boolean> first = new ArrayList<>();

    public void open() {
        comma();
        out.append('{');
        first.add(true);
    }

    public void array(String name) {
        key(name);
        out.append('[');
        first.add(true);
    }

    public void object(String name) {
        key(name);
        out.append('{');
        first.add(true);
    }

    public void close(char c) {
        out.append(c);
        first.remove(first.size() - 1);
    }

    public void value(String value) {
        comma();
        string(value);
    }

    public void field(String name, Object value) {
        key(name);
        if (value == null) out.append("null");
        else if (value instanceof Number || value instanceof Boolean) out.append(value);
        else string(value.toString());
    }

    private void key(String name) {
        comma();
        string(name);
        out.append(':');
    }

    private void comma() {
        if (first.isEmpty()) return;
        int top = first.size() - 1;
        if (!first.get(top)) out.append(',');
        first.set(top, false);
    }

    private void string(String s) {
        out.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
                    else out.append(c);
                }
            }
        }
        out.append('"');
    }

    @Override
    public String toString() {
        return out.toString();
    }
}
