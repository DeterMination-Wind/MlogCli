# MlogCli

Command-line toolchain for **Mindustry Logic (MLOG)** powered by [LogicSugar](https://github.com/DeterMination-Wind/LogicSugar) and your local `Mindustry.jar`.

MlogCli runs each compilation, vanilla verification, headless simulation, debugging, profiling, and schematic/map operation in an isolated worker JVM so LogicSugar's parser extensions never leak into vanilla Mindustry verification.

## Features

- **Compile & Check**: Compile TypeScript (`.ts`), Python (`.py`), C++ (`.cpp`), LogicSugar (`.sugar`), or native `.mlog` into vanilla-verified MLOG, with `editable` (carrier-verified source recovery) or `compact` output.
- **Vanilla Verification**: Verify instruction counts, labels, assembly completeness, link constraints, and compressed storage limits in a clean vanilla Mindustry JVM.
- **Decompile**: Roundtrip-verified decompilation from `.mlog` back to TypeScript, Python, C++, or Sugar.
- **Headless Simulation, Debugging & Profiling**: Deterministic tick-by-tick simulation of processors, memory cells/banks, messages, units, and MSAV snapshots; interactive or JSON breakpoint debugging; per-instruction hotspot & opcode profiling.
- **Schematics & Maps**: Export, inspect, validate (including hyper-processor cryofluid routing witnesses), edit, and render annotated PNG previews (`.png`) of `.msch` schematics, plus lossless processor patching for `.msav` maps.
- **Symbol Catalog**: Query Mindustry & LogicSugar functions, namespaces, sensors, blocks, items, liquids, and units (including Data Patches).

## Requirements

- **Java 17+**
- A local **Mindustry** desktop JAR (`Mindustry.jar`, baseline verified against `v160.1`)
- **Python 3** (only needed to run the integration test suite)

## Build & Test

```bash
# Build distribution (build/app and build/distributions/MlogCli-0.1.0.zip)
./gradlew assemble -PmindustryJar=/path/to/Mindustry.jar

# Run end-to-end acceptance tests against your Mindustry.jar
./gradlew check -PmindustryJar=/path/to/Mindustry.jar
```

On Windows, use `gradlew.bat` and `build\app\bin\mlog.cmd`.

## Quick Start

```bash
# 1. Configure your Mindustry.jar (or set MINDUSTRY_JAR)
./build/app/bin/mlog config --game-jar /path/to/Mindustry.jar

# 2. Query symbols
./build/app/bin/mlog symbols @copper --json

# 3. Compile TypeScript to verified MLOG (or pipe stdin with - and --lang)
./build/app/bin/mlog compile examples/counter.ts -o counter.mlog
cat examples/counter.ts | ./build/app/bin/mlog compile - --lang ts

# 4. Run headless simulation
./build/app/bin/mlog simulate examples/counter.ts --sim examples/scene.yaml --json

# 5. Debug interactively or with JSON breakpoints
./build/app/bin/mlog debug counter.mlog --sim examples/scene.yaml
./build/app/bin/mlog debug counter.mlog --sim examples/scene.yaml --break 0 --json

# 6. Profile instruction hotspots
./build/app/bin/mlog profile counter.mlog --sim examples/scene.yaml --json

# 7. Export and preview a schematic
./build/app/bin/mlog schematic export --layout examples/layout.yaml --code examples/counter.ts -o counter.msch
./build/app/bin/mlog schematic preview counter.msch --annotated -o preview.png

# 8. Inspect or patch a .msav map processor
./build/app/bin/mlog map inspect save.msav --json
./build/app/bin/mlog map edit save.msav --processor 10,12 --code examples/counter.ts -o patched.msav
```

## Commands

| Command | Description |
| --- | --- |
| `config` | Locate, probe, and save the Mindustry game JAR |
| `probe` | Verify the configured Mindustry JAR loads cleanly |
| `symbols [query]` | Query functions, constants, sensors, and content |
| `check <file>` | Compile and verify without writing output files |
| `compile <file>` | Compile TS/Python/C++/Sugar/MLOG to verified MLOG |
| `verify <file>` | Verify native `.mlog` in a clean vanilla JVM |
| `decompile <file>` | Decompile `.mlog` to TS/Python/C++/Sugar with roundtrip check |
| `simulate <file>` | Run deterministic headless simulation |
| `debug <file>` | Interactive REPL or JSON breakpoint debugger |
| `profile <file>` | Collect per-instruction hotspot and opcode profiles |
| `schematic <action>` | `export`, `edit`, `inspect`, `validate`, or `preview` `.msch` files |
| `inspect <file>` | Inspect a `.msch` schematic or `.msav` map |
| `map <action>` | `inspect` or `edit` processor code inside a `.msav` file |

## Options Reference

| Group | Options |
| --- | --- |
| Global | `-j`/`--json`, `--game-jar <path>`, `--project <yaml>`, `--patch <path>`, `--verbose`, `-h`/`--help`, `-v`/`--version` |
| Game config | `--list`, `--rescan`, `--declare vanilla\|custom\|unsure`, `--experimental`, `--non-interactive` |
| Compiler / Symbols | `-l`/`--lang ts\|python\|cpp\|sugar\|mlog`, `-t`/`--target processor\|world`, `-m`/`--mode editable\|compact`, `--to <lang>`, `--library <file>`, `--links <yaml>`, `--auto-parallel` / `--no-auto-parallel`, `--query <text>`, `--category <cat>`, `-o`/`--output <path>` |
| Simulation / Debug | `--sim`/`--scene`/`--fixture <yaml>`, `--ticks`/`--max-ticks <n>`, `--steps`/`--max-steps <n>`, `--cycles <n>`, `--ipt <n>`, `--seed <n>`, `--trace`, `--trace-limit <n>`, `-b`/`--break <pc\|proc:pc>` |
| Schematics / Maps | `--layout <yaml>`, `--hardware <yaml>`, `--code <file\|->`, `--processor <x,y>`, `--input <file\|base64>`, `--base64`, `--copy`, `--clipboard`, `--annotated`, `--terrain` |

Source arguments (`<file>` and `--code`) accept `-` to read from `stdin` (specify `--lang` when piping non-TypeScript code).

## License

Licensed under the GNU General Public License v3.0 — see [LICENSE](LICENSE) and [NOTICE.md](NOTICE.md).
