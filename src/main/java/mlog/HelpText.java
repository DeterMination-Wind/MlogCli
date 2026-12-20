package mlog;

import java.util.*;

/** Command and subcommand help text for MlogCli. */
final class HelpText {
    private HelpText() {}

    static String render(String version, String command, String subcommand) {
        String key = command == null ? "" : command.toLowerCase(Locale.ROOT);
        String sub = subcommand == null ? "" : subcommand.toLowerCase(Locale.ROOT);
        if (key.equals("schematic") && !sub.isEmpty()) {
            return switch (sub) {
                case "export" -> schematicExport();
                case "validate" -> schematicValidate();
                case "edit" -> schematicEdit();
                case "inspect" -> schematicInspect();
                case "preview" -> schematicPreview();
                default -> schematicOverview();
            };
        }
        return switch (key) {
            case "schematic" -> schematicOverview();
            case "simulate" -> simulateHelp();
            case "debug" -> debugHelp();
            case "profile" -> profileHelp();
            case "compile", "check" -> compileHelp();
            case "verify" -> verifyHelp();
            case "decompile" -> decompileHelp();
            case "map" -> mapHelp();
            case "batch" -> batchHelp();
            case "config" -> configHelp();
            case "symbols" -> symbolsHelp();
            default -> globalHelp(version);
        };
    }

    private static String globalHelp(String version) {
        return """
                MlogCli %s - Mindustry Logic compiler, verifier, simulator & blueprint CLI

                Usage:
                  mlog <command> [options] [args]
                  mlog <command> [subcommand] --help

                Commands:
                  config     Locate, validate, and save the Mindustry game JAR
                  probe      Verify the configured Mindustry JAR loads cleanly
                  symbols    Query Mindustry/LogicSugar functions, constants, and content
                  check      Compile and verify source against vanilla Mindustry (no files written)
                  compile    Compile TS/Python/C++/Sugar/MLOG to verified MLOG
                  verify     Verify native MLOG in a clean vanilla Mindustry process
                  decompile  Decompile MLOG back to TS/Python/C++/Sugar with roundtrip check
                  simulate   Run headless deterministic simulation (including world-processor & markers)
                  debug      Interactive or breakpoint-driven MLOG debugger
                  profile    Collect per-instruction hotspot and opcode profiles
                  schematic  Export, edit, inspect, validate, or preview (.png) .msch schematics
                  inspect    Inspect a .msch schematic or .msav map
                  map        Inspect or patch processor code inside a .msav save/map
                  batch      Execute a structured JSON/YAML request directly (stable automation API)
                  version    Show version
                  help       Show help for a command (e.g. mlog help schematic export)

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
                """.formatted(version);
    }

    private static String schematicOverview() {
        return """
                Usage:
                  mlog schematic <export|edit|inspect|validate|preview> [input] [options]

                Subcommands:
                  export     Build a .msch schematic from a layout YAML + one or more programs
                  validate   Validate layout, links, cryofluid routing, and emit budget summary
                  edit       Modify tiles or replace processor code in an existing .msch
                  inspect    Inspect tiles, links, code, and budget summary of a .msch
                  preview    Render a .msch (optionally --annotated) to a PNG image

                Run 'mlog schematic <subcommand> --help' for schema, limits, and examples.
                """;
    }

