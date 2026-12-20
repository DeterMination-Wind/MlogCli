package mlog;

import arc.files.Fi;
import arc.math.Mathf;
import arc.util.Time;
import mindustry.content.Blocks;
import mindustry.core.GameState;
import mindustry.core.World;
import mindustry.ctype.MappableContent;
import mindustry.game.MapObjectives.*;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.io.SaveIO;
import mindustry.logic.GlobalVars;
import mindustry.logic.LVar;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.logic.LogicBlock;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicLink;
import mindustry.world.blocks.logic.LogicDisplay.LogicDisplayBuild;
import mindustry.world.blocks.logic.MemoryBlock;
import mindustry.world.blocks.logic.MemoryBlock.MemoryBuild;
import mindustry.world.blocks.logic.MessageBlock.MessageBuild;
import java.nio.file.Path;
import java.util.*;

import static mindustry.Vars.*;

/** One disposable world per worker JVM. Coordinates in fixtures are Mindustry tile positions. */
final class SimScene {
    final Map<String, Object> config;
    final Map<String, Building> buildings = new LinkedHashMap<>();
    final Map<String, LogicBuild> processors = new LinkedHashMap<>();
    final Map<String, Unit> units = new LinkedHashMap<>();
    final Map<Object, String> names = new IdentityHashMap<>();
    final List<String> assumptions = new ArrayList<>();
    final boolean worldTarget;
    final boolean imported;
    final int seed;
    private int nextSite;
    private double baseTick;

    SimScene(Map<String,Object> request) {
        config = new LinkedHashMap<>(map(request.get("simulation")));
        for(String key : List.of("maxTicks", "ticks", "maxSteps", "steps", "trace", "breakpoints", "ipt",
                                  "cycles", "traceLimit", "seed", "links")) {
            if(request.containsKey(key)) {
                if(key.equals("links") && config.containsKey(key)) {
                    var merged = new LinkedHashMap<String,Object>(map(config.get(key)));
                    merged.putAll(map(request.get(key)));
                    config.put(key, merged);
                } else {
                    config.put(key,request.get(key));
                }
            }
        }
        worldTarget = "world".equals(request.get("target"));
        imported = config.containsKey("map");
        seed = integer(config, "seed", 0, Integer.MIN_VALUE, Integer.MAX_VALUE);
    }

    static Map<String,Object> map(Object value) {
        if(value == null) return Map.of();
        if(!(value instanceof Map<?,?> other)) throw bad("Expected an object, got " + value);
        Map<String,Object> copy = new LinkedHashMap<>();
        other.forEach((k,v) -> copy.put(k.toString(),v));
        return copy;
    }

    static List<?> list(Object value) {
        if(value == null) return List.of();
        if(value instanceof List<?> entries) return entries;
        throw bad("Expected a list, got " + value);
    }

    static IllegalArgumentException bad(String message) {
        return new IllegalArgumentException("simulation: " + message);
    }

    static int integer(Map<String,Object> map, String key, int fallback, int min, int max) {
        if(!map.containsKey(key)) return fallback;
        double value = Double.parseDouble(map.get(key).toString());
        if(value < min || value > max || Math.rint(value) != value)
            throw bad(key + " must be an integer in " + min + ".." + max);
        return (int)value;
    }

    static boolean flag(Object value) {
        return Boolean.parseBoolean(String.valueOf(value));
    }

    static String text(Map<String,Object> map, String key, String fallback) {
        return Objects.toString(map.get(key),fallback);
    }

