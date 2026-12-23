package fr.mirage.server;

import java.util.Map;

public record InventoryResult(
        String campaignName,
        int workerCount,
        long totalFiles,
        long totalSize,
        Map<FileType, Long> filesByType
) {}
