package com.lqx.ragmcp.mcp;

/**
 * Request-scoped holder for the verified {@link McpPrincipal}. Bound and cleared in
 * {@link McpAuthFilter}.
 */
public final class McpAuthContext {

    private static final ThreadLocal<McpPrincipal> CURRENT = new ThreadLocal<>();

    private McpAuthContext() {
    }

    public static void set(McpPrincipal principal) {
        CURRENT.set(principal);
    }

    public static McpPrincipal current() {
        return CURRENT.get();
    }

    public static void clear() {
        CURRENT.remove();
    }
}
