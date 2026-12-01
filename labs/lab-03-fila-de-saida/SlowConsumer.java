import com.bedrock.core.BedrockApp;
import com.bedrock.core.ws.annotation.BedrockSocket;
import com.bedrock.core.ws.annotation.OnMessage;
import com.bedrock.core.ws.annotation.OnOpen;
import com.bedrock.core.ws.server.BedrockWebSocketSession;
import com.bedrock.core.ws.server.WebSocketSessionRegistry;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Lab 03: a fila de saída de cada sessão e o consumidor lento.
 *
 * Três clientes:
 *   - remetente: envia "flood N TAMANHO" e o servidor transmite N mensagens a todos;
 *   - leitor rápido: lê tudo;
 *   - leitor lento: faz o handshake e nunca lê. Os bytes ficam parados no socket.
 *
 * O que observar: o remetente volta logo (send não espera a rede), o leitor rápido recebe tudo,
 * e o leitor lento é descartado quando a fila da sessão enche (1024 quadros).
 */
public class SlowConsumer {

    @BedrockSocket("/fluxo")
    public static class Flood {
        static WebSocketSessionRegistry registry;

        @OnOpen
        public void onOpen(BedrockWebSocketSession s) { }

        @OnMessage
        public void onMessage(BedrockWebSocketSession s, String msg) {
            String[] p = msg.split(" ");
            if (!p[0].equals("flood")) return;
            int n = Integer.parseInt(p[1]);
            int tamanho = Integer.parseInt(p[2]);
            String carga = "x".repeat(tamanho);
            long t0 = System.nanoTime();
            for (int i = 0; i < n; i++) {
                registry.broadcast(i + ":" + carga);
            }
            System.out.println("laço do broadcast no servidor: " + (System.nanoTime() - t0) / 1_000_000 + " ms");
        }
    }

    public static void main(String[] args) throws Exception {
        int n = args.length > 0 ? Integer.parseInt(args[0]) : 3000;
        int tamanho = args.length > 1 ? Integer.parseInt(args[1]) : 16 * 1024;

        BedrockApp app = BedrockApp.create(0);
        app.register(Flood.class);
        app.enableWebSockets(0);
        app.start();
        Flood.registry = app.getWebSocketServer().getSessionRegistry();
        int port = app.getWebSocketPort();
        String url = "ws://127.0.0.1:" + port + "/fluxo";

        // Leitor lento: handshake e depois silêncio
        Socket lento = new Socket("127.0.0.1", port);
        OutputStream out = lento.getOutputStream();
        out.write(("GET /fluxo HTTP/1.1\r\nHost: 127.0.0.1:" + port + "\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                + "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\nSec-WebSocket-Version: 13\r\n\r\n")
                .getBytes(StandardCharsets.US_ASCII));
        out.flush();
        InputStream in = lento.getInputStream();
        StringBuilder cabecalho = new StringBuilder();
        while (!cabecalho.toString().endsWith("\r\n\r\n")) cabecalho.append((char) in.read());
        System.out.println("leitor lento conectado: " + cabecalho.substring(0, cabecalho.indexOf("\r\n")));

        // Leitor rápido e remetente
        AtomicInteger recebidas = new AtomicInteger();
        WebSocket rapido = HttpClient.newHttpClient().newWebSocketBuilder()
                .buildAsync(URI.create(url), new WebSocket.Listener() {
                    public CompletionStage<?> onText(WebSocket w, CharSequence d, boolean last) {
                        if (last) recebidas.incrementAndGet();
                        w.request(1);
                        return null;
                    }
                }).get();
        WebSocket remetente = HttpClient.newHttpClient().newWebSocketBuilder()
                .buildAsync(URI.create(url), new WebSocket.Listener() {}).get();

        System.out.println("registro antes: " + Flood.registry.size() + " sessões");
        remetente.sendText("flood " + n + " " + tamanho, true).get();
        // Dá tempo para o servidor enfileirar e para os leitores receberem
        Thread.sleep(3000);
        System.out.println("leitor rápido recebeu " + recebidas.get() + " de " + n + " mensagens");
        System.out.println("sessões no fim: " + Flood.registry.size() + " (remetente + leitor rápido + leitor lento = 3 se ninguém caiu)");

        lento.close();
        rapido.abort();
        remetente.abort();
        System.exit(0);
    }
}
