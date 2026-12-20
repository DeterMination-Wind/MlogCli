package mlog;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

import static mlog.Config.*;

/** CLI entry point for MlogCli. */
public final class Main {
    static final String VERSION = "0.1.0";
    private static final Set<String> BATCH_COMMANDS = Set.of(
            "symbols", "check", "compile", "verify", "decompile",
            "simulate", "debug", "profile", "schematic", "inspect", "map", "probe");

    private Main() {}

    public static void main(String[] args) {
        initRoot();
        boolean jsonMode = Arrays.stream(args).anyMatch(a -> a.equals("--json") || a.equals("-j") || a.equals("--json=true"));
        boolean verbose = Arrays.stream(args).anyMatch(a -> a.equals("--verbose") || a.equals("--verbose=true"));
        try {
            Parsed cli = parseArgs(args);
            jsonMode = yes(cli.opts.get("json"));
            verbose = yes(cli.opts.get("verbose"));

            if (cli.command.isEmpty() || cli.command.equals("help") || yes(cli.opts.get("help"))) {
                String helpCmd = cli.command.equals("help")
                        ? (cli.positional.isEmpty() ? "" : cli.positional.get(0))
                        : cli.command;
                String helpSub = cli.command.equals("help")
                        ? (cli.positional.size() > 1 ? cli.positional.get(1) : "")
                        : (cli.positional.isEmpty() ? "" : cli.positional.get(0));
                String text = HelpText.render(VERSION, helpCmd, helpSub);
                if (jsonMode) {
                    var res = ok();
                    res.put("version", VERSION);
                    if (!helpCmd.isEmpty()) res.put("command", helpCmd);
                    if (!helpSub.isEmpty()) res.put("subcommand", helpSub);
                    res.put("commands", List.of("config", "probe", "symbols", "check", "compile", "verify",
                            "decompile", "simulate", "debug", "profile", "schematic", "inspect", "map", "batch", "version", "help"));
                    res.put("help", text);
                    emit(res, true);
                } else {
                    System.out.print(text);
                }
                return;
            }
            if (cli.command.equals("version") || yes(cli.opts.get("version"))) {
                if (jsonMode) {
                    var res = ok();
                    res.put("version", VERSION);
                    emit(res, true);
                } else {
                    System.out.println("MlogCli " + VERSION);
                }
                return;
            }

            Map<String, Object> result = dispatch(cli);
            emit(result, jsonMode);
            int exit = yes(result.get("ok")) ? 0 : exitCode(result, 1);
            System.exit(exit);
        } catch (Throwable ex) {
            if (verbose) ex.printStackTrace(System.err);
            int code = ex instanceof IllegalArgumentException ? 2 : 3;
            var err = error("cli.error", ex.getMessage() != null ? ex.getMessage() : ex.toString(), code);
            emit(err, jsonMode);
            System.exit(code);
        }
    }

    private static void initRoot() {
        try {
            Path loc = Json.location(Main.class).toAbsolutePath().normalize();
            if (Files.isRegularFile(loc) && loc.getParent() != null
                    && loc.getParent().getFileName() != null
                    && loc.getParent().getFileName().toString().equals("lib")
                    && loc.getParent().getParent() != null) {
                Config.root = loc.getParent().getParent();
            } else {
                Config.root = Path.of("").toAbsolutePath().normalize();
            }
        } catch (Exception ex) {
            Config.root = Path.of("").toAbsolutePath().normalize();
        }
        if (System.getProperty("mlog.home") == null) {
            System.setProperty("mlog.home", Config.root.toString());
        }
    }

    private static final class Parsed {
        String command = "";
        final List<String> positional = new ArrayList<>();
        final Map<String, Object> opts = new LinkedHashMap<>();
        final List<String> codeSpecs = new ArrayList<>();
    }

    private static boolean parseStrictBool(String raw, String flag) {
        if ("true".equalsIgnoreCase(raw)) return true;
        if ("false".equalsIgnoreCase(raw)) return false;
        throw new IllegalArgumentException("Expected true/false for " + flag + ": " + raw);
    }

