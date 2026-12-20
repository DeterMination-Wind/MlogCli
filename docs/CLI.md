# MlogCli CLI & Configuration Reference / 命令行与配置参考

[简体中文](#简体中文) | [English](#english)

---

## 简体中文

### 1. 选项参考

| 分组 | 选项 | 说明 |
| --- | --- | --- |
| 全局 | `-j`, `--json` | 输出结构化 JSON（标准输出） |
| 全局 | `--game-jar <path>` | 指定 `Mindustry.jar` 路径（优先级高于 `MINDUSTRY_JAR` 与用户配置） |
| 全局 | `--project <yaml>` | 从 YAML 项目文件加载默认配置 |
| 全局 | `--patch <path>` | 加载 Mindustry Data Patch（`.hjson`/`.json`/目录/`.zip`） |
| 全局 | `--verbose` | 发生未预期错误时输出完整堆栈 |
| 全局 | `-h`/`--help`, `-v`/`--version` | 显示帮助或版本号 |
| 游戏配置 | `--list`, `--rescan` | 列出或重新扫描本机 Mindustry JAR |
| 游戏配置 | `--declare vanilla\|custom\|unsure` | 声明未知客户端的兼容性 |
| 游戏配置 | `--experimental`, `--non-interactive` | 允许实验性版本 / 禁用交互提示 |
| 编译与符号 | `-l`, `--lang ts\|python\|cpp\|sugar\|mlog` | 指定源码语言（默认按文件扩展名推断；`-` 标准输入默认 `ts`） |
| 编译与符号 | `-t`, `--target processor\|world` | 目标处理器类型（默认 `processor`） |
| 编译与符号 | `-m`, `--mode editable\|compact` | 编译模式：`editable` 保留可逆载体，`compact` 移除载体 |
| 编译与符号 | `--to <lang>` | `decompile` 目标语言（`ts`/`python`/`cpp`/`sugar`/`mlog`） |
| 编译与符号 | `--library <file>`, `--links <yaml>` | 加载 Sugar 函数库或链接声明 |
| 编译与符号 | `--auto-parallel` / `--no-auto-parallel` | 开启或关闭自动数据并行 |
| 编译与符号 | `--query <text>`, `--category <cat>` | `symbols` 查询词与分类过滤 |
| 编译与符号 | `-o`, `--output <path>` | 输出文件路径或目录 |
| 模拟与调试 | `--sim`/`--scene`/`--fixture <yaml>` | 加载模拟场景配置 |
| 模拟与调试 | `--ticks`/`--max-ticks <n>` | 最大模拟 tick 数（默认 `simulate` 60、`profile` 120） |
| 模拟与调试 | `--steps`/`--max-steps <n>` | 最大执行指令步数 |
| 模拟与调试 | `--cycles <n>`, `--ipt <n>`, `--seed <n>` | 目标循环次数、每 tick 指令数、随机种子 |
| 模拟与调试 | `--trace`, `--trace-limit <n>` | 记录执行轨迹及条数上限 |
| 模拟与调试 | `-b`, `--break <pc\|proc:pc>` | 设置断点（可重复传入） |
| 蓝图与存档 | `--layout <yaml>`, `--hardware <yaml>` | 蓝图布局文件与处理器数量限制配置 |
| 蓝图与存档 | `--code <file\|->`, `--processor <x,y>` | 注入/替换的源码文件（支持自动编译与 `-`）及目标处理器坐标 |
| 蓝图与存档 | `--input <file\|base64>`, `--base64` | 指定输入或输出 Base64 蓝图串 |
| 蓝图与存档 | `--copy`, `--clipboard` | 写入或读取系统剪贴板（需要图形桌面环境） |
| 蓝图与存档 | `--annotated`, `--terrain` | `preview` 绘制坐标/连线/图例；`map inspect` 包含地形游程 |

源码参数（`<file>` 与 `--code`）均支持 `-` 从标准输入读取；若输入不是 TypeScript，请同时传入 `--lang`。

### 2. 交互式调试器命令（`mlog debug`）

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

### 3. YAML 配置格式

#### 项目配置（`--project mlog.yaml`）

```yaml
gameJar: /path/to/Mindustry.jar   # 可选
source: examples/counter.ts
language: ts
target: processor                 # processor | world
mode: editable                    # editable | compact
autoParallel: true
links:
  message1: message
  cell1: memory-cell
simulation:
  ticks: 60
  seed: 0
```

#### 模拟场景（`--sim scene.yaml`）

```yaml
ticks: 60
seed: 0
width: 96
height: 96
links:
  message1: message
  cell1: memory-cell
memory:
  cell1: [10, 20, 30]
units:
  - name: scout
    type: mono
    x: 10
    y: 10
    flag: 1
```

#### 蓝图布局（`--layout layout.yaml`）

```yaml
name: HyperCryo
description: 带虚拟冷冻液路由校验的蓝图示例
maxWidth: 16
maxHeight: 16
tiles:
  - id: main
    block: hyper-processor
    x: 2
    y: 1
    program: main
virtual:
  - block: conduit
    x: 0
    y: 1
    rotation: 0
    inlet: true
```

### 4. 退出码

| 退出码 | 含义 |
| --- | --- |
| `0` | 执行成功（`ok: true`） |
| `1` | 编译、校验、符号查询或业务规则失败 |
| `2` | 命令行参数、配置、游戏 JAR 选择或 I/O 错误 |
| `3` | 未预期的内部或运行时异常 |

---

## English

### 1. Options Reference

| Group | Options | Description |
| --- | --- | --- |
| Global | `-j`, `--json` | Emit structured JSON to stdout |
| Global | `--game-jar <path>` | Path to `Mindustry.jar` (overrides `MINDUSTRY_JAR` and saved config) |
| Global | `--project <yaml>` | Load defaults from a YAML project file |
| Global | `--patch <path>` | Apply a Mindustry Data Patch (`.hjson`/`.json`/dir/`.zip`) |
| Global | `--verbose` | Print full stack traces on unexpected errors |
| Global | `-h`/`--help`, `-v`/`--version` | Show help or version |
| Game Config | `--list`, `--rescan` | List or rescan local Mindustry JAR candidates |
| Game Config | `--declare vanilla\|custom\|unsure` | Declare compatibility for an unrecognized client JAR |
| Game Config | `--experimental`, `--non-interactive` | Allow experimental builds / disable interactive prompts |
| Compiler / Symbols | `-l`, `--lang ts\|python\|cpp\|sugar\|mlog` | Source language (auto-detected from extension; `-` defaults to `ts`) |
| Compiler / Symbols | `-t`, `--target processor\|world` | Processor target (default: `processor`) |
| Compiler / Symbols | `-m`, `--mode editable\|compact` | Output mode: `editable` preserves reversible carrier, `compact` strips it |
| Compiler / Symbols | `--to <lang>` | Target language for `decompile` (`ts`/`python`/`cpp`/`sugar`/`mlog`) |
| Compiler / Symbols | `--library <file>`, `--links <yaml>` | Load a Sugar function library or link declarations |
| Compiler / Symbols | `--auto-parallel` / `--no-auto-parallel` | Enable or disable automatic data parallelism |
| Compiler / Symbols | `--query <text>`, `--category <cat>` | Symbol search query and category filter |
| Compiler / Symbols | `-o`, `--output <path>` | Output file path or directory |
| Simulation / Debug | `--sim`/`--scene`/`--fixture <yaml>` | Load a simulation scene YAML |
| Simulation / Debug | `--ticks`/`--max-ticks <n>` | Maximum ticks (`simulate` default 60, `profile` default 120) |
| Simulation / Debug | `--steps`/`--max-steps <n>` | Maximum executed instruction steps |
| Simulation / Debug | `--cycles <n>`, `--ipt <n>`, `--seed <n>` | Target cycles, instructions per tick, deterministic RNG seed |
| Simulation / Debug | `--trace`, `--trace-limit <n>` | Record execution trace and cap trace length |
| Simulation / Debug | `-b`, `--break <pc\|proc:pc>` | Add breakpoint (repeatable) |
| Schematics / Maps | `--layout <yaml>`, `--hardware <yaml>` | Schematic layout and hardware processor limit configs |
| Schematics / Maps | `--code <file\|->`, `--processor <x,y>` | Program source to compile/inject (supports `-`) and target processor coordinates |
| Schematics / Maps | `--input <file\|base64>`, `--base64` | Input path/Base64 or emit Base64 schematic string |
| Schematics / Maps | `--copy`, `--clipboard` | Copy to or read from system clipboard (requires desktop session) |
| Schematics / Maps | `--annotated`, `--terrain` | Draw axes/links/legend in `preview`; include terrain runs in `map inspect` |

Both positional `<file>` and `--code` accept `-` to read from `stdin` (pass `--lang` when piping non-TypeScript code).

### 2. Interactive Debugger Commands (`mlog debug`)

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

### 3. YAML Schemas

#### Project File (`--project mlog.yaml`)

```yaml
gameJar: /path/to/Mindustry.jar   # optional
source: examples/counter.ts
language: ts
target: processor                 # processor | world
mode: editable                    # editable | compact
autoParallel: true
links:
  message1: message
  cell1: memory-cell
simulation:
  ticks: 60
  seed: 0
```

#### Simulation Scene (`--sim scene.yaml`)

```yaml
ticks: 60
seed: 0
width: 96
height: 96
links:
  message1: message
  cell1: memory-cell
memory:
  cell1: [10, 20, 30]
units:
  - name: scout
    type: mono
    x: 10
    y: 10
    flag: 1
```

#### Schematic Layout (`--layout layout.yaml`)

```yaml
name: HyperCryo
description: Schematic with virtual cryofluid routing witness
maxWidth: 16
maxHeight: 16
tiles:
  - id: main
    block: hyper-processor
    x: 2
    y: 1
    program: main
virtual:
  - block: conduit
    x: 0
    y: 1
    rotation: 0
    inlet: true
```

### 4. Exit Codes

| Code | Meaning |
| --- | --- |
| `0` | Success (`ok: true`) |
| `1` | Compilation, verification, symbol lookup, or validation failure |
| `2` | CLI option, configuration, game JAR selection, or I/O error |
| `3` | Unexpected internal or runtime error |
