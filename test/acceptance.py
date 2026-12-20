#!/usr/bin/env python3
"""End-to-end acceptance tests for MlogCli against a real Mindustry JAR."""

import json
import os
import platform
import subprocess
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
BIN = ROOT / "build" / "app" / "bin" / ("mlog.cmd" if platform.system() == "Windows" else "mlog")
GAME_JAR = os.environ.get("MINDUSTRY_JAR", "")


def run_cli(*args, env_extra=None, stdin_text=None, expect_ok=True):
    env = os.environ.copy()
    if GAME_JAR:
        env["MINDUSTRY_JAR"] = GAME_JAR
    if env_extra:
        env.update(env_extra)
    proc = subprocess.run(
        [str(BIN), *args],
        input=stdin_text,
        text=True,
        encoding="utf-8",
        capture_output=True,
        env=env,
        timeout=180,
    )
    if expect_ok and proc.returncode != 0:
        raise AssertionError(
            f"Command failed ({proc.returncode}): {args}\nSTDOUT:\n{proc.stdout}\nSTDERR:\n{proc.stderr}"
        )
    return proc


def run_json(*args, env_extra=None, stdin_text=None, expect_ok=True):
    proc = run_cli(*args, "--json", env_extra=env_extra, stdin_text=stdin_text, expect_ok=expect_ok)
    try:
        data = json.loads(proc.stdout)
    except json.JSONDecodeError as exc:
        raise AssertionError(
            f"Invalid JSON from {args}: {exc}\nSTDOUT:\n{proc.stdout}\nSTDERR:\n{proc.stderr}"
        )
    if expect_ok and not data.get("ok"):
        raise AssertionError(f"Expected ok=true for {args}, got:\n{json.dumps(data, indent=2)}")
    return data, proc


def create_sample_msav(dst: Path):
    """Build a minimal real .msav containing one logic-processor at (4,4) using Mindustry's SaveIO."""
    helper = dst.parent / "MakeMsav.java"
    helper.write_text(
        "import arc.Core;\n"
        "import arc.files.Fi;\n"
        "import arc.mock.*;\n"
        "import arc.util.I18NBundle;\n"
        "import mindustry.Vars;\n"
        "import mindustry.content.Blocks;\n"
        "import mindustry.core.*;\n"
        "import mindustry.game.*;\n"
        "import mindustry.io.SaveIO;\n"
        "import mindustry.net.Net;\n"
        "import mindustry.world.Tile;\n"
        "import mindustry.world.blocks.logic.LogicBlock.LogicBuild;\n"
        "import java.nio.file.*;\n"
        "public class MakeMsav {\n"
        "  public static void main(String[] args) throws Exception {\n"
        "    Vars.headless = true;\n"
        "    Core.bundle = I18NBundle.createEmptyBundle();\n"
        "    Core.app = new MockApplication();\n"
        "    Core.files = new MockFiles();\n"
        "    Core.settings = new MockSettings();\n"
        "    Core.graphics = new MockGraphics();\n"
        "    Path tmp = Files.createTempDirectory(\"msav-gen-\");\n"
        "    Core.settings.setDataDirectory(new Fi(tmp.toFile()));\n"
        "    Vars.platform = new Platform(){};\n"
        "    Vars.net = new Net(null);\n"
        "    Vars.tree = new FileTree();\n"
        "    Vars.init();\n"
        "    Vars.logic = new Logic();\n"
        "    Vars.content.createBaseContent();\n"
        "    Vars.content.init();\n"
        "    Vars.state.rules = new Rules();\n"
        "    Vars.world.beginMapLoad();\n"
        "    Vars.world.resize(16, 16);\n"
        "    Vars.world.tiles.fill();\n"
        "    for (Tile t : Vars.world.tiles) t.setFloor(Blocks.stone.asFloor());\n"
        "    Vars.world.tile(4, 4).setBlock(Blocks.microProcessor, Team.sharded, 0);\n"
        "    Vars.world.endMapLoad();\n"
        "    ((LogicBuild) Vars.world.tile(4, 4).build).updateCode(\"set x 1\\nstop\\n\");\n"
        "    Vars.state.set(GameState.State.playing);\n"
        "    SaveIO.save(new Fi(Path.of(args[0]).toFile()));\n"
        "    System.exit(0);\n"
        "  }\n"
        "}\n",
        encoding="utf-8",
    )
    cp = GAME_JAR
    subprocess.run(["javac", "-cp", cp, str(helper)], check=True, capture_output=True, text=True, encoding="utf-8")
    subprocess.run(
        ["java", "-Djava.awt.headless=true", "-cp", f"{dst.parent}{os.pathsep}{cp}", "MakeMsav", str(dst)],
        check=True,
        capture_output=True,
        text=True,
        encoding="utf-8",
        timeout=120,
    )
    assert dst.is_file() and dst.stat().st_size > 50


