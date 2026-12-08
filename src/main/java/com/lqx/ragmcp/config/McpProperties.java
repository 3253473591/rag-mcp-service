package com.lqx.ragmcp.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * MCP transport credentials and JWT verification settings.
 *
 * <p>Supports HMAC-SHA256 JWT verification with mandatory {@code aud} (Token Audience) and
 * {@code exp} checks. Static bearer token ({@code app.mcp.auth-token}) can be enabled via
 * {@code app.mcp.allow-static-token} for local development and legacy tests; in production set
 * {@code allow-static-token=false} and configure {@code jwt-secret} + {@code jwt-audience}.
 * If neither JWT nor static token is configured, every {@code /mcp} request fails closed (401).</p>
 */
@ConfigurationProperties(prefix = "app.mcp")
public class McpProperties {

    private String authToken = "";
    private boolean allowStaticToken = true;
    private String jwtSecret = "";
    private String jwtAudience = "rag-mcp-service";
    private String jwtIssuer = "";
    private long jwtClockSkewSeconds = 30L;

    public String getAuthToken() {
        return authToken;
    }

    public void setAuthToken(String authToken) {
        this.authToken = authToken == null ? "" : authToken;
    }

    public boolean isAllowStaticToken() {
        return allowStaticToken;
    }

    public void setAllowStaticToken(boolean allowStaticToken) {
        this.allowStaticToken = allowStaticToken;
    }

    public String getJwtSecret() {
        return jwtSecret;
    }

    public void setJwtSecret(String jwtSecret) {
        this.jwtSecret = jwtSecret == null ? "" : jwtSecret;
    }

    public String getJwtAudience() {
        return jwtAudience;
    }

    public void setJwtAudience(String jwtAudience) {
        this.jwtAudience = jwtAudience == null ? "" : jwtAudience.trim();
    }

    public String getJwtIssuer() {
        return jwtIssuer;
    }

    public void setJwtIssuer(String jwtIssuer) {
        this.jwtIssuer = jwtIssuer == null ? "" : jwtIssuer.trim();
    }

    public long getJwtClockSkewSeconds() {
        return jwtClockSkewSeconds;
    }

    public void setJwtClockSkewSeconds(long jwtClockSkewSeconds) {
        this.jwtClockSkewSeconds = Math.max(0L, jwtClockSkewSeconds);
    }
}
