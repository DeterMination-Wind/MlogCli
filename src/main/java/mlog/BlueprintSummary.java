package mlog;

import mindustry.game.Schematic;
import mindustry.game.Schematic.Stile;
import mindustry.logic.LExecutor;
import mindustry.world.blocks.logic.LogicBlock;
import mindustry.world.blocks.logic.LogicBlock.LogicLink;
import mindustry.world.blocks.logic.MemoryBlock;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Static budget, memory bounds, marker contention, and wait-timing summary for schematics. */
final class BlueprintSummary {
    private BlueprintSummary() {}

    static Map<String, Object> analyze(Schematic sc) throws IOException {
        Map<String, Object> summary = new LinkedHashMap<>();
        List<Map<String, Object>> procRows = new ArrayList<>();
        List<Map<String, Object>> memWarnings = new ArrayList<>();
        Map<Integer, Set<String>> markerOwners = new TreeMap<>();

        int totalInstructions = 0;
        int totalCodeBytes = 0;
        int totalCompressedBytes = 0;
        int maxCompressedBytes = 0;
        int totalLinks = 0;
        int maxLinks = 0;
        int totalMakeMarkers = 0;
        int totalSetMarkers = 0;
        double maxStaticWaitSec = 0;
        boolean anyDynamicWait = false;

        Map<List<Integer>, Stile> byPos = new HashMap<>();
        for (Stile t : sc.tiles) byPos.put(List.of((int) t.x, (int) t.y), t);

        for (Stile t : sc.tiles) {
            if (!(t.block instanceof LogicBlock logic)) continue;
            Blueprints.Config cfg = Blueprints.decode(t.config);
            String code = cfg.code();
            ProgramText parsed = new ProgramText(code);
            int instrCount = parsed.ops.size();
            int codeBytes = code.getBytes(StandardCharsets.UTF_8).length;
            int compressedBytes = t.config instanceof byte[] b ? b.length : 0;
            int linkCount = cfg.links().size;

            totalInstructions += instrCount;
            totalCodeBytes += codeBytes;
            totalCompressedBytes += compressedBytes;
            maxCompressedBytes = Math.max(maxCompressedBytes, compressedBytes);
            totalLinks += linkCount;
            maxLinks = Math.max(maxLinks, linkCount);

            Map<String, Integer> memCaps = new HashMap<>();
            for (LogicLink link : cfg.links()) {
                Stile target = byPos.get(List.of(t.x + link.x, t.y + link.y));
                if (target != null && target.block instanceof MemoryBlock mb) {
                    memCaps.put(link.name, mb.memoryCapacity);
                }
            }

            String procId = t.x + "," + t.y;
            double staticWaitSec = 0;
            boolean dynamicWait = false;
            int procMakeMarkers = 0;
            int procSetMarkers = 0;

            for (ProgramText.Op op : parsed.ops) {
                String name = op.name();
                List<String> tok = op.tokens();
                if (name.equals("wait") && tok.size() >= 2) {
                    Double sec = tryNumber(tok.get(1));
                    if (sec != null && sec >= 0) staticWaitSec += sec;
                    else dynamicWait = true;
                } else if ((name.equals("read") || name.equals("write")) && tok.size() >= 4) {
                    String targetName = tok.get(2);
                    Integer cap = memCaps.get(targetName);
                    Double idx = tryNumber(tok.get(3));
                    if (cap != null && idx != null) {
                        int slot = (int) Math.floor(idx);
                        if (slot < 0 || slot >= cap) {
                            Map<String, Object> w = new LinkedHashMap<>();
                            w.put("processor", procId);
                            w.put("line", op.line());
                            w.put("op", name);
                            w.put("target", targetName);
                            w.put("index", slot);
                            w.put("capacity", cap);
                            w.put("message", name + " index " + slot + " out of bounds for " + targetName + " (capacity " + cap + ")");
                            memWarnings.add(w);
                        }
                    }
                } else if (name.equals("makemarker") && tok.size() >= 3) {
                    procMakeMarkers++;
                    totalMakeMarkers++;
                    Double idVal = tryNumber(tok.get(2));
                    if (idVal != null) markerOwners.computeIfAbsent(idVal.intValue(), k -> new LinkedHashSet<>()).add(procId);
                } else if (name.equals("setmarker") && tok.size() >= 3) {
                    procSetMarkers++;
                    totalSetMarkers++;
                    Double idVal = tryNumber(tok.get(2));
                    if (idVal != null) markerOwners.computeIfAbsent(idVal.intValue(), k -> new LinkedHashSet<>()).add(procId);
                }
            }

            maxStaticWaitSec = Math.max(maxStaticWaitSec, staticWaitSec);
            if (dynamicWait) anyDynamicWait = true;

            int ipt = Math.max(1, logic.instructionsPerTick);
            double execSec = instrCount / (ipt * 60.0);

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", procId);
            row.put("x", (int) t.x);
            row.put("y", (int) t.y);
            row.put("block", logic.name);
            row.put("world", logic.privileged);
            row.put("ipt", ipt);
            row.put("instructions", instrCount);
            row.put("codeBytes", codeBytes);
            row.put("compressedBytes", compressedBytes);
            row.put("linkCount", linkCount);
            row.put("staticWaitSec", round3(staticWaitSec));
            row.put("hasDynamicWait", dynamicWait);
            row.put("estimatedCycleSec", round3(execSec + staticWaitSec));
            if (procMakeMarkers > 0 || procSetMarkers > 0) {
                row.put("makeMarkers", procMakeMarkers);
                row.put("setMarkers", procSetMarkers);
            }
            procRows.add(row);
        }

        List<Map<String, Object>> markerConflicts = new ArrayList<>();
        for (var entry : markerOwners.entrySet()) {
            if (entry.getValue().size() > 1) {
                markerConflicts.add(Map.of(
                        "markerId", entry.getKey(),
                        "processors", new ArrayList<>(entry.getValue()),
                        "message", "Marker ID " + entry.getKey() + " is modified by multiple processors: " + entry.getValue()
                ));
            }
        }

        int markerLimit = LExecutor.MakeMarkerI.maxMarkers;
        Map<String, Object> markers = new LinkedHashMap<>();
        markers.put("makeMarkerOps", totalMakeMarkers);
        markers.put("setMarkerOps", totalSetMarkers);
        markers.put("uniqueStaticIds", markerOwners.size());
        markers.put("limit", markerLimit);
        markers.put("exceedsLimit", markerOwners.size() > markerLimit);
        markers.put("conflicts", markerConflicts);

        Map<String, Object> timing = new LinkedHashMap<>();
        timing.put("maxStaticWaitSec", round3(maxStaticWaitSec));
        timing.put("hasDynamicWait", anyDynamicWait);

        summary.put("processorCount", procRows.size());
        summary.put("totalInstructions", totalInstructions);
        summary.put("instructionLimit", Math.min(1000, LExecutor.maxInstructions));
        summary.put("totalCodeBytes", totalCodeBytes);
        summary.put("codeByteLimit", Blueprints.limit("maxByteLen", 102400));
        summary.put("totalCompressedBytes", totalCompressedBytes);
        summary.put("maxCompressedBytes", maxCompressedBytes);
        summary.put("compressedLimit", Blueprints.limit("maxCompressedLen", 16000));
        summary.put("totalLinks", totalLinks);
        summary.put("maxLinks", maxLinks);
        summary.put("linkLimit", Blueprints.limit("maxLinks", 6000));
        summary.put("processors", procRows);
        summary.put("memoryOutOfBounds", memWarnings);
        summary.put("markers", markers);
        summary.put("timing", timing);
        return summary;
    }

    private static Double tryNumber(String token) {
        try {
            double v = Double.parseDouble(token);
            return Double.isFinite(v) ? v : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static double round3(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }
}
