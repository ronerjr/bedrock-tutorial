# Módulo 07: WebSockets, quando a conexão fica aberta

Até o Módulo 06, cada requisição era uma troca completa: o cliente pergunta, o servidor responde, e a conexão
pode ser fechada. Um chat, um painel que atualiza sozinho ou um jogo precisam do contrário: uma conexão que
fica aberta, e mensagens que vão nos dois sentidos quando alguém tem algo a dizer.

Antes, o reconhecimento. O Spring tem suporte maduro a WebSocket. Você escreve um `WebSocketHandler`, ou usa
anotações do JSR-356, e o Spring Boot configura o servidor embutido. Para mensagens em salas e tópicos, há
STOMP sobre WebSocket, com broker próprio ou externo, e fallback para navegadores que não suportam WebSocket
(com SockJS). Esse conjunto cobre bem chat, notificações e colaboração em tempo real, e é uma escolha séria
para um sistema que vai crescer.

O Bedrock implementa o protocolo RFC 6455 por conta própria, sobre NIO, num servidor separado do HTTP. Não há
STOMP, nem fallback, nem broker. O que há é o handshake, os frames, o mapeamento de rotas com anotações e um
registro de sessões com `broadcast`. Isso é suficiente para estudar o mecanismo, e tem limites que vale conhecer
antes de usar em produção.

## Objetivos

- Ver o que muda quando a conexão fica aberta: ciclo de vida, sessão e o papel de cada evento.
- Entender por que o WebSocket do Bedrock roda numa porta separada do HTTP, e as consequências disso.
- Verificar a origem das conexões, e a autenticação que o `requireJwt` **não** faz sozinho.

## Passo 1: o ciclo de vida de uma sessão

Uma requisição HTTP tem um `Context` e um método que responde. Uma conexão WebSocket tem uma **sessão** e
três eventos principais:

| Evento | Quando acontece | Anotação no Bedrock |
|--------|-----------------|---------------------|
| Abertura | O handshake terminou e a conexão está pronta | `@OnOpen` |
| Mensagem | O cliente enviou um frame de texto | `@OnMessage` |
| Fechamento | A conexão foi encerrada, pelos dois lados | `@OnClose` |

Opcionalmente, `@OnError` trata falhas. A sessão (`BedrockWebSocketSession`) é o que você usa para responder:
`send(texto)`, `close(código, motivo)`, e `setAttribute`/`getAttribute` para guardar estado da conexão.

No Spring, a equivalência é o `WebSocketHandler` (`afterConnectionEstablished`, `handleTextMessage`,
`afterConnectionClosed`) ou os métodos `@OnOpen`, `@OnMessage` e `@OnClose` do JSR-356. A ideia é a mesma.

Um endpoint de eco, testado:

```java
@BedrockSocket("/ws/eco")
public static class Eco {
    @OnOpen
    public void onOpen(BedrockWebSocketSession s) { s.send("bem-vindo " + s.getId()); }

    @OnMessage
    public void onMessage(BedrockWebSocketSession s, String msg) { s.send("eco: " + msg); }
}
```

Registro, no `main`:

```java
app.register(Eco.class);
app.enableWebSockets(8081);
```

Testado: o cliente recebeu `bem-vindo <id>` ao conectar e `eco: oi` depois de enviar `oi`.

A anotação `@BedrockSocket` aceita `path` (ou `value`) e `subprotocols`. O scanner valida o endpoint no registro:
a classe precisa ser concreta, e cada evento só pode ter um método.

## Passo 2: uma porta separada

`enableWebSockets(8081)` abre um servidor NIO em outra porta. O HTTP continua no `HttpServer` do JDK, na porta
8080. Isso tem três consequências:

- **Dois servidores.** Um cliente que usa HTTP e WebSocket conecta em duas portas, e você precisa liberar as duas
  no firewall e no proxy.
