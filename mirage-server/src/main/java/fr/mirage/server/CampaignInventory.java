package fr.mirage.server;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Map;
import java.util.Iterator;
import java.util.Locale;
import java.util.stream.Stream;

public class CampaignInventory {

    private final Path campaignDir;

    public CampaignInventory(Path campaignDir) {

        if (!Files.isDirectory(campaignDir)) {
            throw new IllegalArgumentException("Invalid directory: " + campaignDir);
        }

        this.campaignDir = campaignDir;
    }

    public InventoryResult scan() throws IOException {

        long totalFiles = 0;
        long totalSize = 0;

        Map<FileType, Long> filesByType = new EnumMap<>(FileType.class);

        try (Stream<Path> stream = Files.walk(campaignDir)) {

            Iterator<Path> iterator = stream.filter(Files::isRegularFile).iterator();

            while (iterator.hasNext()) {

                Path path = iterator.next();

                FileType type = detectFileType(path);

                totalFiles++;
                totalSize += Files.size(path);

                filesByType.merge(type, 1L, Long::sum);
            }
        }

        return new InventoryResult(
                campaignDir.getFileName().toString(), countWorkers(), totalFiles, totalSize, Map.copyOf(filesByType)
        );
    }

    private FileType detectFileType(Path path) {

        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);

        int index = name.lastIndexOf('.');

        if (index == -1) {return FileType.OTHER;}

        String extension = name.substring(index + 1);

        return switch (extension) {
            case "csv"       -> FileType.CSV;
            case "json"      -> FileType.JSON;
            case "log"       -> FileType.LOG;
            case "rt"        -> FileType.RT;
            case "txt"       -> FileType.TXT;
            case "prom"      -> FileType.PROM;
            case "bin"       -> FileType.BIN;
            case "params"    -> FileType.PARAMS;
            case "integrity" -> FileType.INTEGRITY;
            case "argon2"    -> FileType.ARGON2;
            case "state"     -> FileType.STATE;
            case "lock"      -> FileType.LOCK;
            case "out"       -> FileType.OUT;
            case "err"       -> FileType.ERR;
            case "id"        -> FileType.ID;
            default          -> FileType.OTHER;
        };
    }

    private int countWorkers() throws IOException {

        try (Stream<Path> stream = Files.list(campaignDir)) {

            return Math.toIntExact(stream
                    .filter(Files::isDirectory)
                    .filter(path -> path.getFileName()
                            .toString().startsWith("worker-"))
                    .count());
        }
    }
}
