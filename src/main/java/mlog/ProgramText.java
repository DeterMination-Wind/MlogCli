package mlog;

import java.util.*;

/**
 * Counts source statements before LParser's silent 1000-statement truncation.
 * The game's parser remains authoritative for token validity and assembly.
 */
final class ProgramText {
    record Op(int line, int column, List<String> tokens) {
        String name() {return tokens.get(0);}
    }

    final List<Op> ops = new ArrayList<>();
    int labels;

    ProgramText(String code) {
        int line = 0;
        for (String row : code.split("\\r\\n|\\r|\\n", -1)) {
            line++;
            List<String> words = new ArrayList<>();
            int column = 1;
            for (int i = 0; i < row.length();) {
                char ch = row.charAt(i);
                if (ch == '#') break;
                if (ch == ' ' || ch == '\t') {
                    i++;
                    continue;
                }
                if (ch == ';') {
                    add(line, column, words);
                    words = new ArrayList<>();
                    i++;
                    continue;
                }
                int start = i++;
                if (words.isEmpty()) column = start + 1;
                if (ch == '"') {
                    while (i < row.length()) {
                        char next = row.charAt(i++);
                        if (next == '"') break;
                        if (next == '\\' && i < row.length()) i++;
                    }
                } else {
                    while (i < row.length() && " \t;#\"".indexOf(row.charAt(i)) < 0) i++;
                }
                words.add(row.substring(start, i));
            }
            add(line, column, words);
        }
    }

    private void add(int line, int column, List<String> tokens) {
        if (tokens.isEmpty()) return;
        if (tokens.size() == 1 && tokens.get(0).endsWith(":")) {
            labels++;
            return;
        }
        ops.add(new Op(line, column, tokens));
    }

    static Map<String,Object> error(String code, String message) {
        var error = new LinkedHashMap<String,Object>();
        error.put("severity", "error");
        error.put("code", code);
        error.put("message", message);
        error.put("precision", "unknown");
        return error;
    }

    static Map<String,Object> invalid(Op op) {
        var error = error("mlog.invalid", "Unrecognized, malformed or privileged instruction: " + op.name());
        error.put("line", op.line());
        error.put("column", op.column());
        error.put("endColumn", op.column() + op.name().length());
        error.put("precision", "exact");
        return error;
    }
}
