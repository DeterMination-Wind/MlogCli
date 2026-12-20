package mlog;

import java.util.*;

/** Conservative use-site constraints. No variable name is evidence of an actual connection. */
final class LinkReport {
    private LinkReport() {}

    static List<Object> inspect(Map<String,String> programs, Object declarations, List<Map<String,Object>> diagnostics) {
        var requirements = new ArrayList<Object>();
        Set<String> visited = new HashSet<>();
        for (var entry : programs.entrySet()) {
            String processor = entry.getKey();
            Map<?,?> links = declarations instanceof Map<?,?> map ? map : Map.of();
            if (links.get(processor) instanceof Map<?,?> nested) links = nested;
            else if (!processor.equals("main")) links = Map.of();
            for (var op : new ProgramText(entry.getValue()).ops) {
                String kind = switch (op.name()) {
                    case "printflush" -> "message";
                    case "drawflush" -> "display";
                    case "read", "write" -> "memory-or-processor";
                    case "getlink" -> "dynamic";
                    default -> "";
                };
                int pos = kind.equals("memory-or-processor") ? 2 : 1;
                if (kind.isEmpty() || op.tokens().size() <= pos) continue;
                String name = op.tokens().get(pos);
                if (!visited.add(processor + "/" + kind + "/" + name)) continue;
                Object declared = links.get(name);
                String status = declared == null ? "unverified" : "declared";
                if (kind.equals("dynamic")) status = "runtime";
                else if (declared != null) {
                    String type = declared instanceof Map<?,?> info ? Objects.toString(info.get("kind"), "") :
                            declared.toString();
                    boolean matches = switch (kind) {
                        case "message" -> type.contains("message");
                        case "display" -> type.contains("display");
                        default -> type.contains("memory") || type.contains("processor") ||
                                type.contains("cell") || type.contains("bank");
                    };
                    if (type.isBlank()) status = "unverified";
                    else if (!matches) {
                        status = "conflict";
                        diagnostics.add(ProgramText.error("links.kind", processor + "/" + name + " needs " + kind + ", declared " + type));
                    }
                }
                requirements.add(Map.of("program",processor,"name",name,"kind",kind,"status",status));
            }
        }
        return requirements;
    }
}