    void prepare(Map<String,Object> programs) {
        if(programs.isEmpty() || programs.size() > 128) throw bad("Expected 1..128 processors");
        Mathf.rand.setSeed(seed);
        GlobalVars.rand.setSeed(seed);
        Time.setDeltaProvider(() -> 1f);
        if(imported) {
            SaveIO.load(new Fi(Path.of(config.get("map").toString()).toFile()));
            assumptions.add("MSAV snapshot; only the selected processors and unit group advance");
        } else {
            state.rules = new Rules();
            state.rules.unitCap = 4096;
            state.rules.canGameOver = false;
            state.rules.worldProcessorPlayerLink = true;
            world.beginMapLoad();
            world.resize(integer(config,"width",96,4,512),integer(config,"height",96,4,512));
            world.tiles.fill();
            for(Tile tile : world.tiles) tile.setFloor(Blocks.stone.asFloor());
        }
        state.set(GameState.State.playing);
        baseTick = state.tick;
        for(Object item : list(config.get("ores"))) {
            var spec = map(item);
            String type = text(spec,"type","copper").replaceFirst("^ore-","");
            Block ore = content.block("ore-"+type);
            if(ore == null || !ore.isOverlay()) throw bad("Unknown ore " + type);
            tile(spec).setOverlay(ore);
        }
        var procSpecs = map(config.get("processors"));
        var links = map(config.get("links"));
        var memory = map(config.get("memory"));
        memory.forEach((name,v) -> links.putIfAbsent(name,
            Map.of("kind",name.startsWith("bank") ? "memory-bank" : "memory-cell")));
        // Install explicit geometry before filling unspecified positions.
        for(boolean explicit : List.of(true,false)) {
            for(String id : programs.keySet()) {
                var spec = map(procSpecs.get(id));
                if(located(spec) != explicit) continue;
                if(imported && !explicit) throw bad(id + " needs x and y in a saved map");
                var building = place(id,spec,worldTarget ? "world-processor" : "logic-processor");
                if(!(building instanceof LogicBuild processor)) throw bad(id + " is not a processor");
                if(processor.block.privileged != worldTarget) throw bad("Processor target mismatch: " + id);
                if(processors.containsValue(processor)) throw bad("Duplicate processor: " + id);
                processors.put(id,processor);
            }
            for(var pair : links.entrySet()) {
                String id = pair.getKey();
                if(programs.containsKey(id)) continue;
                var spec = pair.getValue() instanceof String kind ? Map.<String,Object>of("kind",kind) : map(pair.getValue());
                if(located(spec) == explicit) place(id,spec,id.replaceFirst("\\d+$",""));
            }
        }
        if(!imported) world.endMapLoad();
        for(var pair : memory.entrySet()) {
            var target = buildings.get(pair.getKey());
            if(!(target instanceof MemoryBuild cell)) throw bad("Not a memory block: " + pair.getKey());
            if(pair.getValue() instanceof List<?> values) {
                for(int i=0;i<values.size();i++) write(cell,i,values.get(i));
            } else {
                map(pair.getValue()).forEach((i,v) -> write(cell,Integer.parseInt(i),v));
            }
        }
        for(var pair : programs.entrySet()) {
            String id = pair.getKey();
            configure(id, processors.get(id), map(procSpecs.get(id)), pair.getValue().toString());
        }
        for(Object row : list(config.get("units"))) spawn(map(row));
        assumptions.add("Deterministic processor order, nominal IPT, supplied coolant and power");
        assumptions.add("Native unit updates; passive linked buildings, no full factory/combat ticks");
    }

