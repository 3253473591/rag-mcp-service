package com.lqx.ragmcp.mcp;

import java.util.List;

/**
 * Verified caller identity extracted at the MCP HTTP gate.
 *
 * <p>Deliberately omits the raw Bearer token so downstream services and tools can never forward or
 * pass through upstream credentials (no Token Passthrough).</p>
 */
public record McpPrincipal(
        String subject,
        String tenantId,
        List<String> visibilityScopes,
        String tokenFingerprint,
        boolean jwtAuthenticated) {

    public McpPrincipal {
        visibilityScopes = visibilityScopes == null ? null : List.copyOf(visibilityScopes);
    }
}
