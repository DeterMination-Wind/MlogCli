package mlog;

import arc.struct.Seq;
import mindustry.ctype.ContentType;
import mindustry.mod.DataPatcher;
import mindustry.mod.data.ContentAsset;
import mindustry.mod.data.PatchAsset;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** A single invocation owns its content loader. Only the data side of a patch is loaded. */
final class Patches {
    private Patches() {}

    static void apply(Map<String,Object> request) throws IOException {
        if (request.get("patch") instanceof String value && !value.isBlank()) {
            Path path = Path.of(value);
            if (value.toLowerCase(Locale.ROOT).endsWith(".zip")) {
                try (FileSystem fs = FileSystems.newFileSystem(path)) {
                    new Loader().load(fs.getPath("/"));
                }
            } else {
                new Loader().load(path);
            }
        }
    }

    private static final class Loader {
        final Seq<PatchAsset> patches = new Seq<>();
        final Seq<ContentAsset> assets = new Seq<>();
        long totalBytes;

        void load(Path root) throws IOException {
            if (Files.isRegularFile(root)) {
                patches.add(new PatchAsset(read(root)));
            } else {
                try (var files = Files.walk(root, 5)) {
                    for (Path path : files.filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS))
                            .sorted().toList()) {
                        String name = path.getFileName().toString();
                        if (!name.matches("(?i).*\\.h?json")) continue;
                        Path relative = root.relativize(path);
                        if (relative.startsWith("patches") || relative.startsWith("patch")) {
                            patches.add(new PatchAsset(read(path)));
                        } else if (relative.startsWith("content") && relative.getNameCount() >= 3) {
                            String directory = relative.getName(1).toString();
                            ContentType kind = Arrays.stream(ContentAsset.loadableContent)
                                .filter(t -> directory.equals(t.name()) || directory.equals(t.folderName))
                                .findFirst().orElseThrow(() -> new IOException("Unknown DP content kind " + directory));
                            assets.add(new ContentAsset(name, kind, read(path)));
                        }
                    }
                }
            }
            if (assets.isEmpty() && patches.isEmpty()) throw new IOException("No DP content or patches in " + root);
            new DataPatcher().apply(patches, assets, false);
            for (ContentAsset asset : assets) {
                if (asset.errored || asset.content == null || !asset.warnings.isEmpty())
                    throw new IOException("DP content " + asset.path + " " + asset.warnings);
            }
            for (PatchAsset patch : patches) {
                if (patch.error || !patch.warnings.isEmpty())
                    throw new IOException("DP patch failed " + patch.warnings);
            }
        }

        private String read(Path path) throws IOException {
            totalBytes += Files.size(path);
            if (totalBytes > 16 * 1024 * 1024) throw new IOException("DP text exceeds 16 MiB");
            return Files.readString(path);
        }
    }
}
