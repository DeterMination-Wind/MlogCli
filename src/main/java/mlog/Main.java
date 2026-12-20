package mlog;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

import static mlog.Config.*;

/** CLI entry point for MlogCli. */
public final class Main {
    static final String VERSION = "0.1.0";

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
                if (jsonMode) {
                    var res = ok();
                    res.put("version", VERSION);
                    res.put("commands", List.of("config", "probe", "symbols", "check", "compile", "verify",
                            "decompile", "simulate", "debug", "profile", "schematic", "inspect", "map", "version", "help"));
                    emit(res, true);
                } else {
                    printHelp();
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
                    case "out", "output" -> p.opts.put("output", val != null ? val : nextValue(args, ++i, a));
                    case "lang", "language" -> p.opts.put("language", val != null ? val : nextValue(args, ++i, a));
                    case "sim", "scene", "fixture" -> p.opts.put("simulationFile", val != null ? val : nextValue(args, ++i, a));
                    case "ticks", "max-ticks", "steps", "max-steps", "cycles", "ipt", "seed", "trace-limit" -> {
                        String raw = val != null ? val : nextValue(args, ++i, a);
                        try { p.opts.put(camel(key), Integer.parseInt(raw)); }
                        catch (NumberFormatException ex) { throw new IllegalArgumentException("Expected integer for --" + key + ": " + raw); }
                    }
                    case "game-jar", "target", "mode", "to", "library", "links", "patch", "project",
                         "query", "category", "declare", "layout", "hardware", "code",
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
            default -> error("cli.command", "Unknown command: " + cli.command, 2);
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

    private static Map<String, Object> resolvePrograms(String file, String defaultMode,
                                                       Parsed cli, Map<String, Object> project,
                                                       Map<String, Object> baseReq) throws Exception {
        String lang = firstNonBlank(text(cli.opts, "language"), text(project, "language"), detectLanguage(file));
        String raw = readSource(file);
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
        compileReq.put("target", firstNonBlank(text(cli.opts, "target"), text(project, "target"), "processor"));
        compileReq.put("mode", firstNonBlank(text(cli.opts, "mode"), text(project, "mode"), defaultMode));
        if (cli.opts.containsKey("autoParallel")) compileReq.put("autoParallel", cli.opts.get("autoParallel"));
        else if (project.containsKey("autoParallel")) compileReq.put("autoParallel", project.get("autoParallel"));
        loadLibraryInto(cli.opts, project, compileReq);
        if (baseReq.containsKey("links")) compileReq.put("links", baseReq.get("links"));
        else loadLinksInto(cli.opts, project, compileReq);
        return Json.call("compile", compileReq);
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

        for (String key : List.of("ticks", "maxTicks", "steps", "maxSteps", "cycles", "ipt", "seed", "trace", "traceLimit", "breakpoints")) {
            if (cli.opts.containsKey(key)) req.put(key, cli.opts.get(key));
        }
        loadLinksInto(cli.opts, project, req);

        if (!file.isBlank()) {
            Map<String, Object> compiled = resolvePrograms(file, "compact", cli, project, req);
            if (!yes(compiled.get("ok"))) return compiled;
            req.put("programs", compiled.get("programs"));
        } else if (project.get("programs") instanceof Map<?, ?>) {
            req.put("programs", project.get("programs"));
        } else {
            throw new IllegalArgumentException("Missing program source for " + cli.command);
        }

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
            throw new IllegalArgumentException("Usage: mlog schematic <export|edit|inspect|preview|validate> [input]");
        }
        String action = cli.positional.get(0).toLowerCase(Locale.ROOT);
        req.put("action", action);
        String input = firstNonBlank(text(cli.opts, "input"), cli.positional.size() > 1 ? cli.positional.get(1) : "");
        if (!input.isBlank()) req.put("input", input);

        Map<String, Object> layout = map(project.get("layout"));
        String layoutFile = text(cli.opts, "layout");
        if (!layoutFile.isBlank()) {
            Map<String, Object> loaded = Config.load(Path.of(layoutFile));
            layout = loaded.containsKey("layout") && loaded.get("layout") instanceof Map<?, ?>
                    ? merge(layout, map(loaded.get("layout")))
                    : merge(layout, loaded);
        }
        if (!layout.isEmpty()) req.put("layout", layout);

        Map<String, Object> hardware = map(project.get("hardware"));
        String hwFile = text(cli.opts, "hardware");
        if (!hwFile.isBlank()) hardware = merge(hardware, Config.load(Path.of(hwFile)));
        if (!hardware.isEmpty()) req.put("hardware", hardware);

        String codeFile = text(cli.opts, "code");
        if (!codeFile.isBlank()) {
            Map<String, Object> compiled = resolvePrograms(codeFile, "editable", cli, project, req);
            if (!yes(compiled.get("ok"))) return compiled;
            req.put("programs", compiled.get("programs"));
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
        String codeFile = text(cli.opts, "code");
        if (!codeFile.isBlank()) {
            Map<String, Object> compiled = resolvePrograms(codeFile, "editable", cli, project, req);
            if (!yes(compiled.get("ok"))) return compiled;
            req.put("programs", compiled.get("programs"));
        }
        for (String key : List.of("processor", "output", "terrain")) {
            if (cli.opts.containsKey(key)) req.put(key, cli.opts.get(key));
        }
        return Json.call("map", req);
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
                        String loc = d.containsKey("line") ? " (line " + d.get("line") + (d.containsKey("column") ? ":" + d.get("column") : "") + ")" : "";
                        System.err.println("[" + d.get("severity") + "] " + d.get("code") + loc + ": " + d.get("message"));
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

    private static void printHelp() {
        System.out.println("""
                MlogCli %s — Mindustry Logic compiler, verifier, simulator & blueprint CLI

                Usage:
                  mlog <command> [options] [args]

                Commands:
                  config     Locate, validate, and save the Mindustry game JAR
                  probe      Verify the configured Mindustry JAR loads cleanly
                  symbols    Query Mindustry/LogicSugar functions, constants, and content
                  check      Compile and verify source against vanilla Mindustry (no files written)
                  compile    Compile TS/Python/C++/Sugar/MLOG to verified MLOG
                  verify     Verify native MLOG in a clean vanilla Mindustry process
                  decompile  Decompile MLOG back to TS/Python/C++/Sugar with roundtrip check
                  simulate   Run headless deterministic simulation of processors, units & buildings
                  debug      Interactive or breakpoint-driven MLOG debugger
                  profile    Collect per-instruction hotspot and opcode profiles
                  schematic  Export, edit, inspect, validate, or preview (.png) .msch schematics
                  inspect    Inspect a .msch schematic or .msav map
                  map        Inspect or patch processor code inside a .msav save/map
                  version    Show version
                  help       Show this help message

                Common Options:
                  -j, --json              Emit structured JSON output
                  --game-jar <path>       Path to Mindustry.jar (or set MINDUSTRY_JAR)
                  -l, --lang <id>         Source language: ts, python, cpp, sugar, mlog
                  -t, --target <t>        Target processor type: processor (default), world
                  -m, --mode <m>          Compile mode: editable (default), compact
                  -o, --output <path>     Output file or directory
                  --patch <path>          Apply a Mindustry Data Patch (.hjson/.json/dir/.zip)
                  --project <file>        Load defaults from a YAML project file
                  --verbose               Print stack traces on unexpected errors

                Pass '-' as a source file or --code value to read from stdin (set --lang for non-TS).
                """.formatted(VERSION));
    }
}
