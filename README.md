# MlogCli

[简体中文](#简体中文) | [English](#english)

---

## 简体中文

基于 [LogicSugar](https://github.com/DeterMination-Wind/LogicSugar) 与本地 `Mindustry.jar` 的 **Mindustry Logic（MLOG）** 命令行工具链。

MlogCli 在每次编译、原版校验、无头模拟、调试、性能分析以及蓝图/存档操作时都会启动独立的工作 JVM，确保 LogicSugar 的解析器扩展不会污染纯净原版 Mindustry 校验。

### 核心特性

- **多语言编译与检查**：支持 TypeScript（`.ts`）、Python（`.py`）、C++（`.cpp`）、LogicSugar（`.sugar`）与原生 `.mlog`，提供 `editable`（可逆源码载体校验）与 `compact`（精简）两种输出模式。
- **纯净原版校验**：在不含任何 Mod 解析器的纯净原版 Mindustry JVM 中校验指令数、标签数、汇编完整性、链接约束与压缩存储上限。
- **往返可验证反编译**：支持将 `.mlog` 反编译回 TypeScript、Python、C++ 或 Sugar，并进行可执行流往返一致性验证。
- **无头模拟、调试与性能分析**：确定性逐 tick 模拟处理器（含 `world-processor`、`world-cell` 与 `makemarker`/`setmarker` Marker 事件记录）、内存单元/内存库、信息板、单位与 `.msav` 存档快照；支持交互式 REPL 与 JSON 断点调试，以及逐指令热点与 opcode 性能统计。
- **多程序蓝图与预算汇总**：支持在 `layout.yaml` 中直接声明 `programs:`，或通过可重复 `--code name=file`、`--programs <yaml/json>`、`--programs-dir <dir>` 传入多程序；`export` / `validate` 自动输出包含指令数、字节数、压缩体积、链接数、内存越界、Marker 争用与静态 `wait` 时序的 `summary` 预算报告，并给出带 `tile` / `field` / `hint` 的可操作诊断。
- **公开批处理接口与子命令帮助**：提供稳定的 `mlog batch <request.json|yaml|->` 公开 JSON/YAML 批处理入口，以及完整的子命令帮助（如 `mlog schematic export --help`）。
- **符号目录与 Data Patch**：支持查询 Mindustry 与 LogicSugar 函数、命名空间、传感器、方块、物品、液体与单位（支持 `--patch` 加载 Data Patch）。

### 环境要求

- **Java 17+**
- 本地 **Mindustry** 桌面端 JAR（`Mindustry.jar`，基线已针对 `v160.1` 验证）
- **Python 3**（仅运行集成测试时需要）

### 构建与测试

```bash
# 构建发行包（build/app 与 build/distributions/MlogCli-0.2.0.zip）
./gradlew assemble -PmindustryJar=/path/to/Mindustry.jar

# 使用本地 Mindustry.jar 运行端到端实机验收测试
./gradlew check -PmindustryJar=/path/to/Mindustry.jar
```

Windows 环境请使用 `gradlew.bat` 与 `build\app\bin\mlog.cmd`（启动脚本已默认启用 UTF-8 控制台编码）。

### 快速开始

```bash
# 1. 配置本地 Mindustry.jar（或设置环境变量 MINDUSTRY_JAR）
./build/app/bin/mlog config --game-jar /path/to/Mindustry.jar

# 2. 查看任意子命令的详细帮助与 Schema
./build/app/bin/mlog schematic export --help

# 3. 编译 TypeScript 为原版校验通过的 MLOG（支持通过 - 与 --lang 从 stdin 读取）
./build/app/bin/mlog compile examples/counter.ts -o counter.mlog
cat examples/counter.ts | ./build/app/bin/mlog compile - --lang ts

# 4. 运行无头模拟（支持 world-processor、world-cell 与 Marker 事件）
./build/app/bin/mlog simulate examples/counter.ts --sim examples/scene.yaml --json
./build/app/bin/mlog simulate examples/multi_program/render0.mlog --sim examples/multi_program/scene.yaml --target world --json

# 5. 导出多程序蓝图（含预算 summary）并渲染带标注 PNG 预览图
./build/app/bin/mlog schematic export --layout examples/multi_program/layout.yaml -o multi.msch --json
./build/app/bin/mlog schematic preview multi.msch --annotated -o preview.png

# 6. 交互式调试、JSON 断点调试与性能分析
./build/app/bin/mlog debug counter.mlog --sim examples/scene.yaml
./build/app/bin/mlog debug counter.mlog --sim examples/scene.yaml --break 0 --json
./build/app/bin/mlog profile counter.mlog --sim examples/scene.yaml --json

# 7. 检查或无损替换 .msav 存档中的处理器代码
./build/app/bin/mlog map inspect save.msav --json
./build/app/bin/mlog map edit save.msav --processor 10,12 --code examples/counter.ts -o patched.msav

# 8. 使用公开批处理接口（JSON/YAML 或 stdin）
./build/app/bin/mlog batch request.json --json
```

### 命令一览

| 命令 | 说明 |
| --- | --- |
| `config` | 扫描、校验并保存本地 Mindustry 游戏 JAR |
| `probe` | 验证当前配置的 Mindustry JAR 可正常加载 |
| `symbols [query]` | 查询函数、常量、传感器与游戏内容符号 |
| `check <file>` | 编译并校验源码，不写入输出文件 |
| `compile <file>` | 将 TS/Python/C++/Sugar/MLOG 编译为已校验的 MLOG |
| `verify <file>` | 在纯净原版 JVM 中校验原生 `.mlog` |
| `decompile <file>` | 将 `.mlog` 反编译为 TS/Python/C++/Sugar 并做往返校验 |
| `simulate <file>` | 运行确定性无头模拟（含 `world-cell` 与 Marker 事件） |
| `debug <file>` | 交互式 REPL 或 JSON 断点调试器 |
| `profile <file>` | 采集逐指令热点与 opcode 统计 |
| `schematic <action>` | 对 `.msch` 执行 `export`、`edit`、`inspect`、`validate`、`preview` |
| `inspect <file>` | 检查 `.msch` 蓝图或 `.msav` 存档 |
| `map <action>` | 对 `.msav` 存档执行 `inspect` 或 `edit` |
| `batch <file\|->` | 公开的结构化 JSON/YAML 批处理入口 |

完整参数、多程序布局 Schema、Mindustry 硬件限制、`links`/`getlink` 规则、交互调试命令与退出码说明请见双语文档：[docs/CLI.md](docs/CLI.md)。

### 许可证

本项目采用 GNU General Public License v3.0 开源协议，详见 [LICENSE](LICENSE) 与 [NOTICE.md](NOTICE.md)。

---

## English

Command-line toolchain for **Mindustry Logic (MLOG)** powered by [LogicSugar](https://github.com/DeterMination-Wind/LogicSugar) and your local `Mindustry.jar`.

MlogCli runs each compilation, vanilla verification, headless simulation, debugging, profiling, and schematic/map operation in an isolated worker JVM so LogicSugar's parser extensions never leak into vanilla Mindustry verification.

### Features

- **Compile & Check**: Compile TypeScript (`.ts`), Python (`.py`), C++ (`.cpp`), LogicSugar (`.sugar`), or native `.mlog` into vanilla-verified MLOG, with `editable` (carrier-verified source recovery) or `compact` output.
- **Vanilla Verification**: Verify instruction counts, labels, assembly completeness, link constraints, and compressed storage limits in a clean vanilla Mindustry JVM.
- **Decompile**: Roundtrip-verified decompilation from `.mlog` back to TypeScript, Python, C++, or Sugar.
- **Headless Simulation, Debugging & Profiling**: Deterministic tick-by-tick simulation of processors (including `world-processor`, `world-cell`, and `makemarker`/`setmarker` marker event recording), memory cells/banks, messages, units, and `.msav` snapshots; interactive or JSON breakpoint debugging; per-instruction hotspot & opcode profiling.
- **Multi-Program Schematics & Budget Summary**: Declare `programs:` directly in `layout.yaml`, or pass repeatable `--code name=file`, `--programs <yaml/json>`, or `--programs-dir <dir>`; `export` and `validate` automatically emit a `summary` budget report (instructions, code bytes, compressed bytes, link counts, static memory out-of-bounds checks, marker contention/limits, and static `wait` timing) alongside actionable diagnostics with `tile`, `field`, and `hint`.
- **Public Batch API & Subcommand Help**: Stable `mlog batch <request.json|yaml|->` entrypoint for structured automation, plus dedicated subcommand help (e.g., `mlog schematic export --help`).
- **Symbol Catalog**: Query Mindustry & LogicSugar functions, namespaces, sensors, blocks, items, liquids, and units (including Data Patches via `--patch`).

### Requirements

- **Java 17+**
- A local **Mindustry** desktop JAR (`Mindustry.jar`, baseline verified against `v160.1`)
- **Python 3** (only needed to run the integration test suite)

### Build & Test

```bash
# Build distribution (build/app and build/distributions/MlogCli-0.2.0.zip)
./gradlew assemble -PmindustryJar=/path/to/Mindustry.jar

# Run end-to-end acceptance tests against your Mindustry.jar
./gradlew check -PmindustryJar=/path/to/Mindustry.jar
```

On Windows, use `gradlew.bat` and `build\app\bin\mlog.cmd` (UTF-8 console encoding is enabled automatically).

### Quick Start

```bash
# 1. Configure your Mindustry.jar (or set MINDUSTRY_JAR)
./build/app/bin/mlog config --game-jar /path/to/Mindustry.jar

# 2. View dedicated subcommand help and schemas
./build/app/bin/mlog schematic export --help

# 3. Compile TypeScript to verified MLOG (or pipe stdin with - and --lang)
./build/app/bin/mlog compile examples/counter.ts -o counter.mlog
cat examples/counter.ts | ./build/app/bin/mlog compile - --lang ts

# 4. Run headless simulation (including world-processor, world-cell & markers)
./build/app/bin/mlog simulate examples/counter.ts --sim examples/scene.yaml --json
./build/app/bin/mlog simulate examples/multi_program/render0.mlog --sim examples/multi_program/scene.yaml --target world --json

# 5. Export a multi-program schematic (with budget summary) and render an annotated PNG preview
./build/app/bin/mlog schematic export --layout examples/multi_program/layout.yaml -o multi.msch --json
./build/app/bin/mlog schematic preview multi.msch --annotated -o preview.png

# 6. Debug interactively, with JSON breakpoints, or profile hotspots
./build/app/bin/mlog debug counter.mlog --sim examples/scene.yaml
./build/app/bin/mlog debug counter.mlog --sim examples/scene.yaml --break 0 --json
./build/app/bin/mlog profile counter.mlog --sim examples/scene.yaml --json

# 7. Inspect or patch a .msav map processor
./build/app/bin/mlog map inspect save.msav --json
./build/app/bin/mlog map edit save.msav --processor 10,12 --code examples/counter.ts -o patched.msav

# 8. Run structured automation via the public batch API
./build/app/bin/mlog batch request.json --json
```

### Commands

| Command | Description |
| --- | --- |
| `config` | Locate, probe, and save the Mindustry game JAR |
| `probe` | Verify the configured Mindustry JAR loads cleanly |
| `symbols [query]` | Query functions, constants, sensors, and content |
| `check <file>` | Compile and verify without writing output files |
| `compile <file>` | Compile TS/Python/C++/Sugar/MLOG to verified MLOG |
| `verify <file>` | Verify native `.mlog` in a clean vanilla JVM |
| `decompile <file>` | Decompile `.mlog` to TS/Python/C++/Sugar with roundtrip check |
| `simulate <file>` | Run deterministic headless simulation (with `world-cell` & markers) |
| `debug <file>` | Interactive REPL or JSON breakpoint debugger |
| `profile <file>` | Collect per-instruction hotspot and opcode profiles |
| `schematic <action>` | `export`, `edit`, `inspect`, `validate`, or `preview` `.msch` files |
| `inspect <file>` | Inspect a `.msch` schematic or `.msav` map |
| `map <action>` | `inspect` or `edit` processor code inside a `.msav` file |
| `batch <file\|->` | Public structured JSON/YAML batch execution entrypoint |

For the full options reference, multi-program layout schema, Mindustry hardware limits, `links`/`getlink` rules, interactive debugger commands, and exit codes, see the bilingual guide: [docs/CLI.md](docs/CLI.md).

### License

Licensed under the GNU General Public License v3.0 — see [LICENSE](LICENSE) and [NOTICE.md](NOTICE.md).
