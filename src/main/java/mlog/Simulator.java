package mlog;

import mindustry.logic.LExecutor;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Deterministic headless execution, interactive/scripted debugging, and instruction profiling. */
public final class Simulator {
    private Simulator() {}

    private static final class ProcStats {
        final String id;
        final LogicBuild build;
        final List<ProgramText.Op> ops;
        final long[] hits;
        long steps;
        long cycles;

        ProcStats(String id, LogicBuild build, String code) {
            this.id = id;
            this.build = build;
            this.ops = new ProgramText(code).ops;
            int len = instructionCount();
            this.hits = new long[Math.max(len, ops.size())];
        }

        int instructionCount() {
            return build.executor.instructions == null ? 0 : build.executor.instructions.length;
        }

        int pc() {
            int len = instructionCount();
            if (len == 0) return 0;
            int pc = (int) build.executor.counter.numval;
            return (pc < 0 || pc >= len) ? 0 : pc;
        }

        ProgramText.Op opAt(int pc) {
            return pc >= 0 && pc < ops.size() ? ops.get(pc) : null;
        }
    }

    public static Map<String, Object> run(String command, Map<String, Object> req) throws Exception {
        Map<String, Object> programs = new LinkedHashMap<>();
        if (req.get("programs") instanceof Map<?, ?> map) {
            map.forEach((k, v) -> programs.put(k.toString(), v.toString()));
        } else if (req.get("source") != null) {
            programs.put("main", req.get("source").toString());
        }
        if (programs.isEmpty()) throw new IllegalArgumentException("Missing program source for " + command);

        SimScene scene = new SimScene(req);
        scene.prepare(programs);

        Map<String, ProcStats> stats = new LinkedHashMap<>();
        for (var entry : scene.processors.entrySet()) {
            String id = entry.getKey();
            stats.put(id, new ProcStats(id, entry.getValue(), programs.get(id).toString()));
        }

        int defaultTicks = command.equals("profile") ? 120 : 60;
        int maxTicks = SimScene.integer(scene.config, "maxTicks",
                SimScene.integer(scene.config, "ticks", defaultTicks, 1, 100_000), 1, 100_000);
        int defaultMaxSteps = Math.max(10_000, Math.min(2_000_000, maxTicks * Math.max(1, totalIpt(stats)) * 2));
        int maxSteps = SimScene.integer(scene.config, "maxSteps",
                SimScene.integer(scene.config, "steps", defaultMaxSteps, 1, 2_000_000), 1, 2_000_000);
        int targetCycles = SimScene.integer(scene.config, "cycles", 0, 0, 1_000_000);
        boolean recordTrace = SimScene.flag(scene.config.get("trace")) || command.equals("debug");
        int traceLimit = SimScene.integer(scene.config, "traceLimit", 500, 1, 50_000);
        int markerLimit = SimScene.integer(scene.config, "markerLimit", 5000, 1, 100_000);

        Map<String, Set<Integer>> breakpoints = parseBreakpoints(scene.config.get("breakpoints"), stats.keySet());
        List<Map<String, Object>> trace = new ArrayList<>();
        List<Map<String, Object>> markerEvents = new ArrayList<>();
        Set<Integer> touchedMarkers = new TreeSet<>();

        boolean interactive = command.equals("debug") && !Boolean.TRUE.equals(req.get("json"));
        RunState state = interactive
                ? runInteractive(scene, stats, breakpoints, maxTicks, maxSteps, trace, traceLimit, markerEvents, markerLimit, touchedMarkers)
                : runBatch(scene, stats, breakpoints, maxTicks, maxSteps, targetCycles, recordTrace, trace, traceLimit, markerEvents, markerLimit, touchedMarkers);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("command", command);
        result.put("seed", scene.seed);
        result.put("ticks", state.ticksExecuted);
        result.put("steps", state.totalSteps);
        result.put("stopReason", state.stopReason);
        if (state.hitBreakpoint != null) result.put("breakpoint", state.hitBreakpoint);
        result.put("assumptions", scene.assumptions);

        Map<String, Object> procOutput = new LinkedHashMap<>();
        for (var ps : stats.values()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("pc", ps.pc());
            row.put("ipt", ps.build.ipt);
            row.put("steps", ps.steps);
            row.put("cycles", ps.cycles);
            row.put("stopped", ps.build.executor.stop);
            row.put("textBuffer", ps.build.executor.textBuffer.toString());
            row.put("variables", scene.variables(ps.build));
            procOutput.put(ps.id, row);
        }
        result.put("processors", procOutput);
        result.putAll(scene.snapshots());
        Map<String, Object> markerSnaps = scene.markerSnapshots(touchedMarkers);
        if (!markerSnaps.isEmpty() || !markerEvents.isEmpty()) {
            result.put("markers", markerSnaps);
            result.put("markerEvents", markerEvents);
        }
        if (recordTrace) result.put("trace", trace);
        if (command.equals("profile")) result.put("profile", buildProfile(stats, state.ticksExecuted));
        return result;
    }

