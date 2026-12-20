package mlog;

import java.nio.file.*;
import java.util.*;
import java.io.*;

public final class Worker {
    public static void main(String[] args) throws Exception {
        System.setOut(System.err);
        String command = args[0];
        var req = Json.read(Path.of(args[1]));
        if (!Boolean.TRUE.equals(req.get("clipboard")) && !Boolean.TRUE.equals(req.get("copy"))) {
            System.setProperty("java.awt.headless", "true");
        }
        try {
            if(Set.of("symbols","check","compile","verify","decompile","probe").contains(command)) Game.minimal();
            else Game.init();
            if(req.containsKey("patch")) Patches.apply(req);
            var result = switch(command) {
                case "symbols","check","compile","decompile" -> Engine.run(command, req);
                case "verify" -> Vanilla.run(command, req);
                case "simulate","debug","profile" -> Simulator.run(command, req);
                case "schematic","inspect","map" -> Blueprints.run(command, req);
                case "probe" -> Map.of("ok",true,"blocks",mindustry.Vars.content.blocks().size);
                default -> throw new IllegalArgumentException(command);
            };
            Files.writeString(Path.of(args[2]), Json.GSON.toJson(result));
        } catch(DiagnosticException dex) {
            if(Boolean.TRUE.equals(req.get("verbose"))) dex.printStackTrace();
            var failure = Map.of("ok",false,"exitCode",dex.exitCode,"diagnostics",List.of(dex.toDiagnostic()));
            Files.writeString(Path.of(args[2]), Json.GSON.toJson(failure));
        } catch(Throwable ex) {
            if(Boolean.TRUE.equals(req.get("verbose"))) ex.printStackTrace();
            int code = ex instanceof IOException || ex instanceof LinkageError ? 2 :
                ex instanceof IllegalArgumentException ? 1 : 3;
            var failure = Map.of("ok",false,"exitCode",code,"diagnostics",List.of(Map.of(
                "code","worker."+command,"stage",command,"severity","error","message",ex.toString())));
            Files.writeString(Path.of(args[2]),Json.GSON.toJson(failure));
        }
        System.exit(0);
    }
}
