package com.lqx.ragmcp.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class McpJwtVerifierTest {

    private static final String SECRET = "super-secret-jwt-key-for-unit-tests-2026";
    private static final String AUDIENCE = "rag-mcp-service";
    private static final Instant NOW = Instant.parse("2026-12-08T12:00:00Z");

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final McpJwtVerifier verifier = new McpJwtVerifier(
            objectMapper, Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void validJwtWithMatchingAudAndExpSucceedsAndExtractsAclClaims() {
        String token = McpJwtVerifier.signHs256(Map.of(
                "sub", "agent-finance-01",
                "aud", AUDIENCE,
                "iss", "auth.internal",
                "exp", NOW.plusSeconds(300).getEpochSecond(),
                "tenant_id", "tenant-acme",
                "visibility_scopes", List.of("dept:finance", "role:auditor")),
                SECRET, objectMapper);

        McpJwtVerifier.VerificationResult result = verifier.verify(
                token, SECRET, AUDIENCE, "auth.internal", 30);

        assertThat(result.status()).isEqualTo(McpJwtVerifier.VerificationResult.Status.OK);
        assertThat(result.principal()).isNotNull();
        assertThat(result.principal().subject()).isEqualTo("agent-finance-01");
        assertThat(result.principal().tenantId()).isEqualTo("tenant-acme");
        assertThat(result.principal().visibilityScopes())
                .containsExactlyInAnyOrder("dept:finance", "role:auditor");
        assertThat(result.principal().jwtAuthenticated()).isTrue();
    }

    @Test
    void wrongAudienceReturnsForbidden() {
        String token = McpJwtVerifier.signHs256(Map.of(
                "sub", "agent-1",
                "aud", "other-service",
                "exp", NOW.plusSeconds(300).getEpochSecond()),
                SECRET, objectMapper);

        McpJwtVerifier.VerificationResult result = verifier.verify(
                token, SECRET, AUDIENCE, "", 30);

        assertThat(result.status()).isEqualTo(McpJwtVerifier.VerificationResult.Status.FORBIDDEN);
    }

    @Test
    void missingAudienceReturnsForbidden() {
        String token = McpJwtVerifier.signHs256(Map.of(
                "sub", "agent-1",
                "exp", NOW.plusSeconds(300).getEpochSecond()),
                SECRET, objectMapper);

        McpJwtVerifier.VerificationResult result = verifier.verify(
                token, SECRET, AUDIENCE, "", 30);

        assertThat(result.status()).isEqualTo(McpJwtVerifier.VerificationResult.Status.FORBIDDEN);
    }

    @Test
    void expiredOrMissingExpReturnsUnauthorized() {
        String expired = McpJwtVerifier.signHs256(Map.of(
                "sub", "agent-1",
                "aud", AUDIENCE,
                "exp", NOW.minusSeconds(120).getEpochSecond()),
                SECRET, objectMapper);
        String missingExp = McpJwtVerifier.signHs256(Map.of(
                "sub", "agent-1",
                "aud", AUDIENCE),
                SECRET, objectMapper);

        assertThat(verifier.verify(expired, SECRET, AUDIENCE, "", 30).status())
                .isEqualTo(McpJwtVerifier.VerificationResult.Status.UNAUTHORIZED);
        assertThat(verifier.verify(missingExp, SECRET, AUDIENCE, "", 30).status())
                .isEqualTo(McpJwtVerifier.VerificationResult.Status.UNAUTHORIZED);
    }

    @Test
    void wrongSignatureReturnsUnauthorized() {
        String token = McpJwtVerifier.signHs256(Map.of(
                "sub", "agent-1",
                "aud", AUDIENCE,
                "exp", NOW.plusSeconds(300).getEpochSecond()),
                "wrong-secret", objectMapper);

        assertThat(verifier.verify(token, SECRET, AUDIENCE, "", 30).status())
                .isEqualTo(McpJwtVerifier.VerificationResult.Status.UNAUTHORIZED);
    }
}
