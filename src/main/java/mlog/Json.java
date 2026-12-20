package mlog;

import com.google.gson.*;
import com.google.gson.reflect.TypeToken;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

public final class Json {
    public static final Gson GSON = new GsonBuilder().disableHtmlEscaping().serializeNulls()
        .setObjectToNumberStrategy(ToNumberPolicy.LONG_OR_DOUBLE).create();

    static Map<String,Object> read(Path file) throws IOException {
        return GSON.fromJson(Files.readString(file), new TypeToken<LinkedHashMap<String,Object>>(){}.getType());
    }

    static void remove(Path dir) throws IOException {
        if (!Files.exists(dir)) return;
        try(var entries = Files.walk(dir)){
            for(Path file : entries.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
        }
    }

    static Path location(Class<?> cls) throws Exception {
        return Path.of(cls.getProtectionDomain().getCodeSource().getLocation().toURI());
    }

    // Never let a mod parser installed by Engine leak into a vanilla check.
    public static Map<String,Object> call(String command, Map<String,Object> req) throws Exception {
        Path scratch = Files.createTempDirectory("mlogcli-");
        Process process = null;
        Thread drain = null;
        try {
            Path input = scratch.resolve("request.json");
            Path result = scratch.resolve("response.json");
            Files.writeString(input, GSON.toJson(req));
            boolean engine = Set.of("symbols","check","compile","decompile").contains(command);
            boolean interactive = command.equals("debug") && !Boolean.TRUE.equals(req.get("json"));
            var classpath = new StringJoiner(File.pathSeparator);
            classpath.add(location(Json.class).toString()).add(location(Gson.class).toString());
            if(engine) classpath.add(Path.of(System.getProperty("mlog.home","."),"lib","LogicSugar-942da06.jar").toAbsolutePath().toString());
            classpath.add(Objects.requireNonNull(req.get("gameJar"), "gameJar").toString());
            String javaBin = File.separatorChar == '\\' ? "java.exe" : "java";
            String launcher = ProcessHandle.current().info().command()
                .orElseGet(() -> Path.of(System.getProperty("java.home"), "bin", javaBin).toString());
            var child = new ProcessBuilder(launcher,"-Xmx1024m","-Dfile.encoding=UTF-8",
                "-Djava.io.tmpdir="+scratch,"-cp",classpath.toString(),"mlog.Worker", command,input.toString(),result.toString())
                .redirectError(ProcessBuilder.Redirect.INHERIT)
                .redirectOutput(ProcessBuilder.Redirect.PIPE);
            if(interactive) child.redirectInput(ProcessBuilder.Redirect.INHERIT);
            process = child.start();
            final InputStream childOut = process.getInputStream();
            drain = new Thread(() -> {
                try (childOut) { childOut.transferTo(System.err); }
                catch (IOException ignored) {}
            }, "mlog-worker-stdout");
            drain.setDaemon(true);
            drain.start();
            if(!interactive) process.getOutputStream().close();
            if(interactive) process.waitFor();
            else if(!process.waitFor(command.equals("verify")?45:150, TimeUnit.SECONDS))
                throw new IOException(command+" timed out");
            drain.join(2000);
            if(!Files.isRegularFile(result)) throw new IOException(command+" worker exited "+process.exitValue());
            return read(result);
        } finally {
            if(process != null && process.isAlive()){
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                try { process.destroyForcibly().waitFor(5, TimeUnit.SECONDS); }
                catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
            }
            if(drain != null) {
                try { drain.join(1000); }
                catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
            }
            try { remove(scratch); }
            catch (IOException ignored) { /* Never mask a primary error on temp cleanup. */ }
        }
    }
}
