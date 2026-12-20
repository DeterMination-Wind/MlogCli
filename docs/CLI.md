# MlogCli CLI & Configuration Reference / 命令行与配置参考

[简体中文](#简体中文) | [English](#english)

---

## 简体中文

### 1. 子命令帮助与选项参考

所有命令及子命令均支持独立帮助输出：

```bash
mlog schematic --help
mlog schematic export --help
mlog schematic validate --help
mlog simulate --help
mlog batch --help
```

| 分组 | 选项 | 说明 |
| --- | --- | --- |
| 全局 | `-j`, `--json` | 输出结构化 JSON（标准输出） |
| 全局 | `--game-jar <path>` | 指定 `Mindustry.jar` 路径（优先级高于 `MINDUSTRY_JAR` 与用户配置） |
| 全局 | `--project <yaml>` | 从 YAML 项目文件加载默认配置 |
| 全局 | `--patch <path>` | 加载 Mindustry Data Patch（`.hjson`/`.json`/目录/`.zip`） |
| 全局 | `--verbose` | 发生未预期错误时输出完整堆栈 |
| 全局 | `-h`/`--help`, `-v`/`--version` | 显示全局或子命令帮助、版本号 |
| 游戏配置 | `--list`, `--rescan` | 列出或重新扫描本机 Mindustry JAR |
| 游戏配置 | `--declare vanilla\|custom\|unsure` | 声明未知客户端的兼容性 |
| 游戏配置 | `--experimental`, `--non-interactive` | 允许实验性版本 / 禁用交互提示 |
| 编译与符号 | `-l`, `--lang ts\|python\|cpp\|sugar\|mlog` | 指定源码语言（默认按文件扩展名推断；`-` 标准输入默认 `ts`） |
| 编译与符号 | `-t`, `--target processor\|world` | 目标处理器类型（默认 `processor`；`world-processor` 蓝图会自动按 `world` 校验） |
| 编译与符号 | `-m`, `--mode editable\|compact` | 编译模式：`editable` 保留可逆载体，`compact` 移除载体 |
| 编译与符号 | `--to <lang>` | `decompile` 目标语言（`ts`/`python`/`cpp`/`sugar`/`mlog`） |
| 编译与符号 | `--library <file>`, `--links <yaml>` | 加载 Sugar 函数库或链接声明 |
| 编译与符号 | `--auto-parallel` / `--no-auto-parallel` | 开启或关闭自动数据并行 |
| 编译与符号 | `--query <text>`, `--category <cat>` | `symbols` 查询词与分类过滤 |
| 编译与符号 | `-o`, `--output <path>` | 输出文件路径或目录 |
| 模拟与调试 | `--sim`/`--scene`/`--fixture <yaml>` | 加载模拟场景配置（支持 `world-cell`、`memory-cell`、`memory-bank`、`message` 等） |
| 模拟与调试 | `--ticks`/`--max-ticks <n>` | 最大模拟 tick 数（默认 `simulate` 60、`profile` 120） |
| 模拟与调试 | `--steps`/`--max-steps <n>` | 最大执行指令步数 |
| 模拟与调试 | `--cycles <n>`, `--ipt <n>`, `--seed <n>` | 目标循环次数、每 tick 指令数、随机种子 |
| 模拟与调试 | `--trace`, `--trace-limit <n>` | 记录执行轨迹及条数上限 |
| 模拟与调试 | `--marker-limit <n>` | `makemarker`/`setmarker` 事件记录条数上限（默认 5000） |
| 模拟与调试 | `-b`, `--break <pc\|proc:pc>` | 设置断点（可重复传入） |
| 蓝图与存档 | `--layout <yaml>`, `--hardware <yaml>` | 蓝图布局文件与处理器数量限制配置 |
| 蓝图与存档 | `--code <[name=]file\|->` | 注入/替换的源码文件；可重复传入 `name=file` 提供多个命名程序（支持自动编译与 `-`） |
| 蓝图与存档 | `--programs <yaml\|json>` | 从 YAML/JSON 映射表加载多程序（`name: path/or/inline_code`） |
| 蓝图与存档 | `--programs-dir <dir>` | 扫描目录下所有程序文件，以文件名（去扩展名）作为程序名 |
| 蓝图与存档 | `--processor <x,y>` | `schematic edit` / `map edit` 的目标处理器坐标 |
| 蓝图与存档 | `--input <file\|base64>`, `--base64` | 指定输入或输出 Base64 蓝图串 |
| 蓝图与存档 | `--copy`, `--clipboard` | 写入或读取系统剪贴板（需要图形桌面环境） |
| 蓝图与存档 | `--annotated`, `--terrain` | `preview` 绘制坐标/连线/图例；`map inspect` 包含地形游程 |

源码参数（`<file>` 与 `--code`）均支持 `-` 从标准输入读取；若输入不是 TypeScript，请同时传入 `--lang`。

### 2. 多程序蓝图、`links` 顺序与 `getlink` 规则

#### 程序来源优先级（从低到高）

1. `layout.yaml` 顶层的 `programs:` 映射（相对路径相对于 `layout.yaml` 所在目录解析，亦支持直接内联多行源码）
2. `--programs-dir <dir>`（按文件名去扩展名注册）
3. `--programs <yaml|json>`
4. 可重复传入的 `--code name=file`（不带 `name=` 时默认注册为 `main`）

处理器 tile 上 `program: <name>` 会查找上述程序表；若省略 `program:` 且 tile 的 `id` 恰好存在于程序表中，也会自动匹配；内联 `code:` 可直接写在 tile 上。

#### `links` 顺序与 `getlink` 索引

- Mindustry 的 `getlink var i` 按处理器 `links` 列表的 **0-based 声明顺序** 返回对应建筑（`0` 是第 1 个链接，`1` 是第 2 个链接，依此类推）。
- `layout.yaml` 的 tile `links:` 同时支持两种写法，均严格保留声明顺序：
  - **有序列表**：`links: [{ target: cell1, name: cell1 }, { target: message1, name: message1 }]`（或简写 `links: [cell1, message1]`）
  - **有序映射**：`links: { cell1: cell1, message1: message1 }`（亦可用坐标 `[x, y]` 作为 target）
- **链接命名规范**：链接名必须以 Mindustry 对目标方块的规范前缀开头，例如 `cell1`/`cell2`（`memory-cell` / `world-cell`）、`bank1`（`memory-bank`）、`message1`（`message` / `world-message`）、`processor1`。命名不符时，MlogCli 会返回 `schematic.link.name` 错误，并明确给出 `tile`、`field` 与合法前缀建议。

#### 多程序完整示例（`examples/multi_program/`）

```yaml
name: MultiProgramWorldDemo
programs:
  writer0: writer0.mlog
  render0: render0.mlog
tiles:
  - id: cell1
    block: world-cell
    x: 1
    y: 0
  - id: message1
    block: message
    x: 2
    y: 0
  - id: writer
    block: world-processor
    x: 0
    y: 0
    program: writer0
    links:
      - target: cell1
        name: cell1
  - id: render
    block: world-processor
    x: 0
    y: 1
    program: render0
    links:
      - target: cell1
        name: cell1
      - target: message1
        name: message1
```

导出并查看 `summary` 预算报告：

```bash
mlog schematic export --layout examples/multi_program/layout.yaml -o multi.msch --json
mlog schematic validate multi.msch --json
```

### 3. Mindustry 常用硬件限制与预算报告（`summary`）

| 限制项 | Mindustry 原版上限 | 说明 |
| --- | --- | --- |
| 单处理器指令数 | `1000` 条 | 超出会被原版汇编器拒绝 |
| 单处理器源码字节数 | `102,400` B（100 KiB） | UTF-8 源码上限 |
| 单处理器压缩配置体积 | `16,000` B | 代码 + 链接 zlib 压缩后上限 |
| 单处理器链接数 | `6,000` 个 | 受 `LogicBlock.maxLinks` 限制 |
| 链接距离 | `micro`: 10 / `logic`: 22 / `hyper`: 42 / `world`: 无限 | 普通处理器不可链接 `world-*` 特权方块 |
| 内存容量（double 槽位） | `memory-cell`: 64 / `memory-bank`: 512 / `world-cell`: 512 | `summary.memoryOutOfBounds` 静态检查越界读写 |
| 全局 Marker 数量 | `20,000` 个 | `summary.markers` 检查多处理器争用同一 ID 与总数上限 |

`schematic export` 与 `schematic validate` 会在 JSON 中输出 `summary`，包含：
- `processorCount`、`totalInstructions`、`totalCodeBytes`、`totalCompressedBytes`、`maxCompressedBytes`、`totalLinks`、`maxLinks`
- `processors[]`：每个处理器的指令数、字节数、压缩体积、链接数、静态 `staticWaitSec` 与估算周期 `estimatedCycleSec`
- `memoryOutOfBounds[]`：静态常量下标的 `read`/`write` 越界告警
- `markers`：`makeMarkerOps`、`setMarkerOps`、`uniqueStaticIds`、`limit`、`exceedsLimit`、`conflicts`（多个处理器写入同一静态 Marker ID）
- `timing`：`maxStaticWaitSec`、`hasDynamicWait`

### 4. 无头模拟 `world-processor` / `world-cell` 与 Marker 观测

在 `scene.yaml` 中可直接使用 `world-cell`（512 个 double 槽位），配合 `--target world` 运行世界处理器模拟：

```bash
mlog simulate examples/multi_program/render0.mlog \
  --sim examples/multi_program/scene.yaml \
  --target world --json
```

输出 JSON 中新增：
- `markers`：模拟结束时 `Vars.state.markers` 中所有被触及 Marker 的最终快照（含 `type`、`x`、`y`、`radius`、`rotation`、`stroke`、`fill`、`outline`、`sides`、`color`、`text`、`fontSize`）
- `markerEvents`：按执行顺序记录每次 `makemarker` 与 `setmarker` 的 `tick`、`processor`、`pc`、`op`/`control`、`id`、`p1/p2/p3`（颜色操作额外附带十六进制 `color` 如 `#ff5500ff`）

### 5. 公开批处理接口（`mlog batch`）

无需反编译或手拼 `Mindustry.jar` classpath，直接通过受支持的 `mlog batch <request.json|yaml|->` 执行单次或批量任务：

```json
{
  "command": "schematic",
  "action": "export",
  "layout": "examples/multi_program/layout.yaml",
  "programs": {
    "writer0": "examples/multi_program/writer0.mlog",
    "render0": "examples/multi_program/render0.mlog"
  },
  "output": "out.msch",
  "base64": true
}
```

亦支持 `{ "tasks": [ { ... }, { ... } ] }` 一次运行多个任务（支持 `schematic`、`simulate`、`verify`、`compile`、`check`、`map`）。

### 6. 交互式调试器命令（`mlog debug`）

不传 `--json` 时进入交互式 REPL：

- `step [n]` / `s [n]`：单步执行 `n` 条指令（默认 1）
- `tick [n]` / `t [n]`：推进 `n` 个完整 tick（默认 1）
- `continue` / `c`：持续运行直至命中断点、全部停止或达到步数/tick 上限
- `break <pc|proc:pc>` / `b`：添加断点（不带参数则列出当前断点）
- `clear [pc|proc:pc]` / `d`：清除指定或全部断点
- `vars [proc]` / `v`：查看处理器变量
- `print <var> [proc]` / `p`：打印单个变量值
- `list [proc]` / `l`：显示当前 PC 附近的指令
- `state` / `mem` / `msg`：输出当前消息、内存、单位与建筑快照
- `proc [id]` / `select [id]`：查看或切换当前调试的处理器
- `help` / `?`：显示命令帮助
- `quit` / `q`：退出调试器

### 7. 退出码与结构化诊断

| 退出码 | 含义 |
| --- | --- |
| `0` | 执行成功（`ok: true`） |
| `1` | 编译、校验、符号查询或业务规则失败 |
| `2` | 命令行参数、配置、游戏 JAR 选择或 I/O 错误 |
| `3` | 未预期的内部或运行时异常 |

诊断对象包含 `code`、`stage`、`severity`、`message`，并在适用时附带 `tile`、`field`、`program` 与 `hint` 修复建议。

---

## English

### 1. Subcommand Help & Options Reference

Every command and subcommand provides dedicated help output:

```bash
mlog schematic --help
mlog schematic export --help
mlog schematic validate --help
mlog simulate --help
mlog batch --help
```

| Group | Options | Description |
| --- | --- | --- |
| Global | `-j`, `--json` | Emit structured JSON to stdout |
| Global | `--game-jar <path>` | Path to `Mindustry.jar` (overrides `MINDUSTRY_JAR` and saved config) |
| Global | `--project <yaml>` | Load defaults from a YAML project file |
| Global | `--patch <path>` | Apply a Mindustry Data Patch (`.hjson`/`.json`/dir/`.zip`) |
| Global | `--verbose` | Print full stack traces on unexpected errors |
| Global | `-h`/`--help`, `-v`/`--version` | Show global or subcommand help, or version |
| Game Config | `--list`, `--rescan` | List or rescan local Mindustry JAR candidates |
| Game Config | `--declare vanilla\|custom\|unsure` | Declare compatibility for an unrecognized client JAR |
| Game Config | `--experimental`, `--non-interactive` | Allow experimental builds / disable interactive prompts |
| Compiler / Symbols | `-l`, `--lang ts\|python\|cpp\|sugar\|mlog` | Source language (auto-detected from extension; `-` defaults to `ts`) |
| Compiler / Symbols | `-t`, `--target processor\|world` | Processor target (default: `processor`; `world-processor` schematic tiles auto-verify as `world`) |
| Compiler / Symbols | `-m`, `--mode editable\|compact` | Output mode: `editable` preserves reversible carrier, `compact` strips it |
| Compiler / Symbols | `--to <lang>` | Target language for `decompile` (`ts`/`python`/`cpp`/`sugar`/`mlog`) |
| Compiler / Symbols | `--library <file>`, `--links <yaml>` | Load a Sugar function library or link declarations |
| Compiler / Symbols | `--auto-parallel` / `--no-auto-parallel` | Enable or disable automatic data parallelism |
| Compiler / Symbols | `--query <text>`, `--category <cat>` | Symbol search query and category filter |
| Compiler / Symbols | `-o`, `--output <path>` | Output file path or directory |
| Simulation / Debug | `--sim`/`--scene`/`--fixture <yaml>` | Load a simulation scene YAML (supports `world-cell`, `memory-cell`, `memory-bank`, `message`, etc.) |
| Simulation / Debug | `--ticks`/`--max-ticks <n>` | Maximum ticks (`simulate` default 60, `profile` default 120) |
| Simulation / Debug | `--steps`/`--max-steps <n>` | Maximum executed instruction steps |
| Simulation / Debug | `--cycles <n>`, `--ipt <n>`, `--seed <n>` | Target cycles, instructions per tick, deterministic RNG seed |
| Simulation / Debug | `--trace`, `--trace-limit <n>` | Record execution trace and cap trace length |
| Simulation / Debug | `--marker-limit <n>` | Maximum recorded `makemarker`/`setmarker` events (default: 5000) |
| Simulation / Debug | `-b`, `--break <pc\|proc:pc>` | Add breakpoint (repeatable) |
| Schematics / Maps | `--layout <yaml>`, `--hardware <yaml>` | Schematic layout and hardware processor limit configs |
| Schematics / Maps | `--code <[name=]file\|->` | Program source to compile/inject; repeatable as `name=file` for multi-program layouts (supports `-`) |
| Schematics / Maps | `--programs <yaml\|json>` | Load named programs from a YAML/JSON map (`name: path/or/inline_code`) |
| Schematics / Maps | `--programs-dir <dir>` | Scan a directory and register each file by its stem name |
| Schematics / Maps | `--processor <x,y>` | Target processor coordinates for `schematic edit` / `map edit` |
| Schematics / Maps | `--input <file\|base64>`, `--base64` | Input path/Base64 or emit Base64 schematic string |
| Schematics / Maps | `--copy`, `--clipboard` | Copy to or read from system clipboard (requires desktop session) |
| Schematics / Maps | `--annotated`, `--terrain` | Draw axes/links/legend in `preview`; include terrain runs in `map inspect` |

Both positional `<file>` and `--code` accept `-` to read from `stdin` (pass `--lang` when piping non-TypeScript code).

### 2. Multi-Program Schematics, `links` Order & `getlink`

#### Program Resolution Precedence (lowest to highest)

1. Top-level `programs:` in `layout.yaml` (relative paths resolve against `layout.yaml`'s directory; inline multiline code is also supported)
2. `--programs-dir <dir>` (registers each file by filename stem)
3. `--programs <yaml|json>`
4. Repeatable `--code name=file` (without `name=`, defaults to `main`)

A processor tile's `program: <name>` looks up the compiled program table above (or auto-matches by tile `id` if `program:` is omitted and `id` exists in the table). Inline `code:` can also be placed directly on a tile.

#### `links` Ordering & `getlink` Indices

- Mindustry's `getlink var i` indexes linked buildings in **0-based declaration order** (`0` = first link, `1` = second link, etc.).
- Tile `links:` accepts both ordered forms:
  - **List**: `links: [{ target: cell1, name: cell1 }, { target: message1, name: message1 }]` (or shorthand `links: [cell1, message1]`)
  - **Mapping**: `links: { cell1: cell1, message1: message1 }` (targets may also be `[x, y]` coordinates)
- **Link Naming Rules**: Explicit link names must start with Mindustry's canonical prefix for the target block (`cell1`/`cell2` for `memory-cell`/`world-cell`, `bank1` for `memory-bank`, `message1` for `message`/`world-message`, etc.). Invalid names return a structured `schematic.link.name` error with `tile`, `field`, and a suggested prefix.

#### Official Multi-Program Example (`examples/multi_program/`)

```bash
mlog schematic export --layout examples/multi_program/layout.yaml -o multi.msch --json
mlog schematic validate multi.msch --json
```

### 3. Mindustry Limits & Blueprint Budget Summary (`summary`)

| Limit | Vanilla Cap | Notes |
| --- | --- | --- |
| Instructions per processor | `1,000` | Enforced by vanilla `LAssembler` |
| Raw code size | `102,400` B (100 KiB) | UTF-8 text limit |
| Compressed processor config | `16,000` B | Code + links after zlib compression |
| Links per processor | `6,000` | Enforced by `LogicBlock.maxLinks` |
| Link range | `micro`: 10 / `logic`: 22 / `hyper`: 42 / `world`: unlimited | Non-world processors cannot link `world-*` blocks |
| Memory slots (doubles) | `memory-cell`: 64 / `memory-bank`: 512 / `world-cell`: 512 | Static index bounds checked in `summary.memoryOutOfBounds` |
| Global markers | `20,000` | Contention & total checked in `summary.markers` |

`schematic export` and `schematic validate` emit a `summary` object containing total and per-processor instruction counts, code bytes, compressed bytes, link counts, `memoryOutOfBounds`, `markers` (including cross-processor ID `conflicts`), and `timing` (static `wait` and cycle estimates).

### 4. Headless `world-processor`, `world-cell` & Marker Simulation

Use `world-cell` directly in `scene.yaml` with `--target world`:

```bash
mlog simulate examples/multi_program/render0.mlog \
  --sim examples/multi_program/scene.yaml \
  --target world --json
```

JSON output includes:
- `markers`: final snapshot of all touched markers in `Vars.state.markers` (`type`, `x`, `y`, `radius`, `rotation`, `stroke`, `fill`, `outline`, `sides`, `color`, `text`, `fontSize`)
- `markerEvents`: ordered execution log of `makemarker` and `setmarker` instructions with `tick`, `processor`, `pc`, `op`/`control`, `id`, `p1/p2/p3`, and decoded hex `color` (e.g. `#ff5500ff`) for color controls

### 5. Public Batch API (`mlog batch`)

Run structured single or multi-task requests without invoking internal worker classes or hand-crafting classpaths:

```bash
mlog batch request.json --json
cat request.yaml | mlog batch - --json
```

Supports single request objects (`{ "command": "schematic", "action": "export", ... }`) or `{ "tasks": [ ... ] }` for `schematic`, `simulate`, `verify`, `compile`, `check`, and `map`.

### 6. Interactive Debugger Commands (`mlog debug`)

Run `mlog debug` without `--json` to open the interactive REPL:

- `step [n]` / `s [n]`: Execute `n` instructions on the active processor (default 1)
- `tick [n]` / `t [n]`: Advance `n` full world ticks (default 1)
- `continue` / `c`: Run until breakpoint, all processors stop, or tick/step limit
- `break <pc|proc:pc>` / `b`: Add breakpoint (or list breakpoints with no args)
- `clear [pc|proc:pc]` / `d`: Remove one or all breakpoints
- `vars [proc]` / `v`: List processor variables
- `print <var> [proc]` / `p`: Print a single variable
- `list [proc]` / `l`: Show instructions around the current PC
- `state` / `mem` / `msg`: Dump messages, memory, units, and buildings snapshot
- `proc [id]` / `select [id]`: List or switch the active processor
- `help` / `?`: Print debugger command summary
- `quit` / `q`: Exit debugger

### 7. Exit Codes & Actionable Diagnostics

| Code | Meaning |
| --- | --- |
| `0` | Success (`ok: true`) |
| `1` | Compilation, verification, symbol lookup, or rule failure |
| `2` | CLI argument, configuration, game JAR selection, or I/O error |
| `3` | Unexpected internal or runtime error |

Diagnostics include `code`, `stage`, `severity`, `message`, and when applicable `tile`, `field`, `program`, and an actionable `hint`.