    private void configure(String id, LogicBuild processor, Map<String,Object> spec, String code) {
        processor.checkReadCode();
        if(!imported || spec.containsKey("links")) {
            processor.links.clear();
            var declared = spec.containsKey("links") ? list(spec.get("links")) :
                buildings.keySet().stream().filter(key -> !key.equals(id)).toList();
            for(Object key : declared) {
                String link = key.toString();
                var other = buildings.get(link);
                if(other == null || other == processor) throw bad(id + ": invalid link " + link);
                if(!processor.validLink(other)) {
                    if(other.block.privileged && !processor.block.privileged) {
                        throw new DiagnosticException("sim.link.privileged", "simulate", id, "links." + link, id,
                            id + ": cannot link privileged block '" + other.block.name + "' (" + link + ") from " + processor.block.name + ".",
                            "Pass '--target world' (or set target: world in project YAML) to simulate world-processor with world-cell/world-message.", 1);
                    }
                    throw new DiagnosticException("sim.link.unreachable", "simulate", id, "links." + link, id,
                        id + ": unreachable link '" + link + "' (" + other.block.name + " at " + other.tileX() + "," + other.tileY() + ").",
                        "Place the linked block within processor range or set explicit x,y coordinates closer to the processor.", 1);
                }
                var connection = new LogicLink(other.tileX(),other.tileY(),link,true);
                connection.lastBuild = other;
                processor.links.add(connection);
            }
        } else {
            for(LogicLink link : processor.links) {
                Building other = world.build(link.x,link.y);
                if(other != null) {
                    String key = id.equals("main") ? link.name : id+"."+link.name;
                    buildings.putIfAbsent(key,other);
                    names.putIfAbsent(other,key);
                }
            }
        }
        LogicBlock block = (LogicBlock)processor.block;
        int limit = worldTarget ? block.maxInstructionsPerTick : block.instructionsPerTick;
        processor.ipt = integer(spec.containsKey("ipt") ? spec : config,"ipt",processor.ipt,1,limit);
        processor.executor.team = processor.team;
        processor.updateCode(code);
        if(!processor.executor.initialized()) throw bad(id + ": empty or unassemblable program");
        Map<String,Object> initial = new LinkedHashMap<>();
        if(id.equals("main")) initial.putAll(map(config.get("variables")));
        initial.putAll(map(spec.get("variables")));
        initial.forEach((k,v) -> {
            LVar variable = processor.executor.optionalVar(k);
            if(variable == null || variable.constant) throw bad(id + ": no writable variable " + k);
            set(variable,v);
        });
    }

    private static boolean located(Map<String,Object> spec) {
        return spec.containsKey("x") || spec.containsKey("y");
    }

    private Tile tile(Map<String,Object> spec) {
        int x = integer(spec,"x",-1,0,world.width()-1);
        int y = integer(spec,"y",-1,0,world.height()-1);
        Tile t = world.tile(x,y);
        if(t==null) throw bad("Missing x or y in " + spec);
        return t;
    }

    private static boolean fits(Tile at, Block block) {
        if(at == null) return false;
        int offset = (block.size-1)/2;
        for(int dx=0;dx<block.size;dx++) for(int dy=0;dy<block.size;dy++) {
            var tile = world.tile(at.x+dx-offset,at.y+dy-offset);
            if(tile == null || tile.block()!=Blocks.air) return false;
        }
        return true;
    }

    private Tile findSite(Block block) {
        int width = world.width(), height = world.height();
        for(int pos = 0;pos<width*height;pos++) {
            int k = (pos+nextSite)%(width*height);
            int x = (k%width + width/2) % width;
            int y = (k/width + height/2) % height;
            Tile tile = world.tile(x,y);
            if(fits(tile,block)) {
                nextSite = k+1;
                return tile;
            }
        }
        throw bad("No free tile for " + block.name);
    }

    private Building place(String id, Map<String,Object> spec, String fallback) {
        String kind = text(spec,"block", text(spec,"kind",fallback));
        String type = switch(kind) {
            case "cell","memory" -> "memory-cell";
            case "bank" -> "memory-bank";
            case "processor" -> "logic-processor";
            case "display" -> "logic-display";
            case "core" -> "core-shard";
            default -> kind;
        };
        Block block = content.block(type);
        Tile at;
        if(imported && !located(spec)) throw bad("Map fixture "+id+" requires x, y");
        if(imported) {
            at = tile(spec);
            if(at.build == null) throw bad(id + ": no building at selected map coordinates");
        } else {
            if(block == null) throw bad("Unknown block " + type);
            at = located(spec) ? tile(spec) : findSite(block);
            if(!fits(at,block)) throw bad(id + ": occupied or out of bounds");
            at.setBlock(block,teamOf(spec),integer(spec,"rotation",0,0,3));
            if(at.build==null) throw bad(id + ": no building for " + type);
        }
        Building building = at.build;
        buildings.put(id,building);
        names.put(building,id);
        if(spec.containsKey("enabled")) building.enabled = flag(spec.get("enabled"));
        if(building instanceof MessageBuild board && spec.containsKey("text")) {
            board.message.setLength(0);
            board.message.append(spec.get("text"));
        }
        map(spec.get("items")).forEach((key,v) -> {
            var item = content.item(key);
            if(item == null || building.items == null) throw bad("Invalid item " + key + " on " + id);
            int count = integer(Map.of("amount",v),"amount",0,0,Integer.MAX_VALUE);
            building.items.set(item,count);
        });
        map(spec.get("liquids")).forEach((key,v) -> {
            var liquid = content.liquid(key);
            if(liquid == null || building.liquids == null) throw bad("Invalid liquid " + key + " on " + id);
            float amount = Float.parseFloat(v.toString());
            if(!Float.isFinite(amount) || amount < 0) throw bad("Invalid liquid amount");
            building.liquids.set(liquid,amount);
        });
        return building;
    }

