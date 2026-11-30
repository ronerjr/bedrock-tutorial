package com.example.encurtador;

import com.bedrock.core.BedrockApp;
import com.bedrock.jdbc.BedrockJdbc;
import com.example.encurtador.controller.LinkController;
import com.example.encurtador.controller.RedirectController;
import com.example.encurtador.middleware.ApiKeyMiddleware;
import com.example.encurtador.repository.LinkRepository;
import com.example.encurtador.service.LinkService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Sobe o servidor de verdade e chama as rotas por HTTP. Os testes unitários do middleware não pegam
 * um bug importante: escrever uma resposta de erro sem lançar exceção não impede o handler de rodar.
 * Este teste pega esse caso, porque observa o status e o banco.
 */
class AuthIntegrationTest {

    @TempDir
    Path tmp;

    @Test
    void apiRejectsMissingOrWrongKeyAndCreatesNoLink() throws Exception {
        BedrockJdbc jdbc = BedrockJdbc.of("jdbc:sqlite:" + tmp.resolve("links.db"));
        jdbc.execute("CREATE TABLE IF NOT EXISTS links (hash TEXT PRIMARY KEY, original_url TEXT NOT NULL, clicks INTEGER DEFAULT 0)");

        try (BedrockApp app = BedrockApp.create(0)) {
            app.registerInstance(BedrockJdbc.class, jdbc);
            app.before(new ApiKeyMiddleware());
            app.bindControllers(LinkRepository.class, LinkService.class, LinkController.class, RedirectController.class);
            app.start();

            HttpClient client = HttpClient.newHttpClient();
            String base = "http://127.0.0.1:" + app.getPort();
            String body = "{\"url\":\"example.com\"}";

            HttpResponse<String> noKey = client.send(post(base + "/api/links", body), HttpResponse.BodyHandlers.ofString());
            assertEquals(401, noKey.statusCode(), "POST sem chave deve ser recusado");

            HttpResponse<String> wrongKey = client.send(post(base + "/api/links?key=errada", body), HttpResponse.BodyHandlers.ofString());
            assertEquals(401, wrongKey.statusCode(), "POST com chave errada deve ser recusado");

            HttpResponse<String> metricsNoKey = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/api/links/metrics/abc123")).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(401, metricsNoKey.statusCode(), "metrics sem chave deve ser recusado");

            long rows = jdbc.queryForObject("SELECT COUNT(*) FROM links", rs -> rs.getLong(1)).orElseThrow();
            assertEquals(0L, rows, "nenhum link pode ser criado por requisição recusada");

            HttpResponse<String> ok = client.send(post(base + "/api/links?key=chave-secreta-bedrock", body),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(201, ok.statusCode(), "com a chave certa, o link é criado");
        }
    }

    private static HttpRequest post(String url, String body) {
        return HttpRequest.newBuilder(URI.create(url))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
    }
}
