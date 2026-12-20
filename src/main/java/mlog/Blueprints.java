package mlog;

import arc.math.geom.Point2;
import arc.struct.Seq;
import arc.struct.StringMap;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.ctype.ContentType;
import mindustry.ctype.MappableContent;
import mindustry.game.Schematic;
import mindustry.game.Schematic.Stile;
import mindustry.game.Schematics;
import mindustry.io.SaveFileReader;
import mindustry.world.Block;
import mindustry.world.blocks.logic.LogicBlock;
import mindustry.world.blocks.logic.LogicBlock.LogicLink;

import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.InflaterInputStream;

/** Offline .msch adapter. Virtual pipes exist only in the proposed layout. */
public final class Blueprints {
    private Blueprints() {}

    static void require(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }
    static String str(Map<?, ?> map, String name, String fallback) {
        Object v = map.get(name);
        return v == null ? fallback : v.toString();
    }
    static boolean flag(Map<?, ?> map, String name) {
        return Boolean.parseBoolean(str(map, name, "false"));
    }
    static int number(Object value) {
        if (value instanceof Number n && n.doubleValue() == n.intValue()) return n.intValue();
        return Integer.parseInt(String.valueOf(value));
    }
    static int num(Map<?, ?> m, String key, int fallback) {
        return m.containsKey(key) ? number(m.get(key)) : fallback;
    }
    static Map<?, ?> map(Object obj) {
        if (obj == null) return Map.of();
        if (obj instanceof Map<?, ?> m) return m;
        throw new IllegalArgumentException("Expected mapping: " + obj);
    }
    static List<?> list(Object obj) {
        if (obj == null) return List.of();
        if (obj instanceof List<?> l) return l;
        throw new IllegalArgumentException("Expected list: " + obj);
    }
    static List<Integer> point(int x, int y) { return List.of(x,y); }
    static List<Integer> point(Object obj) {
        if (obj instanceof String s) obj = Arrays.asList(s.trim().split("\\s*,\\s*"));
        List<?> pair = list(obj);
        require(pair.size() == 2, "Expected a coordinate [x,y]");
        return point(number(pair.get(0)), number(pair.get(1)));
    }
    static int offset(Block b) { return -(b.size - 1) / 2; }
    static Map<String,Object> describe(String name, int x, int y) {
        Map<String,Object> row = new LinkedHashMap<>();
        row.put("block", name);
        row.put("x", x);
        row.put("y", y);
        row.put("id", x + "," + y);
        return row;
    }

    record Config(String code, Seq<LogicLink> links) {
        void describe(Map<String,Object> row, int dx, int dy) {
            var dest = new LinkedHashMap<String,List<Integer>>();
            for (LogicLink l : links) dest.put(l.name, point(l.x + dx, l.y + dy));
            row.put("links", dest);
            row.put("code", code);
        }
    }

    static Config decode(Object obj) throws IOException {
        if (obj == null) return new Config("", new Seq<>());
        if (!(obj instanceof byte[] data)) throw new IOException("Expected a compressed processor program");
        try (var in = new DataInputStream(new InflaterInputStream(new ByteArrayInputStream(data)))) {
            require(in.readUnsignedByte() == 1, "Unsupported logic config version");
            int n = in.readInt();
            require(n >= 0 && n <= 102400, "Invalid code length " + n);
            byte[] code = new byte[n];
            in.readFully(code);
            int size = in.readInt();
            require(size >= 0 && size <= 6000, "Invalid link count " + size);
            var links = new Seq<LogicLink>();
            for (int i=0; i<size; i++) {
                String name = in.readUTF();
                links.add(new LogicLink(in.readShort(), in.readShort(), name, true));
            }
            require(in.read() == -1, "Unexpected trailing processor data");
            return new Config(new String(code, StandardCharsets.UTF_8), links);
        }
    }

