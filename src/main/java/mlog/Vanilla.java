package mlog;

import arc.struct.Seq;
import mindustry.logic.*;
import mindustry.world.blocks.logic.LogicBlock;
import mindustry.world.blocks.logic.LogicBlock.LogicLink;

import java.util.*;

import static mlog.ProgramText.error;

/** Verification entry point, run without LogicSugar or any mod parser on the class path. */
public final class Vanilla {
    private Vanilla() {}

    public static Map<String,Object> run(String command, Map<String,Object> req) {
        String target = Objects.toString(req.get("target"), "processor");
        if (!Set.of("processor", "world").contains(target)) throw new IllegalArgumentException("Unknown target " + target);
        if (LAssembler.customParsers.size != 0)
            throw new IllegalStateException("The verifier requires a clean game process.");
        Map<?,?> programs = req.get("programs") instanceof Map<?,?> map ? map :
                Map.of("main", Objects.toString(req.get("source"), ""));
        var reports = new LinkedHashMap<String,Object>();
        var diagnostics = new ArrayList<Map<String,Object>>();
        for (var entry : programs.entrySet()) {
            String name = entry.getKey().toString();
            String code = entry.getValue().toString();
            var report = new LinkedHashMap<String,Object>();
            reports.put(name, report);
            int base = diagnostics.size();
            try {
                verify(code, target.equals("world"), report, diagnostics);
                Object declarations = req.get("links");
                if (declarations instanceof Map<?,?> map && map.get(name) instanceof Map<?,?>)
                    declarations = map.get(name);
                else if (!name.equals("main")) declarations = null;
                storage(code, declarations, report, diagnostics);
            } catch (RuntimeException ex) {
                diagnostics.add(error("mlog.parse", Objects.toString(ex.getMessage(), ex.toString())));
            }
            for (int j = base; j < diagnostics.size(); j++) {
                diagnostics.get(j).put("program", name);
                diagnostics.get(j).put("stage", "vanilla");
                diagnostics.get(j).put("locationSource", "mlog");
            }
        }
        return Map.of("ok", !programs.isEmpty() && diagnostics.isEmpty(), "diagnostics", diagnostics,
                      "verification", reports);
    }

    private static void verify(String code, boolean world, Map<String,Object> report,
                               List<Map<String,Object>> diagnostics) {
        ProgramText source = new ProgramText(code);
        int used = source.ops.size();
        int limit = Math.min(1000, LExecutor.maxInstructions);
        report.put("used", used);
        report.put("labels", source.labels);
        report.put("limit", limit);
        report.put("complete", false);
        if (source.labels > 500)
            diagnostics.add(error("mlog.labels", "Label count " + source.labels + " exceeds 500."));
        if (used > limit)
            diagnostics.add(error("mlog.budget", "Instruction count " + used + " exceeds " + limit + "."));
        if (used == 0) diagnostics.add(error("mlog.empty", "No executable instructions."));
        var statements = LAssembler.read(code, world);
        report.put("parsed", statements.size);
        int invalid = 0;
        for (int i = 0; i < Math.min(used, statements.size); i++) {
            var op = source.ops.get(i);
            if (statements.get(i) instanceof LStatements.InvalidStatement && !op.name().equals("noop")) {
                if (invalid < 20) diagnostics.add(ProgramText.invalid(op));
                invalid++;
            }
        }
        report.put("invalid", invalid);
        if (used != statements.size) {
            diagnostics.add(error("mlog.truncated", "Parser consumed " + statements.size + " of " + used + " instructions."));
            return;
        }
        if (invalid != 0) return;
        int assembled = LAssembler.assemble(code, world).instructions.length;
        report.put("assembled", assembled);
        report.put("complete", assembled == used);
        if (assembled != used) diagnostics.add(error("mlog.assembly", "Assembly omitted instructions."));
    }

    private static void storage(String code, Object declarations, Map<String,Object> report,
                                List<Map<String,Object>> diagnostics) {
        Seq<LogicLink> links = new Seq<>();
        boolean exact = declarations instanceof Map<?,?>;
        if (declarations instanceof Map<?,?> map) {
            for (var entry : map.entrySet()) {
                if (entry.getValue() instanceof Map<?,?> link && link.get("x") instanceof Number x &&
                        link.get("y") instanceof Number y) {
                    links.add(new LogicLink(x.intValue(), y.intValue(), entry.getKey().toString(), true));
                } else exact = false;
            }
        }
        int limit = 16000;
        try {
            var field = LogicBlock.class.getDeclaredField("maxCompressedLen");
            if (field.trySetAccessible()) limit = field.getInt(null);
        } catch (ReflectiveOperationException ignored) {
            // Earlier game builds may not expose the storage limit.
        }
        int bytes = LogicBlock.compress(code, links).length;
        report.put("storage", Map.of("bytes", bytes, "limit", limit, "status",
                exact ? (bytes <= limit ? "fits" : "exceeded") : "unknown"));
        if (exact && bytes > limit) diagnostics.add(error("mlog.storage", "Compressed configuration exceeds " + limit + " bytes."));
    }
}