    private static final class RunState {
        int ticksExecuted;
        long totalSteps;
        String stopReason = "maxTicks";
        Map<String, Object> hitBreakpoint;
    }

    private static RunState runBatch(SimScene scene, Map<String, ProcStats> stats,
                                     Map<String, Set<Integer>> breakpoints,
                                     int maxTicks, int maxSteps, int targetCycles,
                                     boolean recordTrace, List<Map<String, Object>> trace, int traceLimit, List<Map<String, Object>> markerEvents, int markerLimit, Set<Integer> touchedMarkers) {
        RunState st = new RunState();
        ProcStats primary = stats.values().iterator().next();

        for (int tick = 0; tick < maxTicks; tick++) {
            scene.startTick(tick);
            st.ticksExecuted = tick + 1;
            boolean anyActive = false;
            boolean cyclesReached = false;

            for (ProcStats ps : stats.values()) {
                LExecutor exec = ps.build.executor;
                if (!ps.build.enabled || exec.stop || !exec.initialized() || ps.instructionCount() == 0) continue;
                anyActive = true;

                int ipt = Math.max(1, ps.build.ipt);
                for (int i = 0; i < ipt; i++) {
                    if (st.totalSteps >= maxSteps) {
                        st.stopReason = "maxSteps";
                        return st;
                    }
                    int pc = ps.pc();
                    Set<Integer> bps = breakpoints.get(ps.id);
                    if (bps != null && bps.contains(pc)) {
                        st.stopReason = "breakpoint";
                        st.hitBreakpoint = Map.of("processor", ps.id, "pc", pc, "tick", tick);
                        return st;
                    }
                    stepOne(scene, ps, tick, recordTrace, trace, traceLimit, markerEvents, markerLimit, touchedMarkers);
                    st.totalSteps++;
                    if (targetCycles > 0 && ps == primary && ps.cycles >= targetCycles) {
                        cyclesReached = true;
                        break;
                    }
                    if (exec.yield) {
                        exec.yield = false;
                        break;
                    }
                    if (exec.stop) break;
                }
            }
            scene.endTick();
            if (cyclesReached) {
                st.stopReason = "cycles";
                return st;
            }
            if (!anyActive || allStopped(stats)) {
                st.stopReason = "stopped";
                return st;
            }
        }
        return st;
    }