    private static Team teamOf(Map<String,Object> spec) {
        String name = text(spec,"team","sharded");
        for(Team team : Team.all) if(team.name.equals(name)) return team;
        throw bad("Unknown team "+name);
    }

    private void spawn(Map<String,Object> spec) {
        var type = content.unit(text(spec,"type","mono").replaceFirst("^@",""));
        if(type == null) throw bad("Unknown unit " + spec.get("type"));
        String name = text(spec,"name","unit"+(units.size()+1));
        if(units.containsKey(name)) throw bad("Duplicate unit " + name);
        Tile at = tile(spec);
        Unit unit = type.spawn(teamOf(spec), at.worldx(),at.worldy());
        units.put(name,unit);
        names.put(unit,name);
        if(spec.containsKey("flag")) {
            double flagVal = Double.parseDouble(spec.get("flag").toString());
            if(!Double.isFinite(flagVal)) throw bad("Invalid unit flag");
            unit.flag = flagVal;
        }
        if(spec.containsKey("item")) {
            var item = content.item(spec.get("item").toString());
            if(item == null) throw bad("Unknown unit item "+spec.get("item"));
            unit.addItem(item,integer(spec,"amount",1,0,type.itemCapacity));
        }
    }

    void startTick(int tick) {
        state.tick = baseTick + tick;
        Time.update();
        state.teams.updateTeamStats();
        logicVars.update();
    }

    void endTick() {
        if(Groups.unit.size()>0) {
            Groups.unit.updatePhysics();
            Groups.unit.update();
        }
    }

    static void set(LVar variable, Object value) {
        if(value instanceof Number number) variable.setnum(number.doubleValue());
        else if(value instanceof Boolean bool) variable.setbool(bool);
        else variable.setobj(value);
    }

    static int capacity(MemoryBuild cell) {
        return ((MemoryBlock)cell.block).memoryCapacity;
    }

    static void write(MemoryBuild cell,int slot,Object value) {
        if(slot<0 || slot>=capacity(cell)) throw bad("Memory address out of bounds " + slot);
        LVar address = new LVar("addr"), v = new LVar("data");
        address.setnum(slot);
        set(v,value);
        cell.write(address,v);
    }

    static Object finite(double n) {
        return Double.isFinite(n) ? n : Double.toString(n);
    }

    Object value(LVar variable) {
        if(variable == null) return null;
        if(!variable.isobj) return finite(variable.numval);
        Object value = variable.objval;
        if(value == null || value instanceof String || value instanceof Boolean) return value;
        if(names.containsKey(value)) return names.get(value);
        if(value instanceof MappableContent named) return "@"+named.name;
        if(value instanceof Unit unit) return "@"+unit.type.name+"#"+unit.id;
        if(value instanceof Building build) return build.block.name+"@"+build.tileX()+","+build.tileY();
        if(value instanceof Team team) return "@"+team.name;
        return value instanceof Enum<?> e ? e.name() : value.getClass().getSimpleName();
    }