    static int limit(String field, int fallback) {
        try {
            var f = LogicBlock.class.getDeclaredField(field);
            f.setAccessible(true);
            return f.getInt(null);
        } catch (ReflectiveOperationException ignored) { return fallback; }
    }
    static byte[] encode(String code, Seq<LogicLink> links, LogicBlock block) throws Exception {
        require(code.getBytes(StandardCharsets.UTF_8).length <= limit("maxByteLen",102400), "Logic text too long");
        require(links.size <= limit("maxLinks",6000), "Too many links");
        if (!code.isBlank()) validateProgram(code, block);
        byte[] compressed = LogicBlock.compress(code, links);
        int max = limit("maxCompressedLen",16000);
        require(compressed.length <= max, "Compressed program and links exceed " + max + " bytes");
        return compressed;
    }

    static String replacement(Map<String,Object> req) throws IOException {
        if (req.get("code") != null) return Files.readString(Path.of(req.get("code").toString()));
        String code = str(map(req.get("programs")), "main", null);
        require(code != null, "Supply --code file.mlog or programs.main");
        return code;
    }

    static void write(Map<String,Object> req, Map<String,Object> result, byte[] data) throws IOException {
        String output = str(req,"output","");
        require(!output.isBlank(), "Specify an output file (-o)");
        Path dst = Path.of(output).toAbsolutePath().normalize();
        for (String key : List.of("input","code","gameJar")) {
            String value = str(req,key,"");
            if (value.isBlank() || value.startsWith("bXNja")) continue;
            Path src = Path.of(value).toAbsolutePath().normalize();
            require(!src.equals(dst) && !(Files.exists(dst) && Files.exists(src) && Files.isSameFile(src,dst)),
                "Output overlaps " + key);
        }
        Files.createDirectories(dst.getParent());
        Path temp = Files.createTempFile(dst.getParent(), ".mlog-", ".tmp");
        try {
            Files.write(temp,data);
            try { Files.move(temp,dst,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException ignored) { Files.move(temp,dst,StandardCopyOption.REPLACE_EXISTING); }
            result.put("output", dst.toString());
        } finally { Files.deleteIfExists(temp); }
    }

    static byte[] read(Map<String,Object> req) throws Exception {
        String input = str(req,"input","");
        if (input.isBlank() && flag(req,"clipboard")) {
            try { input = (String)Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor); }
            catch (java.awt.HeadlessException ex) { throw new IOException("--clipboard requires a graphical desktop session", ex); }
        }
        input = input.strip();
        if (input.startsWith("bXNja")) return Base64.getDecoder().decode(input.replaceAll("\\s",""));
        require(!input.isBlank(),"Supply a .msch file, base64 text or --clipboard");
        var path = Path.of(input);
        require(Files.size(path) < 16*1024*1024,"Input exceeds 16 MiB");
        byte[] b = Files.readAllBytes(path);
        if (b.length >= 4 && b[0]=='m' && b[1]=='s' && b[2]=='c' && b[3]=='h') return b;
        return Base64.getDecoder().decode(new String(b,StandardCharsets.UTF_8).replaceAll("\\s",""));
    }

    // The game silently drops missing mod blocks. Refuse lossy conversions before reading.
    static Schematic readSchematic(byte[] bytes) throws IOException {
        require(bytes.length >= 5 && bytes[0]=='m' && bytes[1]=='s' && bytes[2]=='c' && bytes[3]=='h', "Invalid MSCH header");
        int count;
        try (var in=new DataInputStream(new InflaterInputStream(new ByteArrayInputStream(bytes,5,bytes.length-5)))) {
            int w=in.readShort(), h=in.readShort();
            require(w>=1 && h>=1 && w<=128 && h<=128,"Invalid schematic dimensions");
            for(int i=in.readUnsignedByte();i>0;i--) {in.readUTF(); in.readUTF();}
            for(int i=in.readUnsignedByte();i>0;i--) {
                String name=in.readUTF();
                require(Vars.content.block(SaveFileReader.fallback.get(name,name))!=null,"Unknown block " + name);
            }
            count=in.readInt();
            require(count>=0 && count<=w*h,"Invalid schematic block count");
        }
        Schematic sc=Schematics.read(new ByteArrayInputStream(bytes));
        require(sc.tiles.size==count,"Unknown/removed blocks in this schematic");
        return sc;
    }

