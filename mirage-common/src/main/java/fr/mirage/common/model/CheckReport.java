package fr.mirage.common.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Rapport de contrôle — schéma {@code mirage.check.v1} du fichier
 * {@code report/check-report.json}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CheckReport(
        @JsonProperty("schema") String schema,
        @JsonProperty("campaign") String campaign,
        @JsonProperty("checked_utc") OffsetDateTime checkedUtc,
        @JsonProperty("checks") List<CheckItem> checks,
        @JsonProperty("summary") Summary summary) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CheckItem(
            @JsonProperty("id") String id,
            @JsonProperty("name") String name,
            @JsonProperty("status") String status,
            @JsonProperty("detail") String detail) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Summary(
            @JsonProperty("total") Integer total,
            @JsonProperty("ok") Integer ok,
            @JsonProperty("fail") Integer fail,
            @JsonProperty("skip") Integer skip) {
    }
}
