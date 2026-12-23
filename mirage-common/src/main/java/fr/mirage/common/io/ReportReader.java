package fr.mirage.common.io;

import fr.mirage.common.model.CampaignReport;
import fr.mirage.common.model.CheckReport;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Lecture des rapports {@code report/campaign-report.json} et
 * {@code report/check-report.json}.
 */
public final class ReportReader {

    private ReportReader() {
    }

    public static Optional<CampaignReport> readCampaignReport(Path campaignDir) throws IOException {
        Path file = campaignDir.resolve("report").resolve("campaign-report.json");
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        return Optional.of(JsonSupport.read(file, CampaignReport.class));
    }

    public static Optional<CheckReport> readCheckReport(Path campaignDir) throws IOException {
        Path file = campaignDir.resolve("report").resolve("check-report.json");
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        return Optional.of(JsonSupport.read(file, CheckReport.class));
    }
}
