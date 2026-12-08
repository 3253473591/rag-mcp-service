package com.lqx.ragmcp.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Minimal, dependency-free HS256 JWT verifier for MCP bearer authentication.
 *
 * <p>Enforces signature verification (HS256 only, rejecting {@code alg=none}), mandatory
 * {@code exp}, mandatory {@code aud} matching the configured audience, mandatory non-blank
 * {@code sub}, optional {@code nbf} and optional {@code iss}. Extracts {@code tenant_id} (or
 * {@code tid}) and {@code visibility_scopes} / {@code roles} / {@code scope} for SQL row-level
 * ACL.</p>
 */
public final class McpJwtVerifier {

    private static final String HMAC_ALG = "HmacSHA256";
    private static final Base64.Decoder URL_DECODER = Base64.getUrlDecoder();
    private static final Base64.Encoder URL_ENCODER = Base64.getUrlEncoder().withoutPadding();

    private final ObjectMapper objectMapper;
    private final Clock clock;

    public McpJwtVerifier(ObjectMapper objectMapper) {
        this(objectMapper, Clock.systemUTC());
    }

    public McpJwtVerifier(ObjectMapper objectMapper, Clock clock) {
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /** True when the token has the 3-segment dot-delimited JWS structure. */
    public static boolean looksLikeJwt(String token) {
        if (token == null || token.isBlank()) {
            return false;
        }
        int first = token.indexOf('.');
        if (first <= 0) {
            return false;
        }
        int second = token.indexOf('.', first + 1);
        return second > first + 1 && second < token.length() - 1
                && token.indexOf('.', second + 1) < 0;
    }

    public VerificationResult verify(String token,
                                     String secret,
                                     String expectedAudience,
                                     String expectedIssuer,
                                     long clockSkewSeconds) {
        if (secret == null || secret.isBlank()) {
            return VerificationResult.unauthorized("服务端未配置 JWT 密钥");
        }
        if (expectedAudience == null || expectedAudience.isBlank()) {
            return VerificationResult.unauthorized("服务端未配置 JWT audience");
        }
        if (!looksLikeJwt(token)) {
            return VerificationResult.unauthorized("JWT 格式非法");
        }

        String[] parts = token.split("\\.");
        if (parts.length != 3) {
            return VerificationResult.unauthorized("JWT 格式非法");
        }

        final JsonNode header;
        final JsonNode payload;
        final byte[] suppliedSig;
        try {
            header = objectMapper.readTree(URL_DECODER.decode(parts[0]));
            payload = objectMapper.readTree(URL_DECODER.decode(parts[1]));
            suppliedSig = URL_DECODER.decode(parts[2]);
        } catch (Exception ex) {
            return VerificationResult.unauthorized("JWT 编码或 JSON 解析失败");
        }

        if (!header.isObject() || !payload.isObject()) {
            return VerificationResult.unauthorized("JWT 结构非法");
        }

        String alg = header.path("alg").asText("");
        if (!"HS256".equals(alg)) {
            return VerificationResult.unauthorized("不支持的 JWT 算法");
        }

        byte[] expectedSig = hmacSha256((parts[0] + "." + parts[1]).getBytes(StandardCharsets.UTF_8),
                secret.getBytes(StandardCharsets.UTF_8));
        if (!MessageDigest.isEqual(expectedSig, suppliedSig)) {
            return VerificationResult.unauthorized("JWT 验签失败");
        }

        long nowEpoch = Instant.now(clock).getEpochSecond();
        JsonNode expNode = payload.get("exp");
        if (expNode == null || !expNode.isNumber()) {
            return VerificationResult.unauthorized("JWT 缺少有效的 exp 声明");
        }
        long exp = expNode.asLong();
        if (nowEpoch > exp + clockSkewSeconds) {
            return VerificationResult.unauthorized("JWT 已过期");
        }

        JsonNode nbfNode = payload.get("nbf");
        if (nbfNode != null) {
            if (!nbfNode.isNumber()) {
                return VerificationResult.unauthorized("JWT nbf 声明非法");
            }
            if (nowEpoch + clockSkewSeconds < nbfNode.asLong()) {
                return VerificationResult.unauthorized("JWT 尚未生效");
            }
        }

        if (expectedIssuer != null && !expectedIssuer.isBlank()) {
            String iss = payload.path("iss").asText("");
            if (!expectedIssuer.equals(iss)) {
                return VerificationResult.unauthorized("JWT issuer 不匹配");
            }
        }

        if (!matchesAudience(payload.get("aud"), expectedAudience)) {
            return VerificationResult.forbidden("JWT audience 不匹配");
        }

        String sub = payload.path("sub").asText("").trim();
        if (sub.isEmpty()) {
            return VerificationResult.unauthorized("JWT 缺少 sub 声明");
        }

        String tenantId = extractTenantId(payload);
        List<String> scopes = extractVisibilityScopes(payload);
        McpPrincipal principal = new McpPrincipal(
                sub, tenantId, scopes, McpAuth.fingerprint(token), true);
        return VerificationResult.ok(principal);
    }

    /** Signs an HS256 JWT from the given claims map (for tests and local tooling). */
    public static String signHs256(Map<String, Object> claims, String secret, ObjectMapper objectMapper) {
        try {
            String headerJson = objectMapper.writeValueAsString(Map.of("alg", "HS256", "typ", "JWT"));
            String payloadJson = objectMapper.writeValueAsString(claims);
            String signingInput = URL_ENCODER.encodeToString(headerJson.getBytes(StandardCharsets.UTF_8))
                    + "."
                    + URL_ENCODER.encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8));
            byte[] sig = hmacSha256(signingInput.getBytes(StandardCharsets.UTF_8),
                    secret.getBytes(StandardCharsets.UTF_8));
            return signingInput + "." + URL_ENCODER.encodeToString(sig);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to sign HS256 JWT", ex);
        }
    }

    private static boolean matchesAudience(JsonNode audNode, String expectedAudience) {
        if (audNode == null || audNode.isNull()) {
            return false;
        }
        if (audNode.isTextual()) {
            return expectedAudience.equals(audNode.asText());
        }
        if (audNode.isArray()) {
            for (JsonNode item : audNode) {
                if (item.isTextual() && expectedAudience.equals(item.asText())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String extractTenantId(JsonNode payload) {
        String tenant = payload.path("tenant_id").asText("").trim();
        if (tenant.isEmpty()) {
            tenant = payload.path("tid").asText("").trim();
        }
        return tenant.isEmpty() ? "default" : tenant;
    }

    private static List<String> extractVisibilityScopes(JsonNode payload) {
        Set<String> scopes = new LinkedHashSet<>();
        addArrayOrString(payload.get("visibility_scopes"), scopes);
        addArrayOrString(payload.get("roles"), scopes);
        addArrayOrString(payload.get("scope"), scopes);
        return new ArrayList<>(scopes);
    }

    private static void addArrayOrString(JsonNode node, Set<String> target) {
        if (node == null || node.isNull()) {
            return;
        }
        if (node.isArray()) {
            for (JsonNode item : node) {
                if (item.isTextual()) {
                    String trimmed = item.asText().trim();
                    if (!trimmed.isEmpty()) {
                        target.add(trimmed);
                    }
                }
            }
        } else if (node.isTextual()) {
            for (String token : node.asText().split("[\\s,]+")) {
                String trimmed = token.trim();
                if (!trimmed.isEmpty()) {
                    target.add(trimmed);
                }
            }
        }
    }

    private static byte[] hmacSha256(byte[] data, byte[] key) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALG);
            mac.init(new SecretKeySpec(key, HMAC_ALG));
            return mac.doFinal(data);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HmacSHA256 unavailable", ex);
        }
    }

    public record VerificationResult(
            Status status,
            McpPrincipal principal,
            String message) {

        public enum Status {
            OK,
            UNAUTHORIZED,
            FORBIDDEN
        }

        public static VerificationResult ok(McpPrincipal principal) {
            return new VerificationResult(Status.OK, principal, null);
        }

        public static VerificationResult unauthorized(String message) {
            return new VerificationResult(Status.UNAUTHORIZED, null, message);
        }

        public static VerificationResult forbidden(String message) {
            return new VerificationResult(Status.FORBIDDEN, null, message);
        }
    }
}
