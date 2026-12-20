package mlog;

import arc.Core;
import arc.files.Fi;
import arc.mock.*;
import arc.util.I18NBundle;
import mindustry.Vars;
import mindustry.core.*;
import mindustry.graphics.CacheLayer;
import mindustry.logic.GlobalVars;
import mindustry.net.Net;
import java.nio.file.*;

public final class Game {
    private static void setup() {
        Vars.headless = true;
        Core.bundle = I18NBundle.createEmptyBundle();
        Core.app = new MockApplication();
        Core.files = new MockFiles();
        Core.settings = new MockSettings();
        Core.graphics = new MockGraphics();
    }

    public static void minimal() {
        setup();
        Vars.content = new ContentLoader();
        Vars.logicVars = new GlobalVars();
        CacheLayer.init();
        Vars.content.createBaseContent();
        Vars.logicVars.init();
    }

    public static void init() throws Exception {
        setup();
        Path sandbox = Files.createTempDirectory(Path.of(System.getProperty("java.io.tmpdir")), "game-");
        Core.settings.setDataDirectory(new Fi(sandbox.toFile()));
        Vars.platform = new Platform(){};
        Vars.net = new Net(null);
        Vars.tree = new FileTree();
        Vars.init();
        Vars.logic = new Logic();
        Vars.content.createBaseContent();
        Vars.content.init();
    }
}
