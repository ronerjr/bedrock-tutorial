package com.example.encurtador;

import com.bedrock.core.BedrockApp;
import com.bedrock.core.BedrockLogger;
import com.example.encurtador.controller.LinkController;
import com.example.encurtador.controller.RedirectController;
import com.example.encurtador.middleware.ApiKeyMiddleware;

import com.bedrock.jdbc.BedrockJdbc;

public class Application {
    public static void main(String[] args) {
        BedrockApp app = BedrockApp.create(8080);
        
        // 1. Configurar Banco de Dados
        BedrockJdbc jdbc = BedrockJdbc.of("jdbc:sqlite:links.db");
        jdbc.execute("CREATE TABLE IF NOT EXISTS links (hash TEXT PRIMARY KEY, original_url TEXT NOT NULL, clicks INTEGER DEFAULT 0)");
        
        // 2. Registrar dependência manual no IoC
        app.registerInstance(BedrockJdbc.class, jdbc);
        
        app.before(new ApiKeyMiddleware());
        app.bindControllers(
            com.example.encurtador.repository.LinkRepository.class,
            com.example.encurtador.service.LinkService.class,
            LinkController.class,
            RedirectController.class
        );
        app.start();
        
        BedrockLogger.info("Application",   "Encurtador de Links com Bedrock rodando na porta 8080!");
    }
}