    private static String schematicExport() {
        return """
                Usage:
                  mlog schematic export --layout <layout.yaml> [options] -o <out.msch>

                Multi-Program Inputs (highest precedence first):
                  --code <name=file>        Repeatable named program (e.g. --code render0=render0.mlog)
                  --code <file>             Single 'main' program (auto-compiles .ts/.py/.cpp/.sugar)
                  --programs <yaml|json>    Mapping of programName -> file path or inline code
                  --programs-dir <dir>      Load all .mlog/.ts/.py/.cpp/.sugar files by filename stem
                  layout.yaml 'programs:'   Declared directly inside layout YAML (relative paths supported)

                Other Options:
                  --layout <yaml|json>      Schematic layout definition (required)
                  --hardware <yaml|json>    Optional processor count limits
                  -o, --output <file.msch>  Write .msch binary output
                  --base64                  Include Base64 schematic string in output
                  --copy                    Copy Base64 schematic string to clipboard
                  -t, --target <t>          Default compile target (auto-upgrades to 'world' for world-processor tiles)
                  -m, --mode <m>            Compile mode: editable (default) or compact
                  -j, --json                Output structured JSON including 'summary' budget report

                Program Resolution Order per Processor Tile:
                  1. tile.program (looks up key in merged programs map)
                  2. tile.id (if key exists in merged programs map)
                  3. tile.code (inline MLOG string)

                Links & getlink Ordering:
                  - Link names MUST start with the target block's Mindustry link prefix:
                    memory-cell/memory-bank/world-cell -> 'cell' (e.g. cell1, cell2)
                    message/world-message -> 'message' (e.g. message1)
                    logic-display/large-logic-display -> 'display' (e.g. display1)
                  - Entry order in tile.links is preserved and matches 0-based 'getlink <var> <index>'.

                Key Mindustry Limits:
                  - Instructions per processor: 1,000
                  - Uncompressed code size: 102,400 bytes (100 KiB)
                  - Compressed processor config (code + links): 16,000 bytes
                  - Links per processor: 6,000
                  - Memory capacity: memory-cell = 64, memory-bank = 512, world-cell = 512 doubles
                  - World markers (makemarker): 20,000 total

                Example Multi-Program layout.yaml:
                  name: MultiWorldDemo
                  programs:
                    render0: render0.mlog
                    writer0: writer0.mlog
                  tiles:
                    - id: writer
                      block: world-processor
                      x: 0
                      y: 0
                      program: writer0
                      links:
                        cell1: mem
                    - id: render
                      block: world-processor
                      x: 1
                      y: 0
                      program: render0
                      links:
                        cell1: mem
                        message1: msg
                    - id: mem
                      block: world-cell
                      x: 0
                      y: 1
                    - id: msg
                      block: message
                      x: 1
                      y: 1
                """;
    }

    private static String schematicValidate() {
        return """
                Usage:
                  mlog schematic validate <input.msch|base64> [--layout <yaml>] [--hardware <yaml>] [--json]

                Validates tile placement, overlaps, processor count limits, cryofluid routing
                (including virtual pipes and inlets for hyper-processors), and emits a full
                'summary' with per-processor instruction/byte/link budgets, static memory bounds,
                marker contention checks, and static wait timing estimates.
                """;
    }

    private static String schematicEdit() {
        return """
                Usage:
                  mlog schematic edit <input.msch> --processor <x,y> --code <file> -o <out.msch>
                  mlog schematic edit <input.msch> --layout <patch.yaml> [--code name=file ...] -o <out.msch>

                Options:
                  --processor <x,y>         Replace code on the processor at tile (x,y)
                  --code <file|name=file>   Replacement code (auto-compiles non-MLOG; supports '-')
                  --programs <yaml|json>    Named programs map for layout edits
                  --programs-dir <dir>      Directory of named programs
                  --layout <yaml>           Partial tile additions, moves, removals, or rewires
                  -o, --output <out.msch>   Output .msch path (must not overwrite input)
                """;
    }

    private static String schematicInspect() {
        return """
                Usage:
                  mlog schematic inspect <input.msch|base64> [--clipboard] [--json]

                Reads a .msch file or Base64 string and reports dimensions, tags, every tile's
                block/coords/rotation/links/code/compressedBytes, plus the 'summary' budget report.
                """;
    }

    private static String schematicPreview() {
        return """
                Usage:
                  mlog schematic preview <input.msch> [--layout <yaml>] [--annotated] -o <preview.png>

                Renders a schematic plan PNG. Pass --annotated to include coordinate axes,
                processor links, bridge links, title header, and color legend.
                """;
    }

    private static String simulateHelp() {
        return """
                Usage:
                  mlog simulate <source|-> [options]
                  mlog simulate --project <mlog.yaml> [options]
                  mlog simulate --programs <programs.yaml> --sim <scene.yaml> [options]

                Options:
                  --sim, --scene <yaml>     Simulation fixture (width, height, links, memory, units, processors)
                  --code <name=file>        Repeatable named programs for multi-processor scenes
                  --programs <yaml|json>    Named programs map
                  --programs-dir <dir>      Directory of named programs
                  -t, --target <t>          processor (default) or world (required for world-processor / world-cell)
                  --ticks, --max-ticks <n>  Max ticks to run (default: 60)
                  --steps, --max-steps <n>  Max total instruction steps
                  --cycles <n>              Stop after N completed cycles on primary processor
                  --ipt <n>                 Override instructions per tick
                  --seed <n>                Deterministic RNG seed (default: 0)
                  --trace                   Record per-instruction execution trace
                  --trace-limit <n>         Max trace entries (default: 500)
                  -j, --json                Output structured JSON

                World Processors & Markers:
                  Pass '--target world' to simulate world-processor with world-cell/world-message.
                  Every 'makemarker' and 'setmarker' instruction is automatically recorded in
                  'markerEvents' (with tick, processor, pc, id, and arguments) along with final
                  marker states in 'markers'.
                """;
    }