def main():
    if not BIN.is_file():
        raise SystemExit(f"Missing built CLI binary: {BIN}. Run ./gradlew installDist first.")
    if not GAME_JAR or not Path(GAME_JAR).is_file():
        raise SystemExit("MINDUSTRY_JAR must point to a valid Mindustry.jar")

    with tempfile.TemporaryDirectory(prefix="mlogcli-test-") as td:
        tmp = Path(td)
        env = {"MLOG_HOME": str(tmp / "home")}

        # 1. version, help & strict CLI option validation
        data, _ = run_json("version", env_extra=env)
        assert data["version"], "version must be non-empty"
        data, _ = run_json("help", env_extra=env)
        assert "compile" in data["commands"] and "simulate" in data["commands"]
        _, proc = run_json("simulate", "dummy.mlog", "--ticks", "notanumber", env_extra=env, expect_ok=False)
        assert proc.returncode == 2
        _, proc = run_json("version", "--trace=yes", env_extra=env, expect_ok=False)
        assert proc.returncode == 2
        print("[PASS] version, help & CLI option validation")

        # 2. config & probe
        data, _ = run_json("config", "--game-jar", GAME_JAR, "--non-interactive", env_extra=env)
        assert data["game"]["path"]
        assert Path(data["config"]).is_file()
        data, _ = run_json("probe", env_extra=env)
        assert data["blocks"] > 100
        print(f"[PASS] config & probe (blocks={data['blocks']})")

        # 3. symbols
        data, _ = run_json("symbols", "print", env_extra=env)
        assert data["match"] == "exact"
        data, _ = run_json("symbols", "@copper", env_extra=env)
        assert data["match"] == "exact" and data["symbol"]["category"] == "item"
        data, proc = run_json("symbols", "nonexistent_symbol_xyz_999", env_extra=env, expect_ok=False)
        assert not data["ok"] and proc.returncode != 0
        print("[PASS] symbols")

        # 4. compile, check, stdin (-), --project (TS editable + compact, Python, C++, policy)
        ts_src = ROOT / "examples" / "counter.ts"
        out_editable = tmp / "counter.editable.mlog"
        data, _ = run_json("compile", str(ts_src), "-o", str(out_editable), env_extra=env)
        assert data["restore"] == "carrier-verified"
        assert out_editable.is_file()
        assert data["verification"]["main"]["complete"] is True

        out_compact = tmp / "counter.compact.mlog"
        data, _ = run_json("compile", str(ts_src), "--mode", "compact", "-o", str(out_compact), env_extra=env)
        assert data["restore"] == "compact"
        assert out_compact.is_file()

        # stdin (-) compile
        data, _ = run_json("compile", "-", "--lang", "ts", stdin_text='print(42);\nprintflush(message1);\n', env_extra=env)
        assert data["verification"]["main"]["complete"] is True

        # --project YAML
        proj_yaml = tmp / "mlog.yaml"
        proj_yaml.write_text(
            f"source: {ts_src}\n"
            "language: ts\n"
            "mode: compact\n",
            encoding="utf-8",
        )
        data, _ = run_json("check", "--project", str(proj_yaml), env_extra=env)
        assert data["mode"] == "compact"

        py_src = tmp / "calc.py"
        py_src.write_text("x = 6 * 7\nprint(x)\nprintflush(message1)\n", encoding="utf-8")
        data, _ = run_json("check", str(py_src), env_extra=env)
        assert data["language"] == "python"

        cpp_src = tmp / "calc.cpp"
        cpp_src.write_text("int x = 3 + 4;\nprint(x);\nprintflush(message1);\n", encoding="utf-8")
        data, _ = run_json("check", str(cpp_src), env_extra=env)
        assert data["language"] == "cpp"

        raw_src = tmp / "bad_raw.ts"
        raw_src.write_text('__raw("end");\n', encoding="utf-8")
        data, proc = run_json("check", str(raw_src), env_extra=env, expect_ok=False)
        assert not data["ok"] and proc.returncode != 0
        assert any(d.get("code") == "cli.passthrough" for d in data.get("diagnostics", []))
        print("[PASS] compile & check (ts/python/cpp/stdin/project/policy)")

        # 5. verify (clean vanilla JVM)
        data, _ = run_json("verify", str(out_compact), env_extra=env)
        assert data["verification"]["main"]["complete"] is True

        bad_mlog = tmp / "bad.mlog"
        bad_mlog.write_text("totally_invalid_opcode 1 2 3\n", encoding="utf-8")
        data, proc = run_json("verify", str(bad_mlog), env_extra=env, expect_ok=False)
        assert not data["ok"] and proc.returncode != 0
        print("[PASS] verify")

        # 6. decompile roundtrip (ts, python, cpp, sugar)
        for lang in ("ts", "python", "cpp", "sugar"):
            out_dec = tmp / f"decompiled.{lang}"
            data, _ = run_json("decompile", str(out_editable), "--to", lang, "-o", str(out_dec), env_extra=env)
            assert data["verified"] is True and out_dec.is_file()
        print("[PASS] decompile roundtrip (ts/python/cpp/sugar)")

        # 7. simulate (mlog, TS auto-compile, multi-processor + units + world target)
        sim_mlog = tmp / "sim_mem.mlog"
        sim_mlog.write_text(
            "set a 0\n"
            "set i 1\n"
            "loop:\n"
            "op add a a i\n"
            "op add i i 1\n"
            "jump loop lessThanEq i 5\n"
            "write a cell1 0\n"
            'print "sum="\n'
            "print a\n"
            "printflush message1\n"
            "stop\n",
            encoding="utf-8",
        )
        sim_cfg = ROOT / "examples" / "scene.yaml"
        data, _ = run_json("simulate", str(sim_mlog), "--sim", str(sim_cfg), "--trace", env_extra=env)
        assert data["stopReason"] == "stopped"
        assert data["messages"]["message1"] == "sum=15"
        assert data["memory"]["cell1"][0] == 15.0
        assert len(data["trace"]) > 0

        data, _ = run_json("simulate", str(ts_src), "--sim", str(sim_cfg), env_extra=env)
        assert data["messages"]["message1"] == "sum=15"

        # Multi-processor + unit scene via --project
        multi_proj = tmp / "multi.yaml"
        multi_proj.write_text(
            "programs:\n"
            "  main: |\n"
            "    write 99 cell1 0\n"
            "    stop\n"
            "  worker: |\n"
            "    read v cell1 0\n"
            "    write v cell1 1\n"
            "    stop\n"
            "simulation:\n"
            "  ticks: 10\n"
            "  links:\n"
            "    cell1: memory-cell\n"
            "  units:\n"
            "    - name: scout\n"
            "      type: mono\n"
            "      x: 10\n"
            "      y: 10\n"
            "      flag: 7\n",
            encoding="utf-8",
        )
        data, _ = run_json("simulate", "--project", str(multi_proj), env_extra=env)
        assert data["stopReason"] == "stopped"
        assert data["memory"]["cell1"][0] == 99.0 and data["memory"]["cell1"][1] == 99.0
        assert data["units"]["scout"]["flag"] == 7.0
        print("[PASS] simulate (mlog/ts/multi-processor/units/memory/trace)")

        # 8. debug (step-0 break, mid break, proc:pc break, interactive REPL commands + error recovery)
        data, _ = run_json("debug", str(sim_mlog), "--sim", str(sim_cfg), "--break", "0", env_extra=env)
        assert data["stopReason"] == "breakpoint" and data["breakpoint"]["pc"] == 0 and data["steps"] == 0

        data, _ = run_json("debug", str(sim_mlog), "--sim", str(sim_cfg), "--break", "6", env_extra=env)
        assert data["stopReason"] == "breakpoint" and data["breakpoint"]["pc"] == 6
        assert data["processors"]["main"]["variables"]["a"] == 15.0

        data, _ = run_json("debug", "--project", str(multi_proj), "--break", "worker:1", env_extra=env)
        assert data["stopReason"] == "breakpoint" and data["breakpoint"]["processor"] == "worker" and data["breakpoint"]["pc"] == 1

        proc = run_cli(
            "debug", str(sim_mlog), "--sim", str(sim_cfg),
            env_extra=env,
            stdin_text="help\nstep abc\nbreak nope\nbreak 6\ncontinue\nprint a\nclear 6\ncontinue\nlist\nvars\nstate\nquit\n",
        )
        assert "MlogCli Debugger" in proc.stderr
        assert "Invalid count for step" in proc.stderr
        assert "Invalid breakpoint" in proc.stderr
        assert "Hit breakpoint at main:6" in proc.stderr
        assert "a = 15.0" in proc.stderr
        assert "All processors stopped." in proc.stderr
        print("[PASS] debug (step-0/mid/proc:pc break + interactive REPL)")

        # 9. profile
        data, _ = run_json("profile", str(sim_mlog), "--sim", str(sim_cfg), env_extra=env)
        prof = data["profile"]["main"]
        assert prof["steps"] > 0 and len(prof["hotspots"]) > 0 and "op" in prof["opcodes"]
        print("[PASS] profile")

        # 10. schematic export, base64 roundtrip, inspect, validate, edit (tile move + --processor), preview (PNG), hyper cryo
        layout_yaml = ROOT / "examples" / "layout.yaml"
        msch_path = tmp / "counter.msch"
        data, _ = run_json(
            "schematic", "export",
            "--layout", str(layout_yaml),
            "--code", str(ts_src),
            "--base64",
            "-o", str(msch_path),
            env_extra=env,
        )
        assert msch_path.is_file() and data["base64"].startswith("bXNja")
        assert data["width"] == 2 and data["height"] == 2

        b64_data, _ = run_json("inspect", data["base64"], env_extra=env)
        assert b64_data["name"] == "CounterDemo" and len(b64_data["tiles"]) == 3

        data, _ = run_json("schematic", "validate", str(msch_path), env_extra=env)
        assert data["processorCounts"]["micro-processor"] == 1

        edited_msch = tmp / "counter.edited.msch"
        data, _ = run_json(
            "schematic", "edit", str(msch_path),
            "--processor", "0,0",
            "--code", str(sim_mlog),
            "-o", str(edited_msch),
            env_extra=env,
        )
        assert edited_msch.is_file()

        png_path = tmp / "preview.png"
        data, _ = run_json(
            "schematic", "preview", str(msch_path),
            "--annotated",
            "-o", str(png_path),
            env_extra=env,
        )
        assert png_path.is_file()
        png_bytes = png_path.read_bytes()
        assert png_bytes[:8] == b"\x89PNG\r\n\x1a\n" and len(png_bytes) > 500

        hyper_yaml = tmp / "hyper.yaml"
        hyper_yaml.write_text(
            "name: HyperCryo\n"
            "tiles:\n"
            "  - id: main\n"
            "    block: hyper-processor\n"
            "    x: 2\n"
            "    y: 1\n"
            "    code: 'stop'\n"
            "virtual:\n"
            "  - block: conduit\n"
            "    x: 0\n"
            "    y: 1\n"
            "    rotation: 0\n"
            "    inlet: true\n",
            encoding="utf-8",
        )
        hyper_msch = tmp / "hyper.msch"
        data, _ = run_json("schematic", "export", "--layout", str(hyper_yaml), "-o", str(hyper_msch), env_extra=env)
        assert data["cryofluidCheck"] == "connectivity" and data["virtualPipeCount"] == 1
        print(f"[PASS] schematic export/base64/inspect/validate/edit/preview/hyper-cryo ({len(png_bytes)} bytes PNG)")

        # 11. map inspect & map edit (.msav SavePatch roundtrip with TS auto-compile)
        msav_path = tmp / "sample.msav"
        create_sample_msav(msav_path)
        data, _ = run_json("map", "inspect", str(msav_path), env_extra=env)
        assert data["width"] == 16 and data["height"] == 16
        procs = [t for t in data["tiles"] if t["block"] == "micro-processor"]
        assert len(procs) == 1 and procs[0]["x"] == 4 and procs[0]["y"] == 4

        patched_msav = tmp / "patched.msav"
        data, _ = run_json(
            "map", "edit", str(msav_path),
            "--processor", "4,4",
            "--code", str(ts_src),
            "-o", str(patched_msav),
            env_extra=env,
        )
        assert patched_msav.is_file() and data["modified"] == [4, 4]
        data, _ = run_json("map", "inspect", str(patched_msav), env_extra=env)
        procs = [t for t in data["tiles"] if t["block"] == "micro-processor"]
        assert "printflush" in procs[0]["code"]
        print("[PASS] map inspect & map edit (.msav SavePatch + TS auto-compile)")

        # 12. Dedicated subcommand help
        proc = run_cli("schematic", "export", "--help", env_extra=env)
        assert "programs:" in proc.stdout and "getlink" in proc.stdout and "1,000" in proc.stdout
        proc = run_cli("schematic", "validate", "--help", env_extra=env)
        assert "summary" in proc.stdout
        proc = run_cli("batch", "--help", env_extra=env)
        assert "tasks" in proc.stdout
        print("[PASS] subcommand --help (schematic export/validate, batch)")

        # 13. Multi-program schematic export (layout.programs, --code name=file, --programs, --programs-dir)
        mp_layout = ROOT / "examples" / "multi_program" / "layout.yaml"
        mp_msch = tmp / "multi_layout.msch"
        data, _ = run_json("schematic", "export", "--layout", str(mp_layout), "-o", str(mp_msch), env_extra=env)
        assert mp_msch.is_file()
        assert data["summary"]["processorCount"] == 2
        assert data["summary"]["totalLinks"] == 3
        assert data["summary"]["timing"]["maxStaticWaitSec"] == 0.05

        # repeatable --code name=file
        bare_layout = tmp / "bare_mp.yaml"
        bare_layout.write_text(
            "name: BareMulti\n"
            "tiles:\n"
            "  - id: cell1\n"
            "    block: world-cell\n"
            "    x: 1\n"
            "    y: 0\n"
            "  - id: message1\n"
            "    block: message\n"
            "    x: 2\n"
            "    y: 0\n"
            "  - id: w0\n"
            "    block: world-processor\n"
            "    x: 0\n"
            "    y: 0\n"
            "    program: writer0\n"
            "    links: { cell1: cell1 }\n"
            "  - id: r0\n"
            "    block: world-processor\n"
            "    x: 0\n"
            "    y: 1\n"
            "    program: render0\n"
            "    links: [cell1, message1]\n",
            encoding="utf-8",
        )
        w_src = ROOT / "examples" / "multi_program" / "writer0.mlog"
        r_src = ROOT / "examples" / "multi_program" / "render0.mlog"
        mp_code_msch = tmp / "multi_code.msch"
        data, _ = run_json(
            "schematic", "export",
            "--layout", str(bare_layout),
            "--code", f"writer0={w_src}",
            "--code", f"render0={r_src}",
            "-o", str(mp_code_msch),
            env_extra=env,
        )
        assert mp_code_msch.is_file() and data["summary"]["processorCount"] == 2

        # --programs <yaml>
        progs_yaml = tmp / "progs.yaml"
        progs_yaml.write_text(f"writer0: {w_src}\nrender0: {r_src}\n", encoding="utf-8")
        mp_progs_msch = tmp / "multi_progs.msch"
        data, _ = run_json(
            "schematic", "export",
            "--layout", str(bare_layout),
            "--programs", str(progs_yaml),
            "-o", str(mp_progs_msch),
            env_extra=env,
        )
        assert mp_progs_msch.is_file() and data["summary"]["processorCount"] == 2

        # --programs-dir <dir>
        pdir = tmp / "pdir"
        pdir.mkdir()
        (pdir / "writer0.mlog").write_text(w_src.read_text(encoding="utf-8"), encoding="utf-8")
        (pdir / "render0.mlog").write_text(r_src.read_text(encoding="utf-8"), encoding="utf-8")
        mp_dir_msch = tmp / "multi_dir.msch"
        data, _ = run_json(
            "schematic", "export",
            "--layout", str(bare_layout),
            "--programs-dir", str(pdir),
            "-o", str(mp_dir_msch),
            env_extra=env,
        )
        assert mp_dir_msch.is_file() and data["summary"]["processorCount"] == 2
        print("[PASS] multi-program schematic export (layout.programs, --code name=file, --programs, --programs-dir)")

        # 14. Actionable structured diagnostics (link.name, program.missing, sim.link.privileged)
        bad_link_layout = tmp / "bad_link.yaml"
        bad_link_layout.write_text(
            "name: BadLink\n"
            "tiles:\n"
            "  - id: c1\n"
            "    block: memory-cell\n"
            "    x: 1\n"
            "    y: 0\n"
            "  - id: p1\n"
            "    block: micro-processor\n"
            "    x: 0\n"
            "    y: 0\n"
            "    code: 'stop'\n"
            "    links: { zfirst: c1 }\n",
            encoding="utf-8",
        )
        data, proc = run_json("schematic", "export", "--layout", str(bad_link_layout), env_extra=env, expect_ok=False)
        assert proc.returncode == 1
        d0 = data["diagnostics"][0]
        assert d0["code"] == "schematic.link.name" and d0.get("tile") and d0.get("field") and "cell1" in d0.get("hint", "")

        data, proc = run_json("schematic", "export", "--layout", str(bare_layout), "--code", str(w_src), env_extra=env, expect_ok=False)
        assert proc.returncode == 1
        d0 = data["diagnostics"][0]
        assert d0["code"] == "schematic.program.missing" and "main" in d0["message"] and d0.get("hint")

        priv_scene = tmp / "priv_scene.yaml"
        priv_scene.write_text("ticks: 5\nlinks:\n  cell1: world-cell\n", encoding="utf-8")
        data, proc = run_json("simulate", str(sim_mlog), "--sim", str(priv_scene), env_extra=env, expect_ok=False)
        assert proc.returncode == 1
        d0 = data["diagnostics"][0]
        assert d0["code"] == "sim.link.privileged" and "--target world" in d0.get("hint", "")
        print("[PASS] actionable diagnostics (schematic.link.name, schematic.program.missing, sim.link.privileged)")

        # 15. Blueprint budget summary (memoryOutOfBounds & marker conflict detection)
        budget_layout = tmp / "budget.yaml"
        budget_layout.write_text(
            "name: BudgetCheck\n"
            "tiles:\n"
            "  - id: cell1\n"
            "    block: memory-cell\n"
            "    x: 1\n"
            "    y: 0\n"
            "  - id: p1\n"
            "    block: world-processor\n"
            "    x: 0\n"
            "    y: 0\n"
            "    code: |\n"
            "      write 1 cell1 99\n"
            "      makemarker shape 7 10 10 true\n"
            "      stop\n"
            "    links: { cell1: cell1 }\n"
            "  - id: p2\n"
            "    block: world-processor\n"
            "    x: 0\n"
            "    y: 1\n"
            "    code: |\n"
            "      setmarker radius 7 5 0 0\n"
            "      stop\n",
            encoding="utf-8",
        )
        budget_msch = tmp / "budget.msch"
        data, _ = run_json("schematic", "export", "--layout", str(budget_layout), "-o", str(budget_msch), env_extra=env)
        summary = data["summary"]
        assert len(summary["memoryOutOfBounds"]) == 1 and summary["memoryOutOfBounds"][0]["index"] == 99
        assert len(summary["markers"]["conflicts"]) == 1 and summary["markers"]["conflicts"][0]["markerId"] == 7
        val_data, _ = run_json("schematic", "validate", str(budget_msch), env_extra=env)
        assert len(val_data["summary"]["memoryOutOfBounds"]) == 1
        print("[PASS] blueprint budget summary (memoryOutOfBounds & marker conflicts)")

        # 16. Headless world-processor + world-cell + marker simulation
        mp_scene = ROOT / "examples" / "multi_program" / "scene.yaml"
        data, _ = run_json(
            "simulate", str(r_src),
            "--sim", str(mp_scene),
            "--target", "world",
            env_extra=env,
        )
        assert data["stopReason"] == "stopped"
        assert data["messages"]["message1"] == "frame=1"
        assert len(data["memory"]["cell1"]) == 512
        assert data["markers"]["1"]["radius"] == 12.0
        assert data["markers"]["1"]["color"] == "#ff5500ff"
        assert len(data["markerEvents"]) == 3
        assert data["markerEvents"][0]["op"] == "makemarker"
        assert data["markerEvents"][2]["color"] == "#ff5500ff"
        print("[PASS] headless world-processor, world-cell & marker simulation")

        # 17. Public batch API (single + multi-task)
        batch_req = tmp / "batch_req.json"
        batch_out = tmp / "batch_out.msch"
        batch_req.write_text(
            json.dumps({
                "tasks": [
                    {
                        "command": "schematic",
                        "action": "export",
                        "layout": str(mp_layout),
                        "output": str(batch_out),
                        "base64": True,
                    },
                    {
                        "command": "simulate",
                        "source": str(r_src),
                        "sim": str(mp_scene),
                        "target": "world",
                    },
                ]
            }),
            encoding="utf-8",
        )
        data, _ = run_json("batch", str(batch_req), env_extra=env)
        assert data["ok"] is True and len(data["results"]) == 2
        assert batch_out.is_file() and data["results"][0]["summary"]["processorCount"] == 2
        assert data["results"][1]["markers"]["1"]["radius"] == 12.0
        print("[PASS] public batch API (multi-task schematic + simulate)")

    print("\nALL ACCEPTANCE TESTS PASSED!")


if __name__ == "__main__":
    main()