    Map<String,Object> variables(LogicBuild processor) {
        Map<String,Object> vars = new LinkedHashMap<>();
        for(LVar variable : processor.executor.vars) {
            if(!variable.constant && !variable.name.startsWith("__ls_sugar"))
                vars.put(variable.name, value(variable));
        }
        vars.put("@unit",value(processor.executor.unit));
        vars.put("@ipt",processor.ipt);
        return vars;
    }

    Map<String,Object> snapshots() {
        Map<String,Object> messages = new LinkedHashMap<>(), memory = new LinkedHashMap<>();
        Map<String,Object> blocks = new LinkedHashMap<>(), unitStates = new LinkedHashMap<>();
        buildings.forEach((key,b) -> {
            Map<String,Object> data = new LinkedHashMap<>();
            data.put("block",b.block.name);
            data.put("x",b.tileX());
            data.put("y",b.tileY());
            data.put("enabled",b.enabled);
            if(b instanceof MessageBuild board) messages.put(key,board.message.toString());
            if(b instanceof LogicDisplayBuild display) data.put("commands",display.commands.size);
            if(b instanceof MemoryBuild cell) {
                List<Object> values = new ArrayList<>();
                LVar at = new LVar("index"), v = new LVar("value");
                for(int i=0;i<capacity(cell);i++) {
                    at.setnum(i);
                    cell.read(at,v);
                    values.add(value(v));
                }
                memory.put(key,values);
            }
            if(b.items!=null) {
                Map<String,Integer> items = new LinkedHashMap<>();
                for(var item : content.items()) if(b.items.get(item)>0) items.put(item.name,b.items.get(item));
                data.put("items",items);
            }
            if(b.liquids!=null) {
                Map<String,Float> liquids = new LinkedHashMap<>();
                for(var liq : content.liquids()) if(b.liquids.get(liq)>0) liquids.put(liq.name,b.liquids.get(liq));
                data.put("liquids",liquids);
            }
            blocks.put(key,data);
        });
        units.forEach((name,u) -> {
            Map<String,Object> data = new LinkedHashMap<>();
            data.put("x",finite(World.conv(u.x)));
            data.put("y",finite(World.conv(u.y)));
            data.put("amount",u.stack.amount);
            data.put("item",u.stack.amount > 0 ? u.item().name : null);
            data.put("flag",finite(u.flag));
            data.put("health",finite(u.health));
            data.put("type",u.type.name);
            data.put("mine",u.mineTile == null ? null : List.of(u.mineTile.x,u.mineTile.y));
            unitStates.put(name,data);
        });
        return Map.of("messages",messages,"memory",memory,"units",unitStates,"buildings",blocks);
    }

    Map<String,Object> markerSnapshots(Set<Integer> ids) {
        Map<String,Object> out = new LinkedHashMap<>();
        if(state.markers == null || ids.isEmpty()) return out;
        for(int id : ids) {
            ObjectiveMarker m = state.markers.get(id);
            if(m == null) continue;
            Map<String,Object> row = new LinkedHashMap<>();
            row.put("id", id);
            row.put("type", m.typeName());
            row.put("world", m.world != 0);
            row.put("minimap", m.minimap != 0);
            if(m instanceof PosMarker pm) {
                row.put("x", finite(World.conv(pm.pos.x)));
                row.put("y", finite(World.conv(pm.pos.y)));
            }
            if(m instanceof ShapeMarker sm) {
                row.put("radius", finite(sm.radius));
                row.put("sides", sm.sides);
                row.put("rotation", finite(sm.rotation));
                row.put("stroke", finite(sm.stroke));
                row.put("fill", sm.fill);
                row.put("outline", sm.outline);
                if(sm.color != null) row.put("color", "#" + sm.color.toString());
            }
            if(m instanceof TextMarker tm) {
                row.put("text", tm.text);
                row.put("fontSize", finite(tm.fontSize));
            }
            out.put(String.valueOf(id), row);
        }
        return out;
    }
}
