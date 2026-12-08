package com.lqx.ragmcp.document;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Row representation of kb_document. */
public record DocumentRecord(
        UUID id,
        String docKey,
        String title,
        String sourceType,
        String sourceUri,
        String checksum,
        String version,
        String embeddingModel,
        LocalDate effectiveFrom,
        LocalDate effectiveTo,
        String status,
        UUID supersedesDocId,
        String authorityLevel,
        String scope,
        String topicKey,
        String metadataJson,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        String tenantId,
        List<String> visibilityScope) {

    public static final String DEFAULT_TENANT_ID = "default";
    public static final String PUBLIC_SCOPE = "public";
    public static final List<String> DEFAULT_VISIBILITY_SCOPE = List.of(PUBLIC_SCOPE);

    public DocumentRecord {
        tenantId = (tenantId == null || tenantId.isBlank()) ? DEFAULT_TENANT_ID : tenantId.trim();
        visibilityScope = (visibilityScope == null || visibilityScope.isEmpty())
                ? DEFAULT_VISIBILITY_SCOPE
                : List.copyOf(visibilityScope);
    }

    /** Convenience constructor defaulting to default tenant and public visibility. */
    public DocumentRecord(UUID id,
                          String docKey,
                          String title,
                          String sourceType,
                          String sourceUri,
                          String checksum,
                          String version,
                          String embeddingModel,
                          LocalDate effectiveFrom,
                          LocalDate effectiveTo,
                          String status,
                          UUID supersedesDocId,
                          String authorityLevel,
                          String scope,
                          String topicKey,
                          String metadataJson,
                          OffsetDateTime createdAt,
                          OffsetDateTime updatedAt) {
        this(id, docKey, title, sourceType, sourceUri, checksum, version, embeddingModel,
                effectiveFrom, effectiveTo, status, supersedesDocId, authorityLevel, scope,
                topicKey, metadataJson, createdAt, updatedAt,
                DEFAULT_TENANT_ID, DEFAULT_VISIBILITY_SCOPE);
    }
}
