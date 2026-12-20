package mlog;

import java.util.*;

/** Structured user-facing diagnostic error with context and fix hint. */
final class DiagnosticException extends RuntimeException {
    final String code;
    final String stage;
    final String tile;
    final String field;
    final String program;
    final String hint;
    final int exitCode;

    DiagnosticException(String code, String stage, String tile, String field,
                        String program, String message, String hint, int exitCode) {
        super(message);
        this.code = code;
        this.stage = stage;
        this.tile = tile;
        this.field = field;
        this.program = program;
        this.hint = hint;
        this.exitCode = exitCode;
    }

    Map<String, Object> toDiagnostic() {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("code", code);
        d.put("stage", stage);
        d.put("severity", "error");
        if (tile != null && !tile.isBlank()) d.put("tile", tile);
        if (field != null && !field.isBlank()) d.put("field", field);
        if (program != null && !program.isBlank()) d.put("program", program);
        d.put("message", getMessage());
        if (hint != null && !hint.isBlank()) d.put("hint", hint);
        return d;
    }
}
