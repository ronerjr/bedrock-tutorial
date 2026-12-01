import com.bedrock.core.BedrockApp;
import com.bedrock.core.ws.annotation.BedrockSocket;
import com.bedrock.core.ws.annotation.OnMessage;
import com.bedrock.core.ws.annotation.OnOpen;
import com.bedrock.core.ws.server.BedrockWebSocketSession;

/** Servidor de eco mínimo para o Lab 01. HTTP em porta livre (não é usado); WebSocket na porta dada por argumento. */
public class EcoServer {

    @BedrockSocket("/ws/eco")
    public static class Eco {
        @OnOpen
        public void onOpen(BedrockWebSocketSession s) {
            s.send("bem-vindo");
        }

        @OnMessage
        public void onMessage(BedrockWebSocketSession s, String msg) {
            s.send("eco: " + msg);
        }
    }

    public static void main(String[] args) throws Exception {
        int wsPort = Integer.parseInt(args[0]);
        BedrockApp app = BedrockApp.create(0); // HTTP em porta livre: o lab só usa o WebSocket
        app.register(Eco.class);
        app.enableWebSockets(wsPort);
        app.start();
        Thread.sleep(Long.MAX_VALUE);
    }
}
