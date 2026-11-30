package com.example.encurtador.middleware;

import com.bedrock.core.Middleware;
import com.bedrock.core.Context;
import com.bedrock.exception.BedrockAuthException;

public class ApiKeyMiddleware implements Middleware {
    
    private static final String API_KEY = "chave-secreta-bedrock";

    @Override
    public void handle(Context ctx) throws Exception {
        if (ctx.path().startsWith("/api/")) {
            String key = ctx.queryParam("key");
            
            // Suporte para o BedrockPlayground ler a chave direto da URL
            if (key == null || key.isEmpty()) {
                key = ctx.pathParam("key");
            }

            // Lançar a exceção é o que para a requisição. Escrever uma resposta de erro com ctx.badRequest(...)
            // não para nada: o handler rodaria depois e sobrescreveria o status (ver docs/modulo-00.md).
            if (key == null || !key.equals(API_KEY)) {
                throw new BedrockAuthException("Invalid or missing API key.");
            }
        }
    }
}