    static Map<String,Object> inspect(Stile t) throws IOException {
        var row=describe(t.block.name,t.x,t.y);
        row.put("rotation",t.rotation);
        if (t.block instanceof LogicBlock logic) {
            decode(t.config).describe(row,t.x,t.y);
            row.put("world",logic.privileged);
            row.put("defaultIpt",logic.instructionsPerTick);
            if (logic.privileged) row.put("maxIpt",logic.maxInstructionsPerTick);
            row.put("compressedBytes",t.config instanceof byte[] b?b.length:0);
        } else if (t.config instanceof Point2 p) {
            row.put("to",point(t.x+p.x,t.y+p.y));
        } else if (t.config instanceof MappableContent c) {
            row.put("config",c.getContentType().name()+":"+c.name);
        } else if(t.config instanceof Number || t.config instanceof Boolean || t.config instanceof String) {
            row.put("config",t.config);
        }
        return row;
    }

    static Object config(Map<?,?> row,int x,int y) {
        if (row.containsKey("to")) {
            var pt=point(row.get("to"));
            return new Point2(pt.get(0)-x,pt.get(1)-y);
        }
        Object value=row.get("config");
        if (value instanceof Number) return number(value);
        if (value instanceof String text && text.matches("(item|liquid|block|unit):.+")) {
            String[] pair=text.split(":",2);
            Object result=Vars.content.getByName(ContentType.valueOf(pair[0]),pair[1]);
            require(result!=null,"Unknown content "+value);
            return result;
        }
        require(value==null || value instanceof String || value instanceof Boolean,"Unsupported config "+value);
        return value;
    }

    static void validateLink(Stile from, Stile to) {
        LogicBlock b=(LogicBlock)from.block;
        if (b.privileged) return;
        String tileLabel = from.block.name + " (" + from.x + "," + from.y + ")";
        if (to.block.privileged) {
            throw new DiagnosticException("schematic.link.privileged", "schematic", tileLabel, "links", null,
                "Processor " + tileLabel + " cannot link to privileged block " + to.block.name + " at (" + to.x + "," + to.y + ").",
                "Use 'world-processor' for privileged blocks such as 'world-cell' or 'world-message'.", 1);
        }
        double half=(to.block.size%2-from.block.size%2)*0.5;
        double distance=Math.hypot(to.x-from.x-half,to.y-from.y-half);
        double maxRange = b.range/Vars.tilesize + to.block.size/2.0;
        if (distance > maxRange) {
            throw new DiagnosticException("schematic.link.range", "schematic", tileLabel, "links", null,
                "Link from " + tileLabel + " to " + to.block.name + " (" + to.x + "," + to.y + ") is out of range (distance=" +
                String.format(Locale.ROOT, "%.2f", distance) + ", max=" + String.format(Locale.ROOT, "%.2f", maxRange) + ").",
                "Move the blocks closer or use a longer-range processor (micro: 10, logic: 22, hyper: 42, world: unlimited).", 1);
        }
    }

