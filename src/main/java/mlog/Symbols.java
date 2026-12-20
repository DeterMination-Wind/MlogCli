package mlog;

import logicsugar.assist.ts.*;
import mindustry.Vars;
import mindustry.logic.SugarFunctions;
import mindustry.type.*;
import mindustry.world.Block;
import mindustry.world.blocks.logic.LogicBlock;
import java.util.*;

final class Symbols {
    private Symbols() {}

    static Map<String,Object> query(Map<String,Object> req, String language, SugarFunctions.LibraryIndex library) {
        String text = Objects.toString(req.get("query"), "").trim().replace("::",".");
        String lower = text.toLowerCase(Locale.ROOT);
        String category = Objects.toString(req.get("category"), "");
        var catalog = new TreeMap<String,Map<String,Object>>(String.CASE_INSENSITIVE_ORDER);
        TsCatalog.FUNCTIONS.forEach((name,f) -> catalog.put(name,
            callable(name, f.category.name(), f.inParams, f.outParams, f.detail, f.privileged)));
        TsCatalog.NAMESPACES.forEach((ns,methods) -> {
            catalog.put(ns, Map.of("name",ns, "category","namespace", "members",methods.keySet()));
            methods.forEach((name,f) -> catalog.put(ns + "." + name,
                callable(ns + "." + name,ns,f.inParams,f.outParams,f.detail,f.privileged)));
        });
        TsCatalog.MATH_FUNCTIONS.forEach((name,f) -> catalog.put("Math." + name,
                callable("Math." + name, "Math",f.inParams,f.outParams,f.detail,f.privileged)));
        if (library != null) library.functions.forEach((name,f) ->
                catalog.put(name,Map.of("name",name,"category","library","inputs",f.params)));
        insert(catalog,TsCatalog.BUILTIN_AT_VARS,"variable");
        insert(catalog,TsCatalog.compileConstants(),"constant");
        insert(catalog,TsCatalog.KEYWORDS,"keyword");
        insert(catalog,TsCatalog.DATA_TYPES,"data");
        for (String name : TsCatalog.sensorProperties()) {
            String sym = name.startsWith("@") ? name : "@" + name;
            catalog.putIfAbsent(sym, Map.of("name",sym,"category","sensor"));
        }
        for (var content : TsCatalog.allContentEntries()) {
            catalog.put(content.atName,Map.of("name",content.atName,"category",content.typeTag,
                    "localizedName",Objects.toString(content.localizedName,""), "source",
                    TsCatalog.isDataPatchName(content.atName) ? "patch" : "game"));
        }

        if (!category.isBlank()) catalog.values().removeIf(symbol -> !category.equalsIgnoreCase(symbol.get("category").toString()));
        String key = catalog.containsKey(text) ? text : "@" + text;
        var output = new LinkedHashMap<String,Object>();
        output.put("query",text);
        output.put("contentLoaded", Vars.content != null && Vars.content.blocks().size > 0);
        output.put("symbolCount",catalog.size());
        if (catalog.containsKey(key)) {
            var symbol = new LinkedHashMap<>(catalog.get(key));
            String name = symbol.get("name").toString();
            var guide = TsCodeGuideCatalog.resolve(name, CodeLanguage.fromId(language));
            if (guide != null && name.equals(guide.symbol)) symbol.put("guide",guide);
            if (name.startsWith("@") && Vars.logicVars != null) {
                var ref = Vars.logicVars.get(name);
                if (ref != null && ref.objval != null) symbol.put("properties",properties(ref.objval));
            }
            output.put("symbol",symbol);
            output.put("matches",List.of(symbol));
            output.put("match","exact");
            output.put("ok",true);
        } else {
            var matches = catalog.values().stream().filter(entry ->
                    entry.get("name").toString().toLowerCase(Locale.ROOT).contains(lower) ||
                    entry.getOrDefault("localizedName","").toString().contains(text) ||
                    entry.getOrDefault("description","").toString().toLowerCase(Locale.ROOT).contains(lower)).toList();
            output.put("total",matches.size());
            output.put("matches",matches.stream().limit(100).toList());
            output.put("match",matches.isEmpty() ? "unknown" : "search");
            output.put("ok",!matches.isEmpty());
            if (matches.isEmpty() && text.length() <= 100) output.put("suggestions",
                    catalog.keySet().stream().sorted(Comparator.comparingInt(name ->
                        distance(lower, name.toLowerCase(Locale.ROOT)))).limit(5).toList());
        }
        return output;
    }

    private static void insert(Map<String,Map<String,Object>> catalog, Collection<String> names, String category) {
        for (String name : names) catalog.putIfAbsent(name,Map.of("name",name,"category",category));
    }

    private static Map<String,Object> callable(String name, String category, String[] inputs, String[] outputs,
                                                String detail, boolean world) {
        return Map.of("name",name,"category",category,"inputs",inputs,"outputs",outputs,"privileged",world,
                "description", Objects.toString(detail,""),"requiresBoundUnit",name.startsWith("ucontrol.") || name.startsWith("ulocate."));
    }

    private static Map<String,Object> properties(Object type) {
        var p = new LinkedHashMap<String,Object>();
        if (type instanceof Block b) {
            p.put("size",b.size);
            p.put("health",b.health);
            p.put("itemCapacity",b.itemCapacity);
            p.put("liquidCapacity",b.liquidCapacity);
            p.put("buildCost", Arrays.stream(b.requirements).map(s -> Map.of("item",s.item.name,"amount",s.amount)).toList());
            if (b instanceof LogicBlock cpu) {
                p.put("ipt",cpu.instructionsPerTick);
                p.put("maxIpt",cpu.privileged ? cpu.maxInstructionsPerTick : cpu.instructionsPerTick);
                p.put("privileged",cpu.privileged);
                if (!cpu.privileged) p.put("rangeTiles",cpu.range / Vars.tilesize);
            }
        } else if (type instanceof UnitType u) {
            p.put("health",u.health);
            p.put("speed",u.speed);
            p.put("flying",u.flying);
            p.put("mineTier",u.mineTier);
            p.put("mineSpeed",u.mineSpeed);
            p.put("itemCapacity",u.itemCapacity);
            p.put("buildSpeed",u.buildSpeed);
        } else if (type instanceof Item i) {
            p.put("hardness",i.hardness);
            p.put("flammability",i.flammability);
            p.put("cost",i.cost);
        } else if (type instanceof Liquid l) {
            p.put("temperature",l.temperature);
            p.put("flammability",l.flammability);
            p.put("heatCapacity",l.heatCapacity);
        }
        return p;
    }

    private static int distance(String a, String b) {
        int[] cost = new int[b.length()+1];
        for (int j = 0; j < cost.length; j++) cost[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            int diagonal = cost[0]++;
            for (int j = 1; j <= b.length(); j++) {
                int old = cost[j];
                cost[j] = Math.min(Math.min(cost[j],cost[j-1])+1,
                        diagonal + (a.charAt(i-1) == b.charAt(j-1) ? 0 : 1));
                diagonal = old;
            }
        }
        return cost[b.length()];
    }
}