- **Os middlewares do HTTP não passam pelo WebSocket.** Este é o ponto mais importante do módulo, e é o próximo
  passo.
- **`enableWebSockets` só pode ser chamado uma vez** por instância do `BedrockApp`. Uma segunda chamada lança
  `BedrockException`, com a orientação de que o método só pode ser chamado uma vez por instância. Isso está no
  código; não testei a chamada dupla.

Os limites do servidor são configuráveis, e os padrões estão no código: até 1024 conexões simultâneas (as
seguintes recebem 503), mensagens de até 1 MB, 10 segundos para o handshake e 5 minutos sem tráfego antes de a
conexão ser fechada. Desses números, só o timeout de inatividade foi testado, com `setTimeouts` em 3 segundos: a
conexão sem tráfego foi fechada perto dos 3 segundos. O cliente recebeu o código 1006, que indica fechamento sem
frame de encerramento, e o `@OnClose` não foi chamado nesse caso. Os outros números vêm do código-fonte.

## Passo 3: origem, o que o navegador manda

Navegadores enviam o cabeçalho `Origin` em todo handshake WebSocket. Isso impede que uma página de outro site
abra uma conexão com o seu servidor usando o navegador da vítima. O Bedrock aplica esta regra:

- Origem igual ao host do servidor: aceita.
- Origem explicitamente permitida com `allowOrigins(...)`: aceita.
- Qualquer outra origem: recusa com 403.
- Sem cabeçalho `Origin` (um cliente que não é navegador): aceita.

Testado, com um cliente Java que envia o cabeçalho escolhido:

| Origem enviada | Resultado |
|----------------|-----------|
| Nenhuma | Conectou |
| `https://evil.example` | Falha no handshake; o servidor responde 403, pelo código (o cliente Java só mostra a falha) |
| `https://app.exemplo.com`, configurada com `allowOrigins` | Conectou |
| `http://127.0.0.1:18112`, mesmo host | Conectou |

Repare no que a regra protege: ela impede que um site malicioso use o **navegador da vítima** como ponte. Ela não
autentica ninguém. Um cliente que não envia `Origin` (um script, um `curl`) passa sem restrição nenhuma.

## Passo 4: autenticação, o que o `requireJwt` não faz

Aqui está a parte que mais pede atenção. Os middlewares "before" do HTTP (`requireJwt`, `rateLimit`, o
`ApiKeyMiddleware` do encurtador) rodam só no pipeline HTTP. O endpoint WebSocket é tratado pelo servidor NIO, e
não passa por eles.

Testado, com o `requireJwt(secret, "/api/")` registrado e um endpoint em `/api/chat`:

- `GET /api/ping` sem token: **401**.
- Conexão WebSocket em `/api/chat` sem token: **conectou**, e o endpoint recebeu `chat aberto sem token`.

Ou seja: o prefixo `/api/` protege as rotas HTTP, e não protege o WebSocket com o mesmo caminho. O framework não
avisa sobre isso. Ele é consequência do desenho, em que cada protocolo entra por um caminho próprio, e você precisa
saber disso ao escrever um endpoint.

Por isso, a autenticação de WebSocket é código seu, feito no `@OnOpen`. Como a sessão não expõe os cabeçalhos
da requisição de handshake, o token precisa chegar por outro caminho. No exemplo, ele vem na query string:

```java
@BedrockSocket("/ws/seguro")
public static class Seguro {
    @OnOpen
    public void onOpen(BedrockWebSocketSession s) {
        String token = s.getQueryParam("token");
        try {
            Map<String, Object> claims = JwtCodec.verify(token == null ? "" : token, SECRET, Instant.now());
            s.send("autenticado sub=" + claims.get("sub"));
        } catch (BedrockAuthException e) {
            s.close(4401, "token invalido");
        }
    }
}
```

Testado:

| Conexão | Resultado |
|---------|-----------|
| Sem `token` | Fechada com código 4401 e motivo `token invalido` |
| `token` válido (HS256, dentro do prazo) | `autenticado sub=ana`, e a conexão segue |
| `token` assinado com outra chave | Fechada com 4401 |

Dois custos desse desenho:

- **A query string vai para logs.** O token aparece na URL do handshake, como a chave de API no Módulo 06. Se
  você usa esse padrão, use um token de vida curta, e não o mesmo que autentica as rotas HTTP.
- **A verificação acontece uma vez, no `@OnOpen`.** Depois disso, o que mantém a conexão é o seu código. Um token
  que expira enquanto a conexão está aberta não a fecha sozinho, a menos que você verifique de novo.

Uma alternativa é abrir a conexão sem autenticação, e exigir que o primeiro `@OnMessage` traga o token, fechando a
conexão se ele for inválido. Ela tira o token da URL. A verificação também acontece uma vez, nessa primeira mensagem.
Não testei essa alternativa.

Com `rateLimit` acontece o mesmo, pelo mesmo motivo: ele é um middleware HTTP. Não testei isso diretamente, mas
o mecanismo é o mesmo.

## Passo 5: falar com vários clientes

O registro de sessões (`getSessionRegistry()`) tem `broadcast(texto)`, `broadcast(texto, filtro)` e
`broadcastExcept(texto, idDoRemetente)`. Testado com uma sala de três clientes: quando um envia `ola a todos`,
os outros dois recebem `[sala de ef4c] ola a todos`, e o remetente não recebe a própria mensagem.

Isso resolve uma sala simples. O que o framework não tem são salas nomeadas, persistência de mensagens ou entrega
garantida para quem está desconectado. Se você precisa de algo disso, o código é seu.

## Comparação honesta

| | Spring (WebSocket + STOMP) | Bedrock |
|---|---|---|
| Protocolo | RFC 6455, com STOMP opcional | RFC 6455, sem STOMP |
| Porta | Mesma do HTTP, com a configuração do servidor embutido | Porta própria, `enableWebSockets(porta)` |
| Fallback para navegadores antigos | SockJS | Não tem |
| Mensagens em tópicos | Broker (simples em memória ou externo) | `broadcast` no registro de sessões |
| Autenticação no handshake | Interceptors e Spring Security integrados | Código seu no `@OnOpen` |
| Origem | Configurável (`setAllowedOrigins`) | `allowOrigins`, com regra de mesmo host |
| Limites | Configuráveis no servidor embutido | Conexões, tamanho de mensagem e timeouts, no código |

## Exercício

1. Conecte em `/api/chat` com e sem token, usando um endpoint que tenha o prefixo `/api/`. Antes de rodar, diga o
   que você espera do HTTP e do WebSocket. Depois compare.
2. Refaça o teste de origem com `http://localhost:8081` (outro nome para o mesmo host). Explique por que o
   resultado pode ser diferente do de `127.0.0.1`.
3. Mude o `@OnOpen` do endpoint seguro para guardar o `exp` com `setAttribute` e fechar a conexão quando o tempo
   passar, usando um `@OnMessage` que verifique o token de novo. Você decide o formato da mensagem.
4. Use `setTimeouts` no servidor WebSocket com um valor de 3 segundos de inatividade, e confirme que uma conexão
   sem tráfego é fechada. Observe o código que o cliente recebe e se o `@OnClose` é chamado. Depois diga o que
   mudaria no seu cliente real, que precisa reconectar quando a conexão cai.

## Próximo módulo

Os labs estão em [labs/](../labs/README.md). Eles são pequenos laboratórios sobre os internals que os módulos
mostraram: o [handshake WebSocket](../labs/lab-01-handshake/README.md), o
[ida e volta do JSON](../labs/lab-02-json-roundtrip/README.md) e a
[fila de saída do WebSocket](../labs/lab-03-fila-de-saida/README.md). Cada um roda sozinho, e você compara o que
vê com o que o texto prevê.