    static void addTiles(Schematic sc, Map<?,?> layout, Map<?,?> programs, boolean edit) throws Exception {
        Map<List<Integer>,Stile> original=new LinkedHashMap<>();
        Map<String,Stile> byId=new LinkedHashMap<>();
        for(Stile t:sc.tiles) {
            original.put(point(t.x,t.y),t);
            byId.put(t.x+","+t.y,t);
        }
        // Existing ids are the original anchors. Editing a subset leaves other records intact.
        var pending=new LinkedHashMap<Stile,Map<?,?>>();
        for(Object value:list(layout.get("tiles"))) {
            Map<?,?> row=map(value);
            require(row.containsKey("id") || (row.containsKey("x") && row.containsKey("y")),"Tile requires id or x,y: "+row);
            String id=str(row,"id", row.get("x")+","+row.get("y"));
            var old=edit?byId.get(id):null;
            if(old!=null && flag(row,"remove")){
                sc.tiles.remove(old);
                byId.remove(id);
                continue;
            }
            String name=str(row,"block",old==null?null:old.block.name);
            require(name!=null,"Missing block for "+id);
            Block block=Vars.content.block(name);
            require(block!=null && block!=Blocks.air,"Unknown block "+name);
            int x=num(row,"x",old==null?-1:old.x);
            int y=num(row,"y",old==null?-1:old.y);
            int rotation=num(row,"rotation",old==null?0:old.rotation);
            require(x>=0 && x<128 && y>=0 && y<128 && rotation>=0 && rotation<=3,"Invalid position or rotation "+id);
            Stile t=old==null?new Stile(block,x,y,null,(byte)rotation):old;
            require(!pending.containsKey(t) && (old!=null || !byId.containsKey(id)),"Duplicate tile "+id);
            if (old==null) sc.tiles.add(t);
            if(t.block!=block) t.config=null;
            t.block=block;
            t.x=(short)x;
            t.y=(short)y;
            t.rotation=(byte)rotation;
            if(row.containsKey("to") || row.containsKey("config")) {
                require(!(block instanceof LogicBlock),"Use code or program for processors");
                t.config=config(row,x,y);
            }
            pending.put(t,row);
            byId.put(id,t);
            sc.width=Math.max(sc.width,x+offset(block)+block.size);
            sc.height=Math.max(sc.height,y+offset(block)+block.size);
        }

        // Preserve the identity of existing targets through moves, unless explicitly rewired.
        Set<String> used=new HashSet<>();
        for(Stile t:sc.tiles) {
            Map<?,?> row=pending.getOrDefault(t,Map.of());
            if(!(t.block instanceof LogicBlock b)) continue;
            Seq<LogicLink> links=new Seq<>();
            Config previous=decode(t.config);
            String code=str(row,"code",previous.code);
            String key=str(row,"program",null);
            if(key==null && row.containsKey("id") && programs.containsKey(row.get("id"))) key=row.get("id").toString();
            String tileLabel = str(row, "id", t.x + "," + t.y) + " (" + t.x + "," + t.y + ")";
            if(key!=null){
                if(!programs.containsKey(key)) {
                    String avail = programs.isEmpty() ? "none" : programs.keySet().toString();
                    throw new DiagnosticException("schematic.program.missing", "schematic", tileLabel, "program", key,
                        "Program '" + key + "' referenced by tile " + tileLabel + " was not found. Available programs: " + avail + ".",
                        "Provide multiple programs via layout.yaml 'programs:', repeatable '--code " + key + "=<file>', '--programs <yaml/json>', or '--programs-dir <dir>'.", 1);
                }
                code=programs.get(key).toString();
                used.add(key);
            }
            if(row.containsKey("links")) {
                Object rawLinks = row.get("links");
                List<Map.Entry<String, Object>> linkEntries = new ArrayList<>();
                if (rawLinks instanceof Map<?,?> m) {
                    for (var e : m.entrySet()) linkEntries.add(Map.entry(e.getKey().toString(), e.getValue()));
                } else if (rawLinks instanceof List<?> items) {
                    for (Object item : items) {
                        if (item instanceof Map<?,?> lm) {
                            Object target = lm.containsKey("target") ? lm.get("target") : lm.get("id");
                            String lname = str(lm, "name", null);
                            if (target == null) {
                                throw new DiagnosticException("schematic.link.target", "schematic", tileLabel, "links", key,
                                    "Link list item on tile " + tileLabel + " is missing 'target' (or 'id'): " + lm,
                                    "Use '- { target: cell1, name: cell1 }' or mapping form 'links: { cell1: cell1 }'.", 1);
                            }
                            linkEntries.add(Map.entry(lname != null ? lname : "", target));
                        } else if (item != null) {
                            linkEntries.add(Map.entry("", item));
                        }
                    }
                } else if (rawLinks != null) {
                    throw new DiagnosticException("schematic.link.format", "schematic", tileLabel, "links", key,
                        "Unsupported 'links' format on tile " + tileLabel + ": expected mapping or list.",
                        "Use 'links: { cell1: cell1 }' or 'links: [{ target: cell1, name: cell1 }]'.", 1);
                }
                Map<String, Integer> autoCounters = new LinkedHashMap<>();
                for(var entry : linkEntries){
                    String name = entry.getKey();
                    Object value = entry.getValue();
                    Stile dst = byId.get(value.toString());
                    if(dst==null && value instanceof List<?>){
                        List<Integer> pt=point(value);
                        dst=sc.tiles.find(a->a.x==pt.get(0) && a.y==pt.get(1));
                    }
                    if(dst==null || dst==t) {
                        throw new DiagnosticException("schematic.link.target", "schematic", tileLabel, "links" + (name.isEmpty() ? "" : "." + name), key,
                            "Invalid link target '" + value + "' for link '" + (name.isEmpty() ? value : name) + "' on tile " + tileLabel + ".",
                            "Reference an existing tile 'id' or coordinate [x, y] different from the processor itself.", 1);
                    }
                    String prefix = LogicBlock.getLinkName(dst.block);
                    if (name.isEmpty()) {
                        String cand = value.toString();
                        if (cand.startsWith(prefix)) {
                            name = cand;
                        } else {
                            int n = autoCounters.getOrDefault(prefix, 0) + 1;
                            autoCounters.put(prefix, n);
                            name = prefix + n;
                        }
                    } else if(!name.startsWith(prefix)) {
                        throw new DiagnosticException("schematic.link.name", "schematic", tileLabel, "links." + name, key,
                            "Link name '" + name + "' on tile " + tileLabel + " targets " + dst.block.name + " at (" + dst.x + "," + dst.y + "), which Mindustry would rename to '" + prefix + "N'.",
                            "Rename link key '" + name + "' to start with '" + prefix + "', e.g. '" + prefix + "1' or '" + prefix + "2'.", 1);
                    }
                    for (LogicLink l:links) {
                        if(t.x+l.x==dst.x && t.y+l.y==dst.y) {
                            throw new DiagnosticException("schematic.link.duplicate", "schematic", tileLabel, "links." + name, key,
                                "Duplicate link to " + dst.block.name + " (" + dst.x + "," + dst.y + ") on tile " + tileLabel + " (already linked as '" + l.name + "').",
                                "Remove the duplicate link entry; each building can only be linked once per processor.", 1);
                        }
                    }
                    validateLink(t,dst);
                    links.add(new LogicLink(dst.x-t.x,dst.y-t.y,name,true));
                }
            }else if(edit){
                var prior=original.entrySet().stream().filter(e->e.getValue()==t).findFirst().orElse(null);
                for(LogicLink l:previous.links) {
                    var target=original.get(point(prior.getKey().get(0)+l.x,prior.getKey().get(1)+l.y));
                    if(target==null) { links.add(l); continue; }
                    require(sc.tiles.contains(target),"Removed link target "+l.name);
                    validateLink(t,target);
                    require(l.name.startsWith(LogicBlock.getLinkName(target.block)),"Reconfigure link "+l.name);
                    links.add(new LogicLink(target.x-t.x,target.y-t.y,l.name,true));
                }
            }
            t.config=encode(code,links,b);
        }
        if(!used.containsAll(programs.keySet())) {
            var unused = new LinkedHashSet<>(programs.keySet());
            unused.removeAll(used);
            throw new DiagnosticException("schematic.program.unused", "schematic", null, "programs", unused.iterator().next().toString(),
                "Compiled programs not assigned to any processor tile: " + unused + " (assigned: " + used + ").",
                "Reference each program on a processor tile with 'program: <name>' or remove unused entries from programs.", 1);
        }
    }