    private static Parsed parseArgs(String[] args) {
        Parsed p = new Parsed();
        List<String> breakpoints = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            if (a.equals("--")) {
                for (int j = i + 1; j < args.length; j++) p.positional.add(args[j]);
                break;
            }
            if (a.startsWith("--")) {
                String key = a.substring(2);
                String val = null;
                int eq = key.indexOf('=');
                if (eq > 0) {
                    val = key.substring(eq + 1);
                    key = key.substring(0, eq);
                }
                switch (key) {
                    case "json", "verbose", "help", "version", "list", "rescan", "experimental",
                         "non-interactive", "trace", "base64", "copy", "clipboard", "annotated", "terrain" ->
                            p.opts.put(camel(key), val == null ? true : parseStrictBool(val, "--" + key));
                    case "no-auto-parallel" -> {
                        if (val != null) throw new IllegalArgumentException("--no-auto-parallel does not take a value");
                        p.opts.put("autoParallel", false);
                    }
                    case "auto-parallel" ->
                            p.opts.put("autoParallel", val == null ? true : parseStrictBool(val, "--auto-parallel"));
                    case "break", "breakpoint" -> breakpoints.add(val != null ? val : nextValue(args, ++i, a));
                    case "code" -> p.codeSpecs.add(val != null ? val : nextValue(args, ++i, a));
                    case "out", "output" -> p.opts.put("output", val != null ? val : nextValue(args, ++i, a));
                    case "lang", "language" -> p.opts.put("language", val != null ? val : nextValue(args, ++i, a));
                    case "sim", "scene", "fixture" -> p.opts.put("simulationFile", val != null ? val : nextValue(args, ++i, a));
                    case "ticks", "max-ticks", "steps", "max-steps", "cycles", "ipt", "seed", "trace-limit", "marker-limit" -> {
                        String raw = val != null ? val : nextValue(args, ++i, a);
                        try { p.opts.put(camel(key), Integer.parseInt(raw)); }
                        catch (NumberFormatException ex) { throw new IllegalArgumentException("Expected integer for --" + key + ": " + raw); }
                    }
                    case "game-jar", "target", "mode", "to", "library", "links", "patch", "project",
                         "query", "category", "declare", "layout", "hardware", "programs", "programs-dir",
                         "processor", "input", "source" ->
                            p.opts.put(camel(key), val != null ? val : nextValue(args, ++i, a));
                    default -> throw new IllegalArgumentException("Unknown option: --" + key);
                }
            } else if (a.startsWith("-") && a.length() > 1) {
                switch (a) {
                    case "-h" -> p.opts.put("help", true);
                    case "-v" -> p.opts.put("version", true);
                    case "-o" -> p.opts.put("output", nextValue(args, ++i, a));
                    case "-l" -> p.opts.put("language", nextValue(args, ++i, a));
                    case "-t" -> p.opts.put("target", nextValue(args, ++i, a));
                    case "-m" -> p.opts.put("mode", nextValue(args, ++i, a));
                    case "-j" -> p.opts.put("json", true);
                    case "-b" -> breakpoints.add(nextValue(args, ++i, a));
                    default -> throw new IllegalArgumentException("Unknown option: " + a);
                }
            } else if (p.command.isEmpty()) {
                p.command = a.toLowerCase(Locale.ROOT);
            } else {
                p.positional.add(a);
            }
        }
        if (!breakpoints.isEmpty()) p.opts.put("breakpoints", breakpoints);
        return p;
    }

    private static String nextValue(String[] args, int index, String flag) {
        if (index >= args.length) throw new IllegalArgumentException("Missing value for " + flag);
        return args[index];
    }

    private static String camel(String kebab) {
        StringBuilder sb = new StringBuilder();
        boolean upper = false;
        for (int i = 0; i < kebab.length(); i++) {
            char c = kebab.charAt(i);
            if (c == '-') upper = true;
            else {
                sb.append(upper ? Character.toUpperCase(c) : c);
                upper = false;
            }
        }
        return sb.toString();
    }

    private static Map<String, Object> dispatch(Parsed cli) throws Exception {
        Map<String, Object> userCfg = Config.user();
        Map<String, Object> projectCfg = loadProject(cli.opts);

        if (cli.command.equals("config")) {
            return new Games().resolve(cli.opts, userCfg, true);
        }

        if (text(cli.opts, "gameJar").isBlank() && str(System.getenv("MINDUSTRY_JAR")).isBlank() && !text(projectCfg, "gameJar").isBlank()) {
            cli.opts.put("gameJar", text(projectCfg, "gameJar"));
        }
        Map<String, Object> gameRes = new Games().resolve(cli.opts, userCfg, false);
        if (!yes(gameRes.get("ok"))) return gameRes;
        String gameJar = text(map(gameRes.get("game")), "path");

        Map<String, Object> req = new LinkedHashMap<>();
        req.put("gameJar", gameJar);
        if (yes(cli.opts.get("verbose"))) req.put("verbose", true);
        if (yes(cli.opts.get("json"))) req.put("json", true);
        String patch = firstNonBlank(text(cli.opts, "patch"), text(projectCfg, "patch"));
        if (!patch.isBlank()) req.put("patch", patch);

        return switch (cli.command) {
            case "probe" -> Json.call("probe", req);
            case "symbols" -> runSymbols(cli, projectCfg, req);
            case "check", "compile" -> runCompile(cli, projectCfg, req);
            case "verify" -> runVerify(cli, projectCfg, req);
            case "decompile" -> runDecompile(cli, projectCfg, req);
            case "simulate", "debug", "profile" -> runSimulation(cli, projectCfg, req);
            case "inspect" -> runInspect(cli, req);
            case "schematic" -> runSchematic(cli, projectCfg, req);
            case "map" -> runMap(cli, projectCfg, req);
            case "batch" -> runBatch(cli, projectCfg, req);
            default -> error("cli.command", "Unknown command: " + cli.command + " (run 'mlog --help' for commands)", 2);
        };
    }

    private static Map<String, Object> loadProject(Map<String, Object> opts) throws IOException {
        String p = text(opts, "project");
        if (!p.isBlank()) return Config.load(Path.of(p));
        return map(null);
    }

    private static Map<String, Object> runSymbols(Parsed cli, Map<String, Object> project, Map<String, Object> req) throws Exception {
        String query = firstNonBlank(text(cli.opts, "query"), cli.positional.isEmpty() ? "" : cli.positional.get(0));
        req.put("query", query);
        if (!text(cli.opts, "category").isBlank()) req.put("category", text(cli.opts, "category"));
        req.put("language", firstNonBlank(text(cli.opts, "language"), text(project, "language"), "ts"));
        req.put("target", firstNonBlank(text(cli.opts, "target"), text(project, "target"), "processor"));
        loadLibraryInto(cli.opts, project, req);
        return Json.call("symbols", req);
    }

    private static Map<String, Object> runCompile(Parsed cli, Map<String, Object> project, Map<String, Object> req) throws Exception {
        String file = firstNonBlank(text(cli.opts, "source"), cli.positional.isEmpty() ? "" : cli.positional.get(0), text(project, "source"));
        if (file.isBlank()) throw new IllegalArgumentException("Missing input source file");
        String source = readSource(file);
        String language = firstNonBlank(text(cli.opts, "language"), text(project, "language"), detectLanguage(file));
        req.put("source", source);
        req.put("language", language);
        req.put("target", firstNonBlank(text(cli.opts, "target"), text(project, "target"), "processor"));
        req.put("mode", firstNonBlank(text(cli.opts, "mode"), text(project, "mode"), "editable"));
        if (cli.opts.containsKey("autoParallel")) req.put("autoParallel", cli.opts.get("autoParallel"));
        else if (project.containsKey("autoParallel")) req.put("autoParallel", project.get("autoParallel"));
        loadLibraryInto(cli.opts, project, req);
        loadLinksInto(cli.opts, project, req);

        Map<String, Object> res = Json.call(cli.command, req);
        if (cli.command.equals("compile") && yes(res.get("ok")) && res.get("programs") instanceof Map<?, ?> programs) {
            String outSpec = firstNonBlank(text(cli.opts, "output"), text(project, "output"));
            if (!outSpec.isBlank()) {
                List<String> written = writeCompiledPrograms(Path.of(outSpec), programs);
                res.put("written", written);
            }
        }
        return res;
    }

    private static List<String> writeCompiledPrograms(Path outPath, Map<?, ?> programs) throws IOException {
        List<String> written = new ArrayList<>();
        boolean dirMode = Files.isDirectory(outPath) || outPath.toString().endsWith("/") || outPath.toString().endsWith("\\");
        Path mainFile = dirMode ? outPath.resolve("main.mlog") : outPath;
        Path dir = mainFile.toAbsolutePath().normalize().getParent();
        String baseName = stripExtension(mainFile.getFileName().toString());
        for (var entry : programs.entrySet()) {
            String name = entry.getKey().toString();
            String safeName = name.replaceAll("[^A-Za-z0-9._-]", "_");
            Path target = name.equals("main")
                    ? mainFile
                    : (dirMode ? dir.resolve(safeName + ".mlog") : dir.resolve(baseName + "." + safeName + ".mlog"));
            Config.atomic(target, entry.getValue().toString());
            written.add(target.toAbsolutePath().normalize().toString());
        }
        return written;
    }

    private static Map<String, Object> runVerify(Parsed cli, Map<String, Object> project, Map<String, Object> req) throws Exception {
        String file = firstNonBlank(text(cli.opts, "source"), cli.positional.isEmpty() ? "" : cli.positional.get(0));
        if (file.isBlank()) throw new IllegalArgumentException("Missing .mlog file to verify");
        req.put("source", readSource(file));
        req.put("target", firstNonBlank(text(cli.opts, "target"), text(project, "target"), "processor"));
        loadLinksInto(cli.opts, project, req);
        return Json.call("verify", req);
    }

    private static Map<String, Object> runDecompile(Parsed cli, Map<String, Object> project, Map<String, Object> req) throws Exception {
        String file = firstNonBlank(text(cli.opts, "source"), cli.positional.isEmpty() ? "" : cli.positional.get(0));
        if (file.isBlank()) throw new IllegalArgumentException("Missing .mlog file to decompile");
        req.put("source", readSource(file));
        req.put("to", firstNonBlank(text(cli.opts, "to"), "ts"));
        req.put("target", firstNonBlank(text(cli.opts, "target"), text(project, "target"), "processor"));
        Map<String, Object> res = Json.call("decompile", req);
        String outSpec = text(cli.opts, "output");
        if (yes(res.get("ok")) && !outSpec.isBlank() && res.get("source") != null) {
            Path dst = Path.of(outSpec);
            Config.atomic(dst, res.get("source").toString());
            res.put("output", dst.toAbsolutePath().normalize().toString());
        }
        return res;
    }

    private static Map<String, Object> compileSingle(String raw, String lang, String target, String mode,
                                                     Parsed cli, Map<String, Object> project,
                                                     Map<String, Object> baseReq) throws Exception {
        if ("mlog".equals(lang)) {
            var okRes = ok();
            okRes.put("programs", Map.of("main", raw));
            return okRes;
        }
        Map<String, Object> compileReq = new LinkedHashMap<>();
        compileReq.put("gameJar", baseReq.get("gameJar"));
        if (baseReq.containsKey("patch")) compileReq.put("patch", baseReq.get("patch"));
        compileReq.put("source", raw);
        compileReq.put("language", lang);
        compileReq.put("target", target);
        compileReq.put("mode", mode);
        if (cli.opts.containsKey("autoParallel")) compileReq.put("autoParallel", cli.opts.get("autoParallel"));
        else if (project.containsKey("autoParallel")) compileReq.put("autoParallel", project.get("autoParallel"));
        loadLibraryInto(cli.opts, project, compileReq);
        if (baseReq.containsKey("links")) compileReq.put("links", baseReq.get("links"));
        else loadLinksInto(cli.opts, project, compileReq);
        return Json.call("compile", compileReq);
    }

    private static Map<String, Object> resolvePrograms(String file, String defaultMode,
                                                       Parsed cli, Map<String, Object> project,
                                                       Map<String, Object> baseReq) throws Exception {
        String lang = firstNonBlank(text(cli.opts, "language"), text(project, "language"), detectLanguage(file));
        String target = firstNonBlank(text(cli.opts, "target"), text(project, "target"), "processor");
        String mode = firstNonBlank(text(cli.opts, "mode"), text(project, "mode"), defaultMode);
        return compileSingle(readSource(file), lang, target, mode, cli, project, baseReq);
    }

    /**
     * Collects named programs from layout.programs, project.programs, --programs-dir, --programs, and --code.
     * Returns either {ok: true, programs: Map<String,String>} or a compile failure response.
     */
    private static Map<String, Object> collectNamedPrograms(Parsed cli, Map<String, Object> project,
                                                            Map<String, Object> layout, Path layoutBaseDir,
                                                            Map<String, Object> baseReq, String defaultMode) throws Exception {
        Map<String, String> resolved = new LinkedHashMap<>();
        Set<String> worldPrograms = inferWorldPrograms(layout);
        String defaultTarget = firstNonBlank(text(cli.opts, "target"), text(project, "target"), "processor");
        String mode = firstNonBlank(text(cli.opts, "mode"), text(project, "mode"), defaultMode);

        // 1. project.programs (lowest precedence)
        if (project.get("programs") instanceof Map<?, ?> projProgs) {
            Path projBase = text(cli.opts, "project").isBlank() ? Path.of(".") : Path.of(text(cli.opts, "project")).toAbsolutePath().normalize().getParent();
            Map<String, Object> err = loadProgramMap(projProgs, projBase, resolved, worldPrograms, defaultTarget, mode, cli, project, baseReq);
            if (err != null) return err;
        }

        // 2. layout.programs
        if (layout != null && layout.get("programs") instanceof Map<?, ?> layoutProgs) {
            Map<String, Object> err = loadProgramMap(layoutProgs, layoutBaseDir, resolved, worldPrograms, defaultTarget, mode, cli, project, baseReq);
            if (err != null) return err;
        }

        // 3. --programs-dir <dir>
        String progDir = text(cli.opts, "programsDir");
        if (!progDir.isBlank()) {
            Path dir = Path.of(progDir);
            if (!Files.isDirectory(dir)) throw new IllegalArgumentException("Not a directory: --programs-dir " + progDir);
            try (var stream = Files.list(dir)) {
                for (Path f : stream.filter(Files::isRegularFile).sorted().toList()) {
                    String fn = f.getFileName().toString();
                    String lower = fn.toLowerCase(Locale.ROOT);
                    if (!(lower.endsWith(".mlog") || lower.endsWith(".ts") || lower.endsWith(".py")
                            || lower.endsWith(".cpp") || lower.endsWith(".cc") || lower.endsWith(".c")
                            || lower.endsWith(".sugar") || lower.endsWith(".ls"))) continue;
                    String name = stripExtension(fn);
                    String target = worldPrograms.contains(name) ? "world" : defaultTarget;
                    Map<String, Object> compiled = compileSingle(Files.readString(f), detectLanguage(fn), target, mode, cli, project, baseReq);
                    if (!yes(compiled.get("ok"))) return compiled;
                    mergeCompiledOutput(name, compiled, resolved);
                }
            }
        }

        // 4. --programs <yaml|json>
        String progFile = text(cli.opts, "programs");
        if (!progFile.isBlank()) {
            Path pf = Path.of(progFile).toAbsolutePath().normalize();
            Map<String, Object> loaded = Config.load(pf);
            Map<?, ?> entries = loaded.get("programs") instanceof Map<?, ?> nested ? nested : loaded;
            Map<String, Object> err = loadProgramMap(entries, pf.getParent(), resolved, worldPrograms, defaultTarget, mode, cli, project, baseReq);
            if (err != null) return err;
        }

        // 5. Repeatable --code <file> or --code <name=file> (highest precedence)
        for (String spec : cli.codeSpecs) {
            String name = "main";
            String file = spec;
            int eq = spec.indexOf('=');
            if (eq > 0 && spec.substring(0, eq).matches("[A-Za-z0-9._-]+")) {
                name = spec.substring(0, eq);
                file = spec.substring(eq + 1);
            }
            String lang = firstNonBlank(text(cli.opts, "language"), text(project, "language"), detectLanguage(file));
            String target = worldPrograms.contains(name) ? "world" : defaultTarget;
            Map<String, Object> compiled = compileSingle(readSource(file), lang, target, mode, cli, project, baseReq);
            if (!yes(compiled.get("ok"))) return compiled;
            mergeCompiledOutput(name, compiled, resolved);
        }

        var res = ok();
        res.put("programs", resolved);
        return res;
    }

    private static Map<String, Object> loadProgramMap(Map<?, ?> entries, Path baseDir, Map<String, String> dest,
                                                      Set<String> worldPrograms, String defaultTarget, String mode,
                                                      Parsed cli, Map<String, Object> project,
                                                      Map<String, Object> baseReq) throws Exception {
        for (var entry : entries.entrySet()) {
            String name = entry.getKey().toString();
            Object val = entry.getValue();
            if (val == null) continue;
            String target = worldPrograms.contains(name) ? "world" : defaultTarget;
            String raw;
            String lang;
            if (val instanceof Map<?, ?> obj) {
                if (obj.containsKey("file") || obj.containsKey("path")) {
                    String fp = str(obj.containsKey("file") ? obj.get("file") : obj.get("path"));
                    Path p = resolvePath(baseDir, fp);
                    raw = Files.readString(p);
                    lang = firstNonBlank(str(obj.get("language")), str(obj.get("lang")), detectLanguage(p.toString()));
                } else {
                    raw = str(obj.containsKey("code") ? obj.get("code") : obj.get("source"));
                    lang = firstNonBlank(str(obj.get("language")), str(obj.get("lang")), "mlog");
                }
                if (obj.containsKey("target")) target = str(obj.get("target"));
            } else {
                String textVal = val.toString();
                if (!textVal.contains("\n") && !textVal.contains("\r")) {
                    Path candidate = resolvePath(baseDir, textVal);
                    if (Files.isRegularFile(candidate)) {
                        raw = Files.readString(candidate);
                        lang = detectLanguage(candidate.toString());
                    } else if (looksLikeFilePath(textVal)) {
                        throw new IllegalArgumentException("Program file not found for '" + name + "': " + candidate);
                    } else {
                        raw = textVal;
                        lang = "mlog";
                    }
                } else {
                    raw = textVal;
                    lang = "mlog";
                }
            }
            Map<String, Object> compiled = compileSingle(raw, lang, target, mode, cli, project, baseReq);
            if (!yes(compiled.get("ok"))) return compiled;
            mergeCompiledOutput(name, compiled, dest);
        }
        return null;
    }

    private static void mergeCompiledOutput(String name, Map<String, Object> compiled, Map<String, String> dest) {
        if (compiled.get("programs") instanceof Map<?, ?> progs) {
            if (progs.size() == 1 && progs.containsKey("main")) {
                dest.put(name, progs.get("main").toString());
            } else {
                for (var e : progs.entrySet()) {
                    String k = e.getKey().toString();
                    dest.put(k.equals("main") ? name : k, e.getValue().toString());
                }
            }
        }
    }

    private static Set<String> inferWorldPrograms(Map<String, Object> layout) {
        Set<String> worldProgs = new HashSet<>();
        if (layout == null || !(layout.get("tiles") instanceof List<?> tiles)) return worldProgs;
        for (Object item : tiles) {
            if (item instanceof Map<?, ?> row && "world-processor".equals(str(row.get("block")))) {
                String prog = str(row.get("program"));
                if (!prog.isBlank()) worldProgs.add(prog);
                else if (row.containsKey("id")) worldProgs.add(str(row.get("id")));
            }
        }
        return worldProgs;
    }

    private static Path resolvePath(Path baseDir, String raw) {
        Path p = Path.of(raw);
        if (p.isAbsolute() || baseDir == null) return p;
        return baseDir.resolve(p).normalize();
    }

    private static boolean looksLikeFilePath(String text) {
        String lower = text.trim().toLowerCase(Locale.ROOT);
        return lower.endsWith(".mlog") || lower.endsWith(".ts") || lower.endsWith(".py")
                || lower.endsWith(".cpp") || lower.endsWith(".cc") || lower.endsWith(".c")
                || lower.endsWith(".sugar") || lower.endsWith(".ls");
    }

    private static Map<String, Object> runSimulation(Parsed cli, Map<String, Object> project, Map<String, Object> req) throws Exception {
        String file = firstNonBlank(text(cli.opts, "source"), cli.positional.isEmpty() ? "" : cli.positional.get(0), text(project, "source"));
        String target = firstNonBlank(text(cli.opts, "target"), text(project, "target"), "processor");
        req.put("target", target);

        Map<String, Object> simCfg = map(project.get("simulation"));
        String simFile = text(cli.opts, "simulationFile");
        if (!simFile.isBlank()) {
            Map<String, Object> loaded = Config.load(Path.of(simFile));
            if (loaded.containsKey("simulation") && loaded.get("simulation") instanceof Map<?, ?>) {
                simCfg = merge(simCfg, map(loaded.get("simulation")));
            } else {
                simCfg = merge(simCfg, loaded);
            }
        }
        if (!simCfg.isEmpty()) req.put("simulation", simCfg);

        for (String key : List.of("ticks", "maxTicks", "steps", "maxSteps", "cycles", "ipt", "seed", "trace", "traceLimit", "markerLimit", "breakpoints")) {
            if (cli.opts.containsKey(key)) req.put(key, cli.opts.get(key));
        }
        loadLinksInto(cli.opts, project, req);

        Map<String, Object> collected = collectNamedPrograms(cli, project, null, Path.of("."), req, "compact");
        if (!yes(collected.get("ok"))) return collected;
        @SuppressWarnings("unchecked")
        Map<String, String> progs = new LinkedHashMap<>((Map<String, String>) collected.get("programs"));

        if (!file.isBlank()) {
            Map<String, Object> compiled = resolvePrograms(file, "compact", cli, project, req);
            if (!yes(compiled.get("ok"))) return compiled;
            if (compiled.get("programs") instanceof Map<?, ?> m) {
                m.forEach((k, v) -> progs.put(k.toString(), v.toString()));
            }
        }
        if (progs.isEmpty()) {
            throw new IllegalArgumentException("Missing program source for " + cli.command + " (supply <file>, --code, --programs, or --project)");
        }
        req.put("programs", progs);
        return Json.call(cli.command, req);
    }

    private static Map<String, Object> runInspect(Parsed cli, Map<String, Object> req) throws Exception {
        String input = firstNonBlank(text(cli.opts, "input"), cli.positional.isEmpty() ? "" : cli.positional.get(0));
        if (!input.isBlank()) req.put("input", input);
        if (yes(cli.opts.get("clipboard"))) req.put("clipboard", true);
        if (yes(cli.opts.get("terrain"))) req.put("terrain", true);
        return Json.call("inspect", req);
    }

    private static Map<String, Object> runSchematic(Parsed cli, Map<String, Object> project, Map<String, Object> req) throws Exception {
        if (cli.positional.isEmpty()) {
            throw new IllegalArgumentException("Usage: mlog schematic <export|edit|inspect|preview|validate> [input] (run 'mlog schematic --help')");
        }
        String action = cli.positional.get(0).toLowerCase(Locale.ROOT);
        req.put("action", action);
        String input = firstNonBlank(text(cli.opts, "input"), cli.positional.size() > 1 ? cli.positional.get(1) : "");
        if (!input.isBlank()) req.put("input", input);

        Map<String, Object> layout = map(project.get("layout"));
        Path layoutBase = text(cli.opts, "project").isBlank() ? Path.of(".") : Path.of(text(cli.opts, "project")).toAbsolutePath().normalize().getParent();
        String layoutFile = text(cli.opts, "layout");
        if (!layoutFile.isBlank()) {
            Path lf = Path.of(layoutFile).toAbsolutePath().normalize();
            layoutBase = lf.getParent();
            Map<String, Object> loaded = Config.load(lf);
            layout = loaded.containsKey("layout") && loaded.get("layout") instanceof Map<?, ?>
                    ? merge(layout, map(loaded.get("layout")))
                    : merge(layout, loaded);
        }
        if (!layout.isEmpty()) req.put("layout", layout);

        Map<String, Object> hardware = map(project.get("hardware"));
        String hwFile = text(cli.opts, "hardware");
        if (!hwFile.isBlank()) hardware = merge(hardware, Config.load(Path.of(hwFile)));
        if (!hardware.isEmpty()) req.put("hardware", hardware);

        Map<String, Object> collected = collectNamedPrograms(cli, project, layout, layoutBase, req, "editable");
        if (!yes(collected.get("ok"))) return collected;
        if (collected.get("programs") instanceof Map<?, ?> progs && !progs.isEmpty()) {
            req.put("programs", progs);
        }

        for (String key : List.of("processor", "output", "base64", "copy", "clipboard", "annotated")) {
            if (cli.opts.containsKey(key)) req.put(key, cli.opts.get(key));
        }
        return Json.call("schematic", req);
    }

    private static Map<String, Object> runMap(Parsed cli, Map<String, Object> project, Map<String, Object> req) throws Exception {
        if (cli.positional.size() < 2) {
            throw new IllegalArgumentException("Usage: mlog map <inspect|edit> <file.msav>");
        }
        req.put("action", cli.positional.get(0).toLowerCase(Locale.ROOT));
        req.put("input", cli.positional.get(1));
        if (!cli.codeSpecs.isEmpty()) {
            String spec = cli.codeSpecs.get(cli.codeSpecs.size() - 1);
            int eq = spec.indexOf('=');
            String file = (eq > 0 && spec.substring(0, eq).matches("[A-Za-z0-9._-]+")) ? spec.substring(eq + 1) : spec;
            Map<String, Object> compiled = resolvePrograms(file, "editable", cli, project, req);
            if (!yes(compiled.get("ok"))) return compiled;
            req.put("programs", compiled.get("programs"));
        }
        for (String key : List.of("processor", "output", "terrain")) {
            if (cli.opts.containsKey(key)) req.put(key, cli.opts.get(key));
        }
        return Json.call("map", req);
    }

    private static Map<String, Object> runBatch(Parsed cli, Map<String, Object> project, Map<String, Object> req) throws Exception {
        String file = firstNonBlank(text(cli.opts, "input"), cli.positional.isEmpty() ? "" : cli.positional.get(0));
        if (file.isBlank()) throw new IllegalArgumentException("Usage: mlog batch <request.json|request.yaml|->");
        Path baseDir = Path.of(".").toAbsolutePath().normalize();
        Map<String, Object> payload;
        if (file.equals("-")) {
            String raw = new String(System.in.readAllBytes(), StandardCharsets.UTF_8);
            var opts = new org.yaml.snakeyaml.LoaderOptions();
            opts.setAllowDuplicateKeys(false);
            payload = map(new org.yaml.snakeyaml.Yaml(new org.yaml.snakeyaml.constructor.SafeConstructor(opts)).load(raw));
        } else {
            Path pf = Path.of(file).toAbsolutePath().normalize();
            baseDir = pf.getParent();
            payload = Config.load(pf);
        }
        if (payload.get("tasks") instanceof List<?> taskList) {
            List<Map<String, Object>> results = new ArrayList<>();
            boolean allOk = true;
            for (Object item : taskList) {
                Map<String, Object> sub = runSingleBatchTask(map(item), baseDir, cli, project, req);
                results.add(sub);
                if (!yes(sub.get("ok"))) allOk = false;
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", allOk);
            out.put("command", "batch");
            out.put("results", results);
            return out;
        }
        return runSingleBatchTask(payload, baseDir, cli, project, req);
    }

    private static Map<String, Object> runSingleBatchTask(
        Map<String, Object> payload, Path baseDir, Parsed cli, Map<String, Object> project, Map<String, Object> req
    ) throws Exception {
        String command = text(payload, "command").toLowerCase(Locale.ROOT);
        if (!BATCH_COMMANDS.contains(command)) {
            throw new IllegalArgumentException("Invalid or missing batch 'command': " + command + " (expected one of " + BATCH_COMMANDS + ")");
        }
        Map<String, Object> workerReq = new LinkedHashMap<>(payload);
        workerReq.remove("command");
        workerReq.put("gameJar", req.get("gameJar"));
        if (req.containsKey("verbose")) workerReq.put("verbose", true);
        if (req.containsKey("json")) workerReq.put("json", true);
        if (req.containsKey("patch") && !workerReq.containsKey("patch")) workerReq.put("patch", req.get("patch"));

        Path layoutDir = baseDir;
        if (workerReq.get("layout") instanceof String layoutPath && !layoutPath.isBlank()) {
            Path lf = resolvePath(baseDir, layoutPath);
            layoutDir = lf.getParent();
            workerReq.put("layout", Config.load(lf));
        }
        Map<String, Object> layoutObj = workerReq.get("layout") instanceof Map<?, ?> ? map(workerReq.get("layout")) : null;
        String defaultTarget = firstNonBlank(text(workerReq, "target"), "processor");
        String mode = firstNonBlank(text(workerReq, "mode"), "editable");
        Set<String> worldProgs = inferWorldPrograms(layoutObj);

        Map<String, String> resolved = new LinkedHashMap<>();
        if (layoutObj != null && layoutObj.get("programs") instanceof Map<?, ?> layoutProgs) {
            Map<String, Object> err = loadProgramMap(layoutProgs, layoutDir, resolved, worldProgs, defaultTarget, mode, cli, project, req);
            if (err != null) return err;
        }
        if (workerReq.get("programs") instanceof Map<?, ?> progMap) {
            Map<String, Object> err = loadProgramMap(progMap, baseDir, resolved, worldProgs, defaultTarget, mode, cli, project, req);
            if (err != null) return err;
        }
        if (workerReq.get("source") instanceof String srcPath && !srcPath.isBlank()) {
            Path sf = resolvePath(baseDir, srcPath);
            if (Files.isRegularFile(sf)) {
                Map<String, Object> err = loadProgramMap(Map.of("main", sf.toString()), baseDir, resolved, worldProgs, defaultTarget, mode, cli, project, req);
                if (err != null) return err;
                workerReq.remove("source");
            }
        }
        if (!resolved.isEmpty()) {
            workerReq.put("programs", resolved);
        }
        if (workerReq.get("sim") instanceof String simPath && !simPath.isBlank()) {
            Path sf = resolvePath(baseDir, simPath);
            workerReq.put("simulation", Config.load(sf));
            workerReq.remove("sim");
        }
        return Json.call(command, workerReq);
    }

    private static void loadLibraryInto(Map<String, Object> opts, Map<String, Object> project, Map<String, Object> req) throws IOException {
        String libPath = firstNonBlank(text(opts, "library"), text(project, "library"));
        if (!libPath.isBlank()) req.put("library", Files.readString(Path.of(libPath)));
    }

    private static void loadLinksInto(Map<String, Object> opts, Map<String, Object> project, Map<String, Object> req) throws IOException {
        String linksPath = text(opts, "links");
        if (!linksPath.isBlank()) {
            req.put("links", Config.load(Path.of(linksPath)));
        } else if (project.containsKey("links")) {
            req.put("links", project.get("links"));
        }
    }

    private static String readSource(String file) throws IOException {
        if (file.equals("-")) {
            return new String(System.in.readAllBytes(), StandardCharsets.UTF_8);
        }
        return Files.readString(Path.of(file));
    }

    private static String detectLanguage(String file) {
        String lower = file.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".mlog")) return "mlog";
        if (lower.endsWith(".py")) return "python";
        if (lower.endsWith(".cpp") || lower.endsWith(".cc") || lower.endsWith(".cxx") || lower.endsWith(".c")) return "cpp";
        if (lower.endsWith(".sugar") || lower.endsWith(".ls")) return "sugar";
        return "ts";
    }

    private static String stripExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) return v;
        }
        return "";
    }

    private static int exitCode(Map<String, Object> result, int fallback) {
        Object v = result.get("exitCode");
        return v instanceof Number n ? n.intValue() : fallback;
    }

    private static void emit(Map<String, Object> result, boolean jsonMode) {
        if (jsonMode) {
            System.out.println(Json.GSON.toJson(result));
            return;
        }
        boolean success = yes(result.get("ok"));
        if (!success) {
            if (result.get("diagnostics") instanceof List<?> diags && !diags.isEmpty()) {
                for (Object item : diags) {
                    if (item instanceof Map<?, ?> d) {
                        StringBuilder loc = new StringBuilder();
                        if (d.containsKey("tile")) loc.append(" [tile ").append(d.get("tile")).append("]");
                        if (d.containsKey("field")) loc.append(" [field ").append(d.get("field")).append("]");
                        if (d.containsKey("line")) loc.append(" (line ").append(d.get("line")).append(d.containsKey("column") ? ":" + d.get("column") : "").append(")");
                        System.err.println("[" + d.get("severity") + "] " + d.get("code") + loc + ": " + d.get("message"));
                        if (d.containsKey("hint")) {
                            System.err.println("  hint: " + d.get("hint"));
                        }
                    } else {
                        System.err.println(item);
                    }
                }
            } else {
                System.err.println(Json.GSON.toJson(result));
            }
            return;
        }

        if (result.containsKey("programs") && !result.containsKey("written")) {
            if (result.get("programs") instanceof Map<?, ?> progs && progs.size() == 1 && progs.containsKey("main")) {
                System.out.print(progs.get("main"));
                if (!progs.get("main").toString().endsWith("\n")) System.out.println();
                return;
            }
        }
        if (result.containsKey("source") && !result.containsKey("output")) {
            System.out.print(result.get("source"));
            if (!result.get("source").toString().endsWith("\n")) System.out.println();
            return;
        }
        if (result.containsKey("base64") && !result.containsKey("output")) {
            System.out.println(result.get("base64"));
            return;
        }
        if (result.containsKey("written") && result.get("written") instanceof List<?> files) {
            for (Object f : files) System.out.println("Wrote " + f);
            return;
        }
        if (result.containsKey("output")) {
            System.out.println("Wrote " + result.get("output"));
            return;
        }
        if (result.containsKey("blocks") && result.size() == 2) {
            System.out.println("OK (" + result.get("blocks") + " blocks loaded)");
            return;
        }
        System.out.println(Json.GSON.toJson(result));
    }
}
