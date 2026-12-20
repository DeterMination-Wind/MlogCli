package mlog;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.jar.*;
import java.util.regex.*;
import java.security.*;
import static mlog.Config.*;

final class Games {
    static final String BASELINE = "5299ef6a0e1756c9696be2ecc610d3ba27993cc42f4fb885f06e59f6c5625de9";
    private final Map<Path,Map<String,Object>> found = new LinkedHashMap<>();
    private static final boolean WINDOWS = File.separatorChar=='\\';

    static String hash(Path jar) throws Exception {
        var digest = MessageDigest.getInstance("SHA-256");
        try(var in=new DigestInputStream(new BufferedInputStream(Files.newInputStream(jar)),digest)){
            in.transferTo(OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    static Map<String,Object> info(Path file) throws Exception {
        Path path=file.toRealPath();
        if(path.toString().contains(File.pathSeparator)) throw new IOException("Invalid classpath separator in path");
        var m=map(null);
        m.put("path",path.toString());
        try(var jar=new JarFile(path.toFile(),false)){
            for(String entry:List.of("mindustry/Vars.class","mindustry/logic/LExecutor.class","mindustry/logic/LAssembler.class","arc/Core.class")){
                if(jar.getEntry(entry)==null) throw new IOException("Missing "+entry+" in "+file);
            }
            var props=new Properties();
            if(jar.getEntry("version.properties")!=null){
                try(var in=jar.getInputStream(jar.getEntry("version.properties"))){
                    props.load(new ByteArrayInputStream(in.readNBytes(65536)));
                }
            }
            String build=props.getProperty("build","unknown");
            String sha=hash(path);
            String variant=jar.getEntry("mindustryX/VarsX.class")!=null || jar.getEntry("mindustryX/MindustryXApi.class")!=null?"MindustryX":
                jar.getEntry("mindustry/arcModule/ARCVars.class")!=null?"CN-ARC":
                jar.getEntry("mindustry/client/ClientVars.class")!=null && props.containsKey("clientVersion")?"Foo":
                sha.equals(BASELINE) ? "Vanilla":"Unknown";
            m.put("variant",variant);
            m.put("build",build);
            m.put("type",props.getProperty("type","unknown"));
            m.put("sha256",sha);
            m.put("status",sha.equals(BASELINE)?"Verified": "Experimental");
        }
        return m;
    }

    private void add(Path path,String from){
        try{
            if(!Files.isRegularFile(path))return;
            Path key=path.toRealPath();
            if(found.containsKey(key))return;
            var entry=info(key);
            entry.put("origin",from);
            found.put(key,entry);
        }catch(Exception ignored){ /* A candidate may be an unrelated or incomplete download. */ }
    }

    private List<Path> children(Path dir){
        if(!Files.isDirectory(dir)) return List.of();
        try(var list=Files.list(dir)){return list.sorted().limit(4096).toList();}
        catch(IOException ex){return List.of();}
    }

    private void steam(Path root){
        var libs=new LinkedHashSet<Path>();
        libs.add(root);
        Path vdf=root.resolve("steamapps/libraryfolders.vdf");
        if(Files.isRegularFile(vdf))try{
            var matcher=Pattern.compile("\"path\"\\s+\"([^\"]+)\"").matcher(Files.readString(vdf));
            while(matcher.find())libs.add(Path.of(matcher.group(1).replace("\\\\","\\")));
        }catch(IOException|InvalidPathException ignored){}
        for(Path lib:libs){
            Path app=lib.resolve("steamapps/common/Mindustry");
            for(String candidate:List.of("jre/desktop.jar","desktop.jar","Mindustry.jar","Mindustry.app/Contents/Resources/desktop.jar"))
                add(app.resolve(candidate),"Steam");
        }
    }

    private void scan(Map<String,Object> user){
        for(String item:strings(user.get("games")))add(Path.of(item),"config");
        for(Path root:List.of(HOME.resolve("Desktop"),HOME.resolve("Downloads"),
                Path.of(System.getenv().getOrDefault("OneDrive",HOME.toString()),"Desktop"))){
            for(Path item:children(root)){
                if(item.toString().toLowerCase(Locale.ROOT).endsWith(".jar"))add(item,root.getFileName().toString());
            }
        }
        String steamPath=System.getenv("STEAM_PATH");
        if(steamPath!=null)steam(Path.of(steamPath));
        if(WINDOWS){
            for(String env:List.of("ProgramFiles(x86)","ProgramFiles")){
                if(System.getenv(env)!=null)steam(Path.of(System.getenv(env),"Steam"));
            }
            try{
                var reg=new ProcessBuilder("reg.exe","query","HKCU\\Software\\Valve\\Steam","/v","SteamPath").redirectError(ProcessBuilder.Redirect.DISCARD).start();
                try (var reader = reg.inputReader()) {
                    for(String line : reader.lines().toList()){
                        if(line.contains("REG_SZ"))steam(Path.of(line.split("REG_SZ",2)[1].trim()));
                    }
                } finally {
                    if(!reg.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) reg.destroyForcibly();
                }
            }catch(IOException|InterruptedException ignored){}
        }
        for(String p:List.of(".local/share/Steam",".steam/steam","Library/Application Support/Steam"))steam(HOME.resolve(p));
        for(Path xenon:List.of(Path.of(System.getenv().getOrDefault("APPDATA",HOME.toString()),"Xenon"),
                Path.of(System.getenv().getOrDefault("XENON_USER_HOME",HOME.resolve(".xenon").toString())),
                Path.of(System.getenv().getOrDefault("XDG_DATA_HOME",HOME.resolve(".local/share").toString()),"Xenon"),
                HOME.resolve("Library/Application Support/Xenon"))){
            for(Path dir:children(xenon.resolve("versions")))add(dir.resolve(dir.getFileName()+".jar"),"Xenon");
        }
        for(Path dir:List.of(Path.of("."), Path.of(".."),root)){
            add(dir.resolve("Mindustry.jar"),"local");
            add(dir.resolve("Mindustry-master/desktop/build/libs/Mindustry.jar"),"source");
        }
    }

    private static String menu(List<String> entries, String prompt) throws Exception {
        var console=System.console();
        console.printf("%s%n",prompt);
        for(int i=0;i<entries.size();i++)console.printf("  %d. %s%n",i+1,entries.get(i));
        return str(console.readLine("> ")).trim();
    }

    private Map<String,Object> choose(Map<String,Object> cfg)throws Exception {
        var list=new ArrayList<>(found.values());
        var options=new ArrayList<>(list.stream().map(x->x.get("variant")+" "+x.get("build")+"  ["+x.get("origin")+"] "+x.get("path")).toList());
        options.add(tr("手动输入 JAR 路径","Enter JAR path"));
        options.add(tr("重新扫描","Rescan"));
        while(true){
            String r=menu(options,tr("选择游戏包，回车退出","Pick game, Enter to cancel"));
            if(r.isBlank())throw new IOException("Cancelled");
            try{
                int index=Integer.parseInt(r)-1;
                if(index==list.size())return info(Path.of(System.console().readLine("JAR > ").replace("\"","").strip()));
                if(index==list.size()+1){found.clear();scan(cfg);return choose(cfg);}
                if(index>=0 && index<list.size())return list.get(index);
            }catch(NumberFormatException ignored){}
        }
    }

    Map<String,Object> resolve(Map<String,Object> opts,Map<String,Object> cfg,boolean settings)throws Exception{
        boolean tty=System.console()!=null && !yes(opts.get("json")) && !yes(opts.get("nonInteractive"));
        String supplied=text(opts,"gameJar");
        if(supplied.isBlank())supplied=str(System.getenv("MINDUSTRY_JAR"));
        boolean persist=settings;
        String path=supplied.isBlank() && !settings?text(cfg,"gameJar"):supplied;
        Map<String,Object> selected=null;
        if(!path.isBlank()&&!yes(opts.get("list"))){
            try{selected=info(Path.of(path));}
            catch(Exception e){
                if(!supplied.isBlank())return error("game.invalid",e.toString(),2);
                opts.put("rescan",true);
            }
        }
        if(selected==null){
            scan(cfg);
            if(yes(opts.get("list"))){
                var result=ok();result.put("candidates",found.values());result.put("config",FILE.toString());return result;
            }
            if(found.size()==1 && !settings && !yes(opts.get("rescan"))){
                selected=found.values().iterator().next();persist=true;
            }else if(tty){selected=choose(cfg);persist=true;}
            else {
                var error=error("game.selection",tr("请指定游戏包","Select a game JAR")+": mlog config --game-jar <path>",2);
                error.put("candidates",found.values());return error;
            }
        }
        String sha=text(selected,"sha256");
        var declarations=map(cfg.get("declarations"));
        String choice=text(opts,"declare");
        if(choice.isBlank())choice=text(declarations,sha);
        boolean unknown="Unknown".equals(selected.get("variant"));
        if(unknown){
            var valid=List.of("vanilla","custom","unsure");
            String warning=tr("未知客户端，指令与运行行为可能有差异。请本人声明兼容性","Unknown client. Instructions or behavior may differ. Declare compatibility");
            if(!valid.contains(choice)&&tty){
                String answer=menu(List.of(tr("兼容原版","Vanilla compatible"),tr("包含自定义指令","Modified"),tr("无法确定","Unsure")),warning);
                if(answer.matches("[123]")){choice=valid.get(Integer.parseInt(answer)-1);persist=true;}
            }
            if(!valid.contains(choice)){
                var e=error("game.declaration",warning+" (--declare vanilla|custom|unsure)",2);
                e.put("candidate",selected);return e;
            }
            selected.put("declaration",choice);
            selected.put("warning",tr("客户端身份未核实，兼容性来自用户声明","Unverified client. Compatibility is user-declared"));
            declarations.put(sha,choice);
        }
        var tested=map(cfg.get("probes"));
        String build=text(selected,"build");
        boolean experimental=unknown || !build.matches("160\\.[1-9][0-9]*") || selected.get("variant").equals("CN-ARC");
        if(!sha.equals(BASELINE) && !tested.containsKey(sha) && experimental && !unknown && !yes(opts.get("experimental"))){
            if(!tty || !"y".equalsIgnoreCase(System.console().readLine("%s %s %s [y/N] ",selected.get("variant"),build,tr("实验性支持，继续？","Experimental. Continue?")))){
                var e=error("game.experimental","Experimental build. Use --experimental",2);
                e.put("candidate",selected);return e;
            }
        }
        if(!sha.equals(BASELINE)){
            if(!tested.containsKey(sha)){
                var trial=map(null);trial.put("gameJar",selected.get("path"));trial.put("source","print(1);");trial.put("target","processor");trial.put("mode","editable");trial.put("language","ts");
                var result=Json.call("check",trial);
                if(!yes(result.get("ok"))){
                    selected.put("status","Unsupported");
                    var e=error("game.unsupported","Compiler probe failed",2);
                    e.put("candidate",selected);e.put("probe",result);return e;
                }
                tested.put(sha,true);
            }
            if(!experimental)selected.put("status","Compatible");
        }
        if(persist){
            var paths=new LinkedHashSet<>(strings(cfg.get("games")));
            paths.add(text(selected,"path"));
            cfg.put("games",new ArrayList<>(paths));cfg.put("gameJar",selected.get("path"));
            cfg.put("declarations",declarations);cfg.put("probes",tested);
            save(cfg);
        }
        var response=ok();
        response.put("game",selected);response.put("config",FILE.toString());
        return response;
    }
}