    static void validateProgram(String code, LogicBlock b) throws Exception {
        var verified=Vanilla.run("verify",Map.of("programs",Map.of("main",code),"target",b.privileged?"world":"processor"));
        require(Boolean.TRUE.equals(verified.get("ok")),"Game rejected program: "+verified.get("diagnostics"));
    }

    public static Map<String,Object> run(String command, Map<String,Object> req) throws Exception {
        Map<String,Object> result=new LinkedHashMap<>();
        String action=command.equals("inspect")?"inspect":str(req,"action","inspect");
        String input=str(req,"input","");
        if(command.equals("map") || input.toLowerCase(Locale.ROOT).endsWith(".msav")) {
            return SavePatch.run(action,req);
        }
        require(Set.of("export","edit","inspect","preview","validate").contains(action),"Unknown schematic action "+action);
        Map<?,?> layout=map(req.get("layout"));
        boolean imported=!input.isBlank() || flag(req,"clipboard");
        boolean edit=action.equals("edit");
        require(imported || !edit && !action.equals("inspect"),"Supply a .msch file or Base64 input");
        var sc=imported?readSchematic(read(req)): new Schematic(new Seq<>(),new StringMap(),0,0);
        if (!imported || edit && layout.containsKey("tiles")) {
            addTiles(sc,layout,map(req.get("programs")),edit);
        }
        if (!imported || edit) {
            if(!imported || layout.containsKey("name")) sc.tags.put("name",str(layout,"name","MlogCli"));
            if(layout.containsKey("description")) sc.tags.put("description",str(layout,"description",""));
            if(layout.containsKey("labels")){
                sc.labels.clear();
                for(var label:list(layout.get("labels"))) sc.labels.add(label.toString());
            }
            sc.width=num(layout,"width",sc.width);
            sc.height=num(layout,"height",sc.height);
        }
        if(edit && req.containsKey("processor")){
            var pt=point(req.get("processor"));
            Stile t=sc.tiles.find(a->a.x==pt.get(0) && a.y==pt.get(1));
            require(t!=null && t.block instanceof LogicBlock,"No processor at "+pt);
            t.config=encode(replacement(req),decode(t.config).links,(LogicBlock)t.block);
        }else if(edit) require(!layout.isEmpty(),"Supply a layout or --processor x,y --code file.mlog");
        require(sc.tiles.size>0,"Empty layout");
        require(sc.width>0 && sc.height>0 && sc.width<=128 && sc.height<=128,"Invalid schematic dimensions");
        result.put("name",sc.name());
        result.put("description",sc.description());
        result.put("labels",Arrays.asList(sc.labels.toArray(String.class)));
        result.put("width",sc.width);
        result.put("height",sc.height);
        if(!imported || action.equals("validate") || edit && layout.containsKey("tiles"))
            LayoutRules.verify(sc,layout,map(req.get("hardware")),result);
        var tiles=new ArrayList<Map<String,Object>>();
        for(Stile t:sc.tiles) tiles.add(inspect(t));
        result.put("tiles",tiles);
        result.put("summary",BlueprintSummary.analyze(sc));
        if(action.equals("preview")) {
            byte[] preview=PlanImage.render(sc,layout,flag(req,"annotated"));
            write(req,result,preview);
        } else if(edit || action.equals("export") || flag(req,"base64") || flag(req,"copy")) {
            var stream=new ByteArrayOutputStream();
            Schematics.write(sc,stream);
            byte[] raw=stream.toByteArray();
            var roundtrip=readSchematic(raw);
            require(roundtrip.tiles.size==sc.tiles.size && roundtrip.width==sc.width && roundtrip.height==sc.height,"MSCH readback failed");
            for(int i=0;i<sc.tiles.size;i++){
                Stile a=sc.tiles.get(i), b=roundtrip.tiles.get(i);
                require(a.block==b.block && a.x==b.x && a.y==b.y && a.rotation==b.rotation,"Tile mismatch on readback");
                if(a.block instanceof LogicBlock) require(Objects.deepEquals(a.config,b.config),"Processor mismatch on readback");
            }
            if(flag(req,"base64") || flag(req,"copy") || !req.containsKey("output")){
                String encoded=Base64.getEncoder().encodeToString(raw);
                if(flag(req,"copy")) {
                    try { Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(encoded),null); }
                    catch (java.awt.HeadlessException ex) { throw new IOException("--copy requires a graphical desktop session", ex); }
                }
                result.put("base64",encoded);
            }
            if((edit||action.equals("export")) && req.containsKey("output")) write(req,result,raw);
        }
        result.put("ok",true);
        return result;
    }
}
