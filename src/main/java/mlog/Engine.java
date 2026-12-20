package mlog;

import arc.Core;
import logicsugar.LogicSugarMod;
import logicsugar.assist.ts.*;
import mindustry.logic.*;

import java.util.*;
import java.util.regex.Pattern;

import static mlog.ProgramText.error;

/** One task per JVM. Parser registration and library parser limits are process-wide. */
public final class Engine {
    private static final Set<String> LANGUAGES = Set.of("ts","python","cpp","sugar","mlog");
    private static final Pattern CARRIER = Pattern.compile("(?m)^set __ls_(?:sugar|lib)(?:_[0-9]+)? \"(?:\\\\.|[^\"\\\\\\r\\n])*\"\\r?\\n?");
    private final Map<String,Object> request;
    private final Map<String,Object> result = new LinkedHashMap<>();
    private final List<Map<String,Object>> diagnostics = new ArrayList<>();
    private final String target;
    private final String mode;
    private final boolean world;
    private final Map<String,Integer> arities = new TreeMap<>();
    private String library;
    private SugarFunctions.LibraryIndex index;

    private Engine(Map<String,Object> req) {
        request = req;
        target = Objects.toString(req.get("target"), "processor");
        mode = Objects.toString(req.get("mode"), "editable");
        world = target.equals("world");
        result.put("diagnostics", diagnostics);
        result.put("target", target);
        result.put("mode", mode);
        result.put("ok", false);
    }

    public static Map<String,Object> run(String command, Map<String,Object> req) throws Exception {
        return new Engine(req).process(command);
    }

    private Map<String,Object> process(String command) throws Exception {
        String language = Objects.toString(request.get("language"), "ts");
        String to = Objects.toString(request.get("to"), "ts");
        result.put("language", language);
        if (!LANGUAGES.contains(language) || !LANGUAGES.contains(to) ||
                (!world && !target.equals("processor")) || !Set.of("editable","compact").contains(mode)) {
            result.put("exitCode", 2);
            diagnostics.add(error("cli.option", "Expected language ts/python/cpp/sugar/mlog, target processor/world, mode editable/compact."));
            return result;
        }
        LogicSugarMod.registerStatements();
        Core.settings.put(SugarMultiThread.settingAutoDataParallel, !Boolean.FALSE.equals(request.get("autoParallel")));
        try {
            loadLibrary(Objects.toString(request.get("library"), ""));
            if (command.equals("symbols")) {
                result.putAll(Symbols.query(request, language, index));
                if (!Boolean.TRUE.equals(result.get("ok"))) diagnostics.add(error("symbols.unknown", "No matching symbol in the active catalog."));
            } else {
                String source = Objects.toString(request.get("source"), "").replace("\r\n","\n").replace('\r','\n');
                if (source.isBlank()) throw new IllegalArgumentException("Missing source");
                if (command.equals("decompile")) decompile(source, to);
                else compile(source, language);
            }
        } catch (RuntimeException ex) {
            diagnostics.add(error("compiler." + command, Objects.toString(ex.getMessage(), ex.toString())));
        }
        result.put("ok", !failed());
        if (failed()) {
            result.remove("programs");
            result.remove("source");
        }
        return result;
    }

    private boolean failed() {
        return diagnostics.stream().anyMatch(d -> "error".equals(d.get("severity")));
    }

    private void loadLibrary(String value) {
        library = Objects.toString(value, "");
        if (library.isBlank()) return;
        if (SugarFunctions.libraryOverLimit(library)) throw new IllegalArgumentException("Library exceeds 10,000 statements.");
        var statements = SugarFunctions.readLibrary(library, world);
        validateInput(library, statements, "library");
        index = SugarFunctions.buildLibrary(statements);
        index.functions.forEach((name,fn) -> arities.put(name,fn.params.size()));
    }

    private void validateInput(String sugar, arc.struct.Seq<LStatement> statements, String origin) {
        ProgramText parsed = new ProgramText(sugar);
        if (statements.size != parsed.ops.size()) throw new IllegalArgumentException("Truncated " + origin + " input.");
        for (int i = 0; i < statements.size; i++) {
            ProgramText.Op op = parsed.ops.get(i);
            if (statements.get(i) instanceof LStatements.InvalidStatement && !op.name().equals("noop")) {
                var diagnostic = ProgramText.invalid(op);
                diagnostic.put("locationSource", origin);
                diagnostics.add(diagnostic);
                return;
            }
        }
    }

    private void addDiagnostic(TsDiagnostic d) {
        String severity = !world && d.code.equals("ts.sem.privileged-only") ? "error" :
                d.severity.name().toLowerCase(Locale.ROOT);
        diagnostics.add(Map.of("code",d.code, "severity",severity, "message",d.message, "line",d.line,
                "column",d.column, "endColumn",d.endColumn, "precision","exact",
                "stage",d.code.startsWith("ts.lex") ? "lex" : d.code.startsWith("ts.parse") ? "parse" : "semantic"));
    }