    private static String debugHelp() {
        return """
                Usage:
                  mlog debug <source> [--sim <scene.yaml>] [-b <pc|proc:pc>] [--json]

                Interactive REPL (without --json):
                  step [n], tick [n], continue, break <pc|proc:pc>, clear [pc|proc:pc],
                  vars [proc], print <var> [proc], list [proc], state, proc [id], help, quit

                Batch Breakpoint Mode (with --json):
                  Runs until a breakpoint (-b / --break), stop, or tick/step limit and outputs JSON.
                """;
    }

    private static String profileHelp() {
        return """
                Usage:
                  mlog profile <source> [--sim <scene.yaml>] [--ticks <n>] [--cycles <n>] [--json]

                Collects per-processor executed steps, cycles, IPT utilization, opcode frequency
                distribution, unexecuted instruction count, and top-25 instruction hotspots.
                """;
    }

    private static String compileHelp() {
        return """
                Usage:
                  mlog compile <source|-> [-l ts|python|cpp|sugar|mlog] [-t processor|world] [-m editable|compact] [-o <out>] [--json]
                  mlog check <source|-> [same options]

                Compiles source via LogicSugar and verifies the emitted MLOG in a clean vanilla
                Mindustry JVM. 'check' verifies without writing files.
                """;
    }

    private static String verifyHelp() {
        return """
                Usage:
                  mlog verify <file.mlog|-> [-t processor|world] [--links <yaml>] [--patch <path>] [--json]

                Verifies native MLOG in a clean vanilla Mindustry JVM with zero mod parsers loaded.
                """;
    }

    private static String decompileHelp() {
        return """
                Usage:
                  mlog decompile <file.mlog|-> [--to ts|python|cpp|sugar|mlog] [-t processor|world] [-o <out>] [--json]

                Decompiles MLOG back to high-level code and verifies exact executable-stream roundtrip.
                """;
    }

    private static String mapHelp() {
        return """
                Usage:
                  mlog map inspect <save.msav> [--terrain] [--json]
                  mlog map edit <save.msav> --processor <x,y> --code <file|-> -o <patched.msav> [--json]

                Losslessly inspects or patches processor code inside a .msav save/map file.
                Non-MLOG --code files (.ts/.py/.cpp/.sugar) are compiled automatically.
                """;
    }

    private static String batchHelp() {
        return """
                Usage:
                  mlog batch <request.json|request.yaml|-> [--json]

                Stable public automation API for executing any worker command directly from a
                JSON/YAML request without touching internal classes or Mindustry.jar classpaths.

                Request Schema:
                  {
                    "command": "schematic",       // schematic|inspect|map|simulate|debug|profile|compile|check|verify|decompile|symbols|probe
                    "action": "export",           // for schematic/map
                    "layout": { ... },            // inline object or file path
                    "programs": {                 // inline code or file paths (relative to request file)
                      "render0": "render0.mlog",
                      "writer0": "writer0.mlog"
                    },
                    "output": "out.msch"
                  }

                Multi-Task Batch:
                  { "tasks": [ { "command": "schematic", ... }, { "command": "simulate", ... } ] }
                """;
    }

    private static String configHelp() {
        return """
                Usage:
                  mlog config [--game-jar <path>] [--list] [--rescan] [--declare vanilla|custom|unsure] [--experimental] [--non-interactive] [--json]

                Locates, validates, probes, and saves your local Mindustry.jar path to ~/.mlogcli/config.yaml.
                """;
    }

    private static String symbolsHelp() {
        return """
                Usage:
                  mlog symbols [query] [--category <cat>] [-l ts|python|cpp|sugar|mlog] [--library <file>] [--patch <path>] [--json]

                Queries Mindustry and LogicSugar functions, namespaces, sensors, constants, blocks, items, liquids, and units.
                """;
    }
}