    private static RunState runInteractive(SimScene scene, Map<String, ProcStats> stats,
                                           Map<String, Set<Integer>> breakpoints,
                                           int maxTicks, int maxSteps,
                                           List<Map<String, Object>> trace, int traceLimit, List<Map<String, Object>> markerEvents, int markerLimit, Set<Integer> touchedMarkers) throws Exception {
        RunState st = new RunState();
        ProcStats current = stats.values().iterator().next();
        int currentTick = 0;
        boolean tickStarted = false;
        String pausedProc = null;
        int pausedPc = -1;
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));

        String helpText = "MlogCli Debugger — commands: step [n], tick [n], continue, break <pc|proc:pc>, clear [pc|proc:pc], vars [proc], print <var> [proc], state, list [proc], proc [id], help, quit";
        System.err.println(helpText);
        printCurrent(current, currentTick);

        while (true) {
            System.err.print("(mlog-dbg) ");
            System.err.flush();
            String line = in.readLine();
            if (line == null) {
                st.stopReason = "eof";
                break;
            }
            String trimmed = line.trim();
            if (trimmed.isEmpty()) trimmed = "step";
            String[] parts = trimmed.split("\\s+");
            String cmd = parts[0].toLowerCase(Locale.ROOT);

            switch (cmd) {
                case "?", "h", "help" -> System.err.println(helpText);
                case "q", "quit", "exit" -> {
                    st.stopReason = "quit";
                    return st;
                }
                case "s", "step" -> {
                    Integer n = parts.length > 1 ? tryParsePositiveInt(parts[1], "step") : Integer.valueOf(1);
                    if (n == null) break;
                    pausedProc = null;
                    pausedPc = -1;
                    for (int k = 0; k < n; k++) {
                        if (currentTick >= maxTicks) {
                            System.err.println("Reached maxTicks (" + maxTicks + ").");
                            st.stopReason = "maxTicks";
                            break;
                        }
                        if (st.totalSteps >= maxSteps) {
                            System.err.println("Reached maxSteps (" + maxSteps + ").");
                            st.stopReason = "maxSteps";
                            break;
                        }
                        if (!tickStarted) {
                            scene.startTick(currentTick);
                            tickStarted = true;
                            st.ticksExecuted = currentTick + 1;
                        }
                        if (current.build.executor.stop) {
                            System.err.println("Processor " + current.id + " is stopped.");
                            st.stopReason = "stopped";
                            break;
                        }
                        stepOne(scene, current, currentTick, true, trace, traceLimit, markerEvents, markerLimit, touchedMarkers);
                        st.totalSteps++;
                        if (current.build.executor.yield) {
                            current.build.executor.yield = false;
                            if (stats.size() == 1) {
                                scene.endTick();
                                currentTick++;
                                tickStarted = false;
                            } else {
                                System.err.println("Processor " + current.id + " yielded for tick " + currentTick + " (use 'tick' to advance world).");
                                break;
                            }
                        }
                    }
                    printCurrent(current, currentTick);
                }
                case "t", "tick" -> {
                    Integer n = parts.length > 1 ? tryParsePositiveInt(parts[1], "tick") : Integer.valueOf(1);
                    if (n == null) break;
                    pausedProc = null;
                    pausedPc = -1;
                    for (int k = 0; k < n && currentTick < maxTicks && st.totalSteps < maxSteps; k++) {
                        if (!tickStarted) {
                            scene.startTick(currentTick);
                            st.ticksExecuted = currentTick + 1;
                        }
                        tickStarted = false;
                        for (ProcStats ps : stats.values()) {
                            LExecutor exec = ps.build.executor;
                            if (!ps.build.enabled || exec.stop || !exec.initialized()) continue;
                            for (int i = 0; i < Math.max(1, ps.build.ipt) && st.totalSteps < maxSteps; i++) {
                                stepOne(scene, ps, currentTick, true, trace, traceLimit, markerEvents, markerLimit, touchedMarkers);
                                st.totalSteps++;
                                if (exec.yield) { exec.yield = false; break; }
                                if (exec.stop) break;
                            }
                        }
                        scene.endTick();
                        currentTick++;
                    }
                    if (st.totalSteps >= maxSteps) st.stopReason = "maxSteps";
                    else if (currentTick >= maxTicks) st.stopReason = "maxTicks";
                    else if (allStopped(stats)) st.stopReason = "stopped";
                    printCurrent(current, currentTick);
                }
                case "c", "continue" -> {
                    boolean hit = false;
                    boolean stopped = false;
                    while (currentTick < maxTicks && st.totalSteps < maxSteps && !hit) {
                        if (!tickStarted) {
                            scene.startTick(currentTick);
                            tickStarted = true;
                            st.ticksExecuted = currentTick + 1;
                        }
                        for (ProcStats ps : stats.values()) {
                            LExecutor exec = ps.build.executor;
                            if (!ps.build.enabled || exec.stop || !exec.initialized()) continue;
                            for (int i = 0; i < Math.max(1, ps.build.ipt) && st.totalSteps < maxSteps; i++) {
                                int pc = ps.pc();
                                boolean skipping = pausedProc != null && pausedProc.equals(ps.id) && pausedPc == pc;
                                if (skipping) {
                                    pausedProc = null;
                                    pausedPc = -1;
                                } else {
                                    Set<Integer> bps = breakpoints.get(ps.id);
                                    if (bps != null && bps.contains(pc)) {
                                        st.stopReason = "breakpoint";
                                        st.hitBreakpoint = Map.of("processor", ps.id, "pc", pc, "tick", currentTick);
                                        pausedProc = ps.id;
                                        pausedPc = pc;
                                        current = ps;
                                        System.err.println("Hit breakpoint at " + ps.id + ":" + pc + " (tick " + currentTick + ")");
                                        hit = true;
                                        break;
                                    }
                                }
                                stepOne(scene, ps, currentTick, true, trace, traceLimit, markerEvents, markerLimit, touchedMarkers);
                                st.totalSteps++;
                                if (exec.yield) { exec.yield = false; break; }
                                if (exec.stop) break;
                            }
                            if (hit) break;
                        }
                        if (!hit) {
                            scene.endTick();
                            currentTick++;
                            tickStarted = false;
                            if (allStopped(stats)) {
                                st.stopReason = "stopped";
                                stopped = true;
                                System.err.println("All processors stopped.");
                                break;
                            }
                        }
                    }
                    if (!hit && !stopped) {
                        st.stopReason = st.totalSteps >= maxSteps ? "maxSteps" : "maxTicks";
                        System.err.println("Stopped (" + st.stopReason + ").");
                    }
                    printCurrent(current, currentTick);
                }
                case "b", "break" -> {
                    if (parts.length < 2) {
                        System.err.println("Breakpoints: " + breakpoints);
                    } else {
                        try {
                            addBreakpoint(breakpoints, parts[1], current.id);
                            System.err.println("Breakpoints: " + breakpoints);
                        } catch (IllegalArgumentException ex) {
                            System.err.println("Invalid breakpoint: " + parts[1] + " (expected <pc> or <proc>:<pc>)");
                        }
                    }
                }
                case "d", "clear" -> {
                    if (parts.length < 2) {
                        breakpoints.clear();
                    } else {
                        try {
                            removeBreakpoint(breakpoints, parts[1], current.id);
                        } catch (IllegalArgumentException ex) {
                            System.err.println("Invalid breakpoint: " + parts[1] + " (expected <pc> or <proc>:<pc>)");
                            break;
                        }
                    }
                    System.err.println("Breakpoints: " + breakpoints);
                }
                case "v", "vars" -> {
                    ProcStats target = resolveProcessor(stats, parts.length > 1 ? parts[1] : null, current);
                    if (target != null) {
                        scene.variables(target.build).forEach((k, v) -> System.err.println("  " + k + " = " + v));
                    }
                }
                case "p", "print" -> {
                    if (parts.length < 2) {
                        System.err.println("Usage: print <var> [processor]");
                    } else {
                        ProcStats target = resolveProcessor(stats, parts.length > 2 ? parts[2] : null, current);
                        if (target != null) {
                            System.err.println(parts[1] + " = " + scene.variables(target.build).get(parts[1]));
                        }
                    }
                }
                case "state", "mem", "msg" -> System.err.println(Json.GSON.toJson(scene.snapshots()));
                case "l", "list" -> {
                    ProcStats target = resolveProcessor(stats, parts.length > 1 ? parts[1] : null, current);
                    if (target != null) {
                        int pc = target.pc();
                        int from = Math.max(0, pc - 4);
                        int to = Math.min(target.ops.size(), pc + 6);
                        for (int i = from; i < to; i++) {
                            String mark = i == pc ? "=>" : "  ";
                            System.err.printf("%s %4d: %s%n", mark, i, String.join(" ", target.ops.get(i).tokens()));
                        }
                    }
                }
                case "proc", "select" -> {
                    if (parts.length < 2) {
                        System.err.println("Processors: " + stats.keySet() + " (current: " + current.id + ")");
                    } else if (stats.containsKey(parts[1])) {
                        current = stats.get(parts[1]);
                        printCurrent(current, currentTick);
                    } else {
                        System.err.println("Unknown processor: " + parts[1] + " (available: " + stats.keySet() + ")");
                    }
                }
                default -> System.err.println("Unknown command: " + cmd + " (type 'help' for commands)");
            }
        }
        return st;
    }

    private static ProcStats resolveProcessor(Map<String, ProcStats> stats, String name, ProcStats fallback) {
        if (name == null) return fallback;
        ProcStats target = stats.get(name);
        if (target == null) {
            System.err.println("Unknown processor: " + name + " (available: " + stats.keySet() + ")");
        }
        return target;
    }

    private static Integer tryParsePositiveInt(String raw, String cmd) {
        try {
            int val = Integer.parseInt(raw);
            if (val < 1) throw new NumberFormatException();
            return val;
        } catch (NumberFormatException ex) {
            System.err.println("Invalid count for " + cmd + ": " + raw);
            return null;
        }
    }

    private static void printCurrent(ProcStats ps, int tick) {
        int pc = ps.pc();
        ProgramText.Op op = ps.opAt(pc);
        String text = op == null ? "<end>" : String.join(" ", op.tokens());
        System.err.printf("[%s tick=%d pc=%d] %s%n", ps.id, tick, pc, text);
    }

    private static void stepOne(SimScene scene, ProcStats ps, int tick, boolean recordTrace,
                                List<Map<String, Object>> trace, int traceLimit,
                                List<Map<String, Object>> markerEvents, int markerLimit, Set<Integer> touchedMarkers) {
        LExecutor exec = ps.build.executor;
        int len = ps.instructionCount();
        if (len == 0) return;
        int pc = ps.pc();
        exec.counter.numval = pc;
        ProgramText.Op op = ps.opAt(pc);
        LExecutor.LInstruction instr = exec.instructions[pc];
        if (instr instanceof LExecutor.MakeMarkerI mm) {
            int mid = mm.id.numi();
            touchedMarkers.add(mid);
            if (markerEvents.size() < markerLimit) {
                Map<String, Object> ev = new LinkedHashMap<>();
                ev.put("tick", tick);
                ev.put("processor", ps.id);
                ev.put("pc", pc);
                ev.put("op", "makemarker");
                ev.put("type", mm.type);
                ev.put("id", mid);
                ev.put("x", SimScene.finite(mm.x.numval));
                ev.put("y", SimScene.finite(mm.y.numval));
                ev.put("replace", mm.replace.bool());
                markerEvents.add(ev);
            }
        } else if (instr instanceof LExecutor.SetMarkerI sm) {
            int mid = sm.id.numi();
            touchedMarkers.add(mid);
            if (markerEvents.size() < markerLimit) {
                Map<String, Object> ev = new LinkedHashMap<>();
                ev.put("tick", tick);
                ev.put("processor", ps.id);
                ev.put("pc", pc);
                ev.put("op", "setmarker");
                ev.put("control", sm.type != null ? sm.type.name() : "unknown");
                ev.put("id", mid);
                ev.put("p1", scene.value(sm.p1));
                ev.put("p2", scene.value(sm.p2));
                ev.put("p3", scene.value(sm.p3));
                if (sm.type != null && (sm.type.name().equals("color") || sm.type.name().equals("outlineColor"))) {
                    ev.put("color", "#" + String.format("%08x", (int) Double.doubleToRawLongBits(sm.p1.numval)));
                }
                markerEvents.add(ev);
            }
        }

        if (recordTrace && trace.size() < traceLimit) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("tick", tick);
            entry.put("processor", ps.id);
            entry.put("pc", pc);
            if (op != null) {
                entry.put("line", op.line());
                entry.put("op", op.name());
            }
            trace.add(entry);
        }

        if (pc >= 0 && pc < ps.hits.length) ps.hits[pc]++;
        exec.runOnce();
        ps.steps++;

        int nextPc = (int) exec.counter.numval;
        if (nextPc >= len || (nextPc == 0 && (pc == len - 1 || (op != null && op.name().equals("end"))))) {
            ps.cycles++;
        }
    }

    private static boolean allStopped(Map<String, ProcStats> stats) {
        for (ProcStats ps : stats.values()) {
            if (ps.build.enabled && !ps.build.executor.stop) return false;
        }
        return true;
    }

    private static int totalIpt(Map<String, ProcStats> stats) {
        int sum = 0;
        for (ProcStats ps : stats.values()) sum += Math.max(1, ps.build.ipt);
        return sum;
    }

    private static Map<String, Set<Integer>> parseBreakpoints(Object raw, Set<String> processors) {
        Map<String, Set<Integer>> map = new LinkedHashMap<>();
        String defaultProc = processors.isEmpty() ? "main" : processors.iterator().next();
        if (raw == null) return map;
        List<?> items = raw instanceof List<?> l ? l : List.of(raw);
        for (Object item : items) addBreakpoint(map, item.toString(), defaultProc);
        return map;
    }

    private static void addBreakpoint(Map<String, Set<Integer>> map, String spec, String defaultProc) {
        String s = spec.trim();
        if (s.isEmpty()) return;
        int colon = s.indexOf(':');
        String proc = colon > 0 ? s.substring(0, colon) : defaultProc;
        int pc = Integer.parseInt(colon > 0 ? s.substring(colon + 1) : s);
        if (pc < 0) throw new IllegalArgumentException("Negative breakpoint pc: " + pc);
        map.computeIfAbsent(proc, k -> new TreeSet<>()).add(pc);
    }

    private static void removeBreakpoint(Map<String, Set<Integer>> map, String spec, String defaultProc) {
        String s = spec.trim();
        if (s.isEmpty()) return;
        int colon = s.indexOf(':');
        String proc = colon > 0 ? s.substring(0, colon) : defaultProc;
        int pc = Integer.parseInt(colon > 0 ? s.substring(colon + 1) : s);
        if (pc < 0) throw new IllegalArgumentException("Negative breakpoint pc: " + pc);
        Set<Integer> set = map.get(proc);
        if (set != null) {
            set.remove(pc);
            if (set.isEmpty()) map.remove(proc);
        }
    }

    private static Map<String, Object> buildProfile(Map<String, ProcStats> stats, int ticks) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (ProcStats ps : stats.values()) {
            Map<String, Object> p = new LinkedHashMap<>();
            int len = ps.instructionCount();
            p.put("instructions", len);
            p.put("steps", ps.steps);
            p.put("cycles", ps.cycles);
            p.put("ticks", ticks);
            double avg = ticks > 0 ? Math.round(ps.steps * 1000.0 / ticks) / 1000.0 : 0.0;
            p.put("avgStepsPerTick", avg);
            p.put("utilization", ticks > 0 && ps.build.ipt > 0
                    ? Math.round(Math.min(1.0, (double) ps.steps / (ticks * (double) ps.build.ipt)) * 10000.0) / 10000.0
                    : 0.0);

            Map<String, Long> byOp = new LinkedHashMap<>();
            List<Map<String, Object>> hotspots = new ArrayList<>();
            int unexecuted = 0;
            for (int pc = 0; pc < len; pc++) {
                long h = pc < ps.hits.length ? ps.hits[pc] : 0;
                if (h == 0) {
                    unexecuted++;
                    continue;
                }
                ProgramText.Op op = ps.opAt(pc);
                String name = op != null ? op.name() : "unknown";
                byOp.merge(name, h, Long::sum);
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("pc", pc);
                if (op != null) {
                    row.put("line", op.line());
                    row.put("op", name);
                    row.put("code", String.join(" ", op.tokens()));
                }
                row.put("hits", h);
                row.put("share", ps.steps > 0 ? Math.round(h * 10000.0 / ps.steps) / 10000.0 : 0.0);
                hotspots.add(row);
            }
            hotspots.sort((a, b) -> Long.compare(((Number) b.get("hits")).longValue(), ((Number) a.get("hits")).longValue()));
            List<Map.Entry<String, Long>> sortedOps = new ArrayList<>(byOp.entrySet());
            sortedOps.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
            Map<String, Long> orderedOps = new LinkedHashMap<>();
            for (var e : sortedOps) orderedOps.put(e.getKey(), e.getValue());

            p.put("unexecuted", unexecuted);
            p.put("opcodes", orderedOps);
            p.put("hotspots", hotspots.stream().limit(25).toList());
            out.put(ps.id, p);
        }
        return out;
    }
}