    private String lower(String source, String language) {
        if ("sugar".equals(language)) return source;
        Set<String> links = new LinkedHashSet<>();
        if (request.get("links") instanceof Map<?,?> map) map.keySet().forEach(k -> links.add(k.toString()));
        var context = new TsDiagnosticsEngine.AnalysisContext(world, false, links,
                arities.keySet(), arities, CodeLanguage.fromId(language));
        var fast = TsDiagnosticsEngine.analyzeFast(source, 1L, context, null);
        var tokens = fast.tokens;
        for (int i = 0; i < tokens.count; i++) {
            if (tokens.kinds[i] == TsTokenBuffer.IDENT &&
                    (tokens.equalsText(i, "__raw") || tokens.equalsText(i, "__debug"))) {
                int pos = tokens.starts[i];
                diagnostics.add(Map.of("severity","error", "code","cli.passthrough", "stage","policy",
                        "message","Direct text injection is disabled. Use a .mlog source for native instructions.",
                        "line",tokens.lineOf(pos), "column",tokens.colOf(pos), "precision","exact"));
            }
        }
        fast.diagnostics.forEach(this::addDiagnostic);
        if (failed()) return null;
        var output = TsToSugar.lower(fast.ast, new ArrayList<>());
        output.diagnostics.forEach(this::addDiagnostic);
        if (output.sugarCode == null && !failed()) diagnostics.add(error("compiler.lower", "No Sugar source produced."));
        return output.sugarCode;
    }

    private SugarMultiThread.CompileBundle bundle(String sugar) {
        validateInput(sugar, SugarFunctions.readLibrary(sugar, world), "sugar");
        if (failed()) return null;
        return SugarCompiler.compileBundle(sugar, SugarCompiler.FuncMode.normal, index, library,
                SugarCompiler.SwitchStrategy.auto, SugarCompiler.AssertEmit.strip, world, false);
    }

    private void compile(String source, String language) throws Exception {
        var programs = new LinkedHashMap<String,String>();
        if ("mlog".equals(language)) {
            programs.put("main",source);
            result.put("restore","native");
        } else {
            String sugar = lower(source, language);
            if (failed()) return;
            var bundle = bundle(sugar);
            if (failed()) return;
            String main = bundle.masterCode;
            for (String warning : bundle.warnings)
                diagnostics.add(Map.of("code","compiler.warning","severity","warning","message",warning));
            boolean generated = !main.equals(sugar);
            if (generated) {
                // Drop only the trailing comment block emitted by this compilation. Keep executable labels intact.
                main = SugarCompiler.stripMarkers(main);
                if ("compact".equals(mode)) {
                    main = CARRIER.matcher(main).replaceAll("");
                    result.put("restore","compact");
                } else {
                    if (!SugarCompiler.isSugarProgram(main) ||
                            !SugarCompiler.verifyRestore(main, SugarCompiler.restore(main))) {
                        diagnostics.add(error("restore.failed","Missing or mismatched persistent source. Reduce the program or request compact output."));
                        return;
                    }
                    result.put("restore","carrier-verified");
                }
            } else result.put("restore","native");
            programs.put("main",main);
            for (var e : bundle.workerCodes.entrySet()) {
                if (programs.keySet().stream().anyMatch(name -> name.equalsIgnoreCase(e.getKey())))
                    throw new IllegalArgumentException("Duplicate output name " + e.getKey());
                programs.put(e.getKey(), e.getValue());
            }
        }
        result.put("workers", programs.keySet().stream().skip(1).toList());
        result.put("instructions", Map.of("used",new ProgramText(programs.get("main")).ops.size(),"limit",Math.min(1000, LExecutor.maxInstructions)));
        result.put("links", LinkReport.inspect(programs, request.get("links"), diagnostics));
        verify(programs);
        if (!failed()) result.put("programs",programs);
    }

    @SuppressWarnings("unchecked")
    private void verify(Map<String,String> programs) throws Exception {
        var args = new LinkedHashMap<String,Object>(request);
        args.remove("source");
        args.put("programs", programs);
        var verified = Json.call("verify", args);
        if (verified.get("diagnostics") instanceof List<?> extra)
            for (Object d : extra) diagnostics.add((Map<String,Object>)d);
        if (verified.containsKey("verification")) result.put("verification",verified.get("verification"));
        if (verified.containsKey("exitCode")) result.put("exitCode",verified.get("exitCode"));
        if (!Boolean.TRUE.equals(verified.get("ok")) && !failed())
            diagnostics.add(error("verification.failed","Verifier failed."));
    }

    private void decompile(String code, String language) throws Exception {
        verify(Map.of("main",code));
        if (failed()) return;
        var opened = SugarDecompiler.openingSource(code, world, false);
        result.put("recovery", opened.mode.name());
        String embedded = SugarCompiler.libraryFromCode(code);
        if (embedded != null && !embedded.isBlank()) {
            loadLibrary(embedded);
            result.put("library", embedded);
        }
        String sugar = opened.source;
        String converted = sugar;
        if (!"sugar".equals(language) && !"mlog".equals(language)) {
            var output = TsBridge.sugarToCode(sugar, world, CodeLanguage.fromId(language));
            output.warnings.forEach(this::addDiagnostic);
            converted = output.tsCode;
            sugar = lower(converted, language);
        }
        result.put("to",language);
        if (!failed()) {
            var rebuilt = bundle(sugar);
            if (!failed() && SugarCompiler.matchesStoredStream(rebuilt.masterCode, code)) {
                result.put("source", language.equals("mlog") ? code : converted);
                result.put("verified",true);
                return;
            }
        }
        diagnostics.add(error("decompile.mismatch","Cannot reproduce the original executable stream. Try --to sugar or retain the native mlog."));
        result.put("verified",false);
    }
}
