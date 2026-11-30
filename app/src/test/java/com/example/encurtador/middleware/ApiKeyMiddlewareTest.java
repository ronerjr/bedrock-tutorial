package com.example.encurtador.middleware;

import com.bedrock.core.Context;
import com.bedrock.exception.BedrockAuthException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

public class ApiKeyMiddlewareTest {

    private ApiKeyMiddleware middleware;
    private Context ctx;

    @BeforeEach
    void setUp() {
        middleware = new ApiKeyMiddleware();
        ctx = mock(Context.class);
    }

    @Test
    void shouldBlockRequestToApiWithInvalidKey() throws Exception {
        when(ctx.path()).thenReturn("/api/links");
        when(ctx.queryParam("key")).thenReturn("invalid-key");
        when(ctx.pathParam("key")).thenReturn(null);

        // Bloquear = lançar. Escrever badRequest sem lançar não impede o handler de rodar.
        assertThrows(BedrockAuthException.class, () -> middleware.handle(ctx));
        verify(ctx, never()).badRequest(anyString());
    }

    @Test
    void shouldBlockRequestToApiWithMissingKey() throws Exception {
        when(ctx.path()).thenReturn("/api/links");
        when(ctx.queryParam("key")).thenReturn(null);
        when(ctx.pathParam("key")).thenReturn(null);

        assertThrows(BedrockAuthException.class, () -> middleware.handle(ctx));
        verify(ctx, never()).badRequest(anyString());
    }

    @Test
    void shouldAllowRequestToApiWithValidKeyInQuery() throws Exception {
        when(ctx.path()).thenReturn("/api/links");
        when(ctx.queryParam("key")).thenReturn("chave-secreta-bedrock");

        assertDoesNotThrow(() -> middleware.handle(ctx));
        verify(ctx, never()).badRequest(anyString());
    }
    
    @Test
    void shouldAllowRequestToApiWithValidKeyInPath() throws Exception {
        when(ctx.path()).thenReturn("/api/links/metrics/chave-secreta-bedrock/abc1234");
        when(ctx.queryParam("key")).thenReturn(null);
        when(ctx.pathParam("key")).thenReturn("chave-secreta-bedrock");

        assertDoesNotThrow(() -> middleware.handle(ctx));
        verify(ctx, never()).badRequest(anyString());
    }

    @Test
    void shouldAllowRequestToPublicRouteWithoutKey() throws Exception {
        when(ctx.path()).thenReturn("/go/hash12");

        assertDoesNotThrow(() -> middleware.handle(ctx));
        verify(ctx, never()).badRequest(anyString());
    }
}
