package mlog;

import org.yaml.snakeyaml.*;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static java.nio.file.StandardCopyOption.*;

class Config {
    static final Path HOME = Path.of(System.getProperty("user.home"));
    static final Path USER = Path.of(System.getenv().getOrDefault("MLOG_HOME",HOME.resolve(".mlogcli").toString())).toAbsolutePath();
    static final Path FILE = USER.resolve("config.yaml");
    static Path root;
    static boolean chinese = Locale.getDefault().getLanguage().equals("zh");
    static String tr(String zh, String en){ return chinese ? zh : en; }
    static String str(Object value){return value == null ? "" : value.toString();}
    static String text(Map<String,Object> m,String key){return str(m.get(key));}
    static boolean yes(Object value){return Boolean.parseBoolean(str(value));}

    static Map<String,Object> map(Object obj){
        Map<String,Object> result = new LinkedHashMap<>();
        if(obj == null) return result;
        if(!(obj instanceof Map<?,?> m)) throw new IllegalArgumentException("Expected a mapping, got "+obj.getClass().getSimpleName());
        m.forEach((k,v)->result.put(str(k),v));
        return result;
    }

    static List<String> strings(Object obj){
        if(obj == null) return List.of();
        return obj instanceof List<?> l ? l.stream().map(Config::str).toList() : List.of(str(obj));
    }

    static Map<String,Object> merge(Map<String,Object> base,Map<String,Object> extra){
        var m=map(base);
        extra.forEach((k,v)->m.put(k,v instanceof Map && m.get(k) instanceof Map ? merge(map(m.get(k)),map(v)) : v));
        return m;
    }

    static Map<String,Object> load(Path file) throws IOException {
        LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        options.setMaxAliasesForCollections(16);
        options.setNestingDepthLimit(40);
        var yaml=new Yaml(new SafeConstructor(options));
        Object data=yaml.load(Files.readString(file));
        return map(data);
    }

    static Map<String,Object> user() throws IOException {
        return Files.exists(FILE) ? load(FILE) : map(null);
    }

    static void save(Map<String,Object> data) throws IOException {
        var opts = new DumperOptions();
        opts.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        atomic(FILE,new Yaml(opts).dump(data));
    }

    static void atomic(Path path,String data) throws IOException {
        Path parent=path.toAbsolutePath().normalize().getParent();
        Files.createDirectories(parent);
        Path tmp=Files.createTempFile(parent,".mlog-",".tmp");
        try{
            Files.writeString(tmp,data);
            try { Files.move(tmp,path,ATOMIC_MOVE,REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException ignored) { Files.move(tmp,path,REPLACE_EXISTING); }
        } finally {Files.deleteIfExists(tmp);}
    }

    static Map<String,Object> ok(){
        var m = map(null);
        m.put("ok",true);
        return m;
    }
    static Map<String,Object> error(String code,String message,int exit) {
        var m = map(null);
        m.put("ok",false);
        m.put("exitCode",exit);
        m.put("diagnostics",List.of(Map.of("code",code,"severity","error","message",message)));
        return m;
    }
}
