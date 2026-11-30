# Módulo 05: erros, do banco ao cliente

No Módulo 04, uma consulta com tabela inexistente virou `BedrockDatabaseException`, e o cliente recebeu um 500
genérico. Este módulo segue uma exceção desde o ponto em que ela é lançada até a resposta HTTP. A pergunta é a
mesma do Módulo 00, aplicada a erros: quem captura, quem decide o status, e quem decide o que o cliente vê?

O Spring Boot tem uma resposta bem completa para isso. Você escreve um `@ControllerAdvice` com métodos
`@ExceptionHandler`, retorna um `ResponseEntity` ou um `ProblemDetail` (o formato RFC 7807, já presente no Spring 6),
e o framework faz o resto. Há também o `ErrorController`, que cuida das respostas de erro que chegam fora dos
controllers, como a página de erro padrão e rotas inexistentes. Essa área é muito bem resolvida, e as opções de
configuração (`server.error.*`) cobrem bastante coisa. Vale conhecer antes de montar algo próprio.

O Bedrock tem uma versão pequena disso: um único método, `handleException`, e uma lista de handlers que você pode
ampliar com `onError`. Ele cabe numa tela e você consegue ler a ordem de decisão inteira.

## Objetivos

- Ver onde uma exceção é capturada e em que ordem o framework decide a resposta.
- Conhecer os status que o Bedrock produz, e o corpo de cada um.
- Entender o que o cliente vê, o que vai para o log, e o que `exposeErrorDetails(true)` muda.
- Escrever um handler próprio com `onError`, e prever o efeito da ordem de registro.

## Passo 1: onde a exceção é capturada

No `BedrockApp.start()`, o pipeline da requisição fica dentro de um `try`. Os middlewares "before", o handler,
os middlewares "after" e o `flush()` estão todos lá dentro. Uma exceção em qualquer um desses pontos cai no mesmo
`catch (Throwable e)`, que chama `handleException(ctx, e)`:

```java
} catch (Throwable e) {
    try {
        handleException(ctx, e);
        // ... middlewares "after" rodam aqui, com as exceções ignoradas
        ctx.flush();
    } catch (Exception ex) { ... }
}
```

Duas consequências:

- Uma exceção lançada por um middleware "before" (como o `ApiKeyMiddleware` do Módulo 00) interrompe o
  pipeline e segue direto para `handleException`. O handler do controller nem roda.
- No caminho de erro, os middlewares "after" são executados antes do `flush()`, então podem alterar a resposta
  (status, cabeçalhos, corpo). Testado: um "after" que adiciona `X-After` aparece na resposta de erro. Mas uma
  exceção lançada por eles é ignorada, e a resposta de erro sai mesmo assim.

No Spring, o equivalente é o `HandlerExceptionResolver`, que é chamado quando o controller lança uma exceção. A
diferença de desenho é que o Spring separa os resolvers em uma cadeia configurável, e o Bedrock tem um método só.

## Passo 2: a ordem de decisão

`handleException` decide nesta ordem. Testado: rodei cada caso num servidor de teste e confirmei o status e o corpo.

1. **Desembrulha `InvocationTargetException`.** Se a exceção veio de reflexão, o código usa a causa real.
2. **Handlers registrados com `onError`.** Para cada handler, na ordem de registro, o framework testa
   `handlerClass.isAssignableFrom(cause.getClass())`. O primeiro que casar responde, e o resto é ignorado.
3. **Exceções do framework**, nesta ordem: `BedrockAuthException` (401), `BedrockRateLimitedException` (429),
   `BedrockPayloadTooLargeException` (413), `BedrockValidationException` (400).
4. **Todo o resto:** 500, com um corpo genérico.

Resultados com a versão 3.0.0:

| Exceção lançada | Status | Corpo (resumo) |
|-----------------|--------|----------------|
| `BedrockValidationException` | 400 | problem JSON, com `parameter`, `invalidValue` e `action` |
| `BedrockAuthException` | 401 | problem JSON, com `detail` genérico; cabeçalho `Www-authenticate: Bearer error="invalid_token"` |
| `BedrockRateLimitedException(30)` | 429 | problem JSON com `retryAfterSeconds`; cabeçalho `Retry-after: 30` |
| `BedrockPayloadTooLargeException` (corpo acima de 1 MB) | 413 | problem JSON com `maxBytes` |
| `BedrockDatabaseException` | 500 | problem JSON genérico |
| `RuntimeException` qualquer | 500 | problem JSON genérico |
| `IllegalStateException` com `onError` registrado | 409 (do handler) | o que o handler escrever |

Repare no `BedrockAuthException`: o `detail` é sempre o mesmo texto genérico, mesmo que o motivo interno seja
"token expirado". O código explica o porquê no comentário: a razão diria a um atacante o que corrigir num token
forjado. O motivo continua no log, com o nível `WARN`.

Um ponto de atenção no próprio código: o comentário "2a. Oversized request body" está colado sobre o bloco de
`BedrockAuthException`, e o bloco de 413 vem depois. O comentário está errado, mas o comportamento está certo.

## Passo 3: o que o cliente vê, e o que vai para o log

Um `RuntimeException` com a mensagem `senha=123 em /etc/x` lançado num handler produz, com o padrão:

```
HTTP/1.1 500 Internal Server Error
{"type":"https://bedrock.dev/errors/internal-server-error","title":"Internal Server Error","status":500,
 "detail":"An unexpected error occurred."}
```

O log recebe a mensagem, mas **não** o stack trace (testado):

```
[ERROR] [HTTP-SERVER] Unhandled exception in request GET /boom: java.lang.RuntimeException: senha=123 em /etc/x
```

O log registra `cause.toString()`: a classe e a mensagem. Quem quer o stack trace precisa adicioná-lo ao log
dentro de um handler próprio, ou usar um `onError` que escreva o que precisar. Isso é uma escolha do framework:
o log fica legível, e o stack trace não sai nem para o cliente nem para o log.

Agora com `exposeErrorDetails(true)`, o mesmo `/boom` responde:

```
"detail":"senha=123 em /etc/x"
```

Para o `BedrockDatabaseException` do Módulo 04, o efeito é maior. O `detail` vira a mensagem completa, incluindo o
SQL que falhou:

```
"detail":"\n**************************************************************\n🦖 BEDROCK FATAL ERROR: ...
[Reason]: Database execution failed: [SQLITE_ERROR] no such table: nope
Failed Query: SELECT * FROM nope
...
```

Ou seja: com `exposeErrorDetails(true)`, o cliente vê a consulta. Isso pode ser útil em desenvolvimento, mas é
exatamente o tipo de informação que não deve sair de um servidor público. A opção existe para o desenvolvedor
decidir, e o padrão é não expor.

No Spring Boot, há configurações próprias para o corpo da resposta de erro (`server.error.*`). Confira quais
valores o seu projeto usa antes de depender de um comportamento padrão, porque eles mudaram ao longo das versões.

## Passo 4: um handler próprio com `onError`

`onError` registra uma função para um tipo de exceção:

```java
app.onError(IllegalStateException.class, (ctx, e) -> {
    ctx.status(409).json(Map.of("error", "conflito: " + e.getMessage()));
});
```

Testado: `GET /conflito` respondeu `409` com `{"error":"conflito: ja existe"}`.

A ordem importa, e ela segue a ordem de registro. O framework testa `isAssignableFrom`, então um handler para
`RuntimeException` captura também `BedrockAuthException`, `BedrockValidationException` e as outras, porque todas
estendem `RuntimeException`. Se você registrar um handler amplo antes do específico, o específico nunca roda.

Testado: com um `onError` para `RuntimeException` registrado antes do de `IllegalStateException`, `GET /conflito`
respondeu com o handler amplo, e o específico nunca rodou. O mesmo handler amplo também capturou
`BedrockAuthException`, então ele respondeu no lugar do 401. A ordem de registro decide, e o código está nas linhas
419 a 434 de `BedrockApp`.

Se o próprio handler lançar uma exceção, o framework registra `EXCEPTION-HANDLER` no log, trata a nova exceção como
erro comum e responde 500. Testado: um handler para `ArithmeticException` que lança `RuntimeException` resultou em
500 genérico, com as duas linhas no log.

## Passo 5: dois formatos de erro coexistem

Este é um ponto que o Bedrock ainda não resolveu, e que aparece no próprio encurtador. Veja as respostas:

| Caso | Status | Formato |
|------|--------|---------|
| Rota não mapeada (`GET /nada`) | 404 | `{"error":"Oops! Route GET /nada not mapped in Bedrock."}` |
| Link inexistente (`RedirectController`) | 404 | `{"error":"Link não encontrado"}` |
| `ctx.badRequest("Missing 'url'...")` no controller | 400 | `{"error":"..."}` |
| JSON malformado (parser) | 400 | problem JSON, com `parameter` e `action` |
| Exceção de validação lançada | 400 | problem JSON |

Os dois primeiros e o terceiro usam `ctx.notFound` e `ctx.badRequest`, que escrevem `{"error": ...}`. Os demais usam
o problem JSON. Um cliente que trata erros precisa lidar com os dois. Testado com `curl` nos casos acima.

O caminho correto, para um projeto maior, seria usar sempre o problem JSON: quem escreve o controller lança uma
exceção de validação, em vez de chamar `ctx.badRequest`. No encurtador, o controller ainda usa `ctx.badRequest`,
então o formato depende de onde o erro foi detectado.

## Passo 6: erros de banco e o que não está no framework

Pelo Módulo 04: qualquer `SQLException` vira `BedrockDatabaseException`, e o cliente recebe 500. O banco não é
tratado de forma especial. Se você precisa de um 409 quando uma chave única já existe, por exemplo, escreva um
handler para `BedrockDatabaseException` e decida pelo `getSqlState()` ou pelo `getErrorCode()`. Os códigos variam
por banco, então a verificação precisa saber qual banco está em uso.

O Bedrock também não tem:

- **Retentativa automática.** Se o banco estiver ocupado, a requisição falha. Quem decide repetir é o seu código.
- **Desfazer o que já foi gravado.** Como o Módulo 04 mostrou, sem transação, uma falha no meio de duas
  operações deixa a primeira gravada.
- **Um padrão para erros de domínio.** Não existe uma classe base para "conflito" ou "não encontrado". Você cria
  as suas, ou usa `ctx.notFound` e `ctx.badRequest`, como o encurtador faz.

## Comparação honesta

| | Spring Boot | Bedrock |
|---|---|---|
| Onde mapear exceções | `@ControllerAdvice` com `@ExceptionHandler`, em classes separadas | `onError`, no `BedrockApp` |
| Formato RFC 7807 | `ProblemDetail`, pronto | Problem JSON próprio, nas exceções do framework |
| Erros fora de controllers | `ErrorController` e a página de erro padrão | Não há; a rota não mapeada responde 404 com `{"error":...}` |
| Ordem de decisão | Cadeia de resolvers, com ordem configurável | Lista em ordem de registro, e um `if` por exceção do framework |
| Log com stack trace | Sim, por padrão | Não: só `cause.toString()` |
| Configuração de detalhes no cliente | `server.error.*` | `exposeErrorDetails(true)`, tudo ou nada |

## Exercício

1. Chame `GET /boom` com e sem `exposeErrorDetails(true)`. Compare o `detail` nos dois casos. Depois leia o log e
   confirme que o stack trace não aparece. Explique por que um desenvolvedor pode querer esse stack trace, e onde
   você o adicionaria.
2. Adicione um `onError` para `IllegalStateException` que responda 409, como no Passo 4. Confirme o status.
   Depois registre um `onError` para `RuntimeException` **depois** dele e rode `GET /conflito`. Qual handler
   responde agora? Escreva a previsão antes de rodar, e compare com o Passo 4.
3. Registre um `onError` para `RuntimeException` e chame `GET /auth`. Antes de rodar, diga se o cabeçalho
   `Www-authenticate` aparece. Confirme o resultado e explique por quê.
4. No encurtador, derrube a tabela `links` numa cópia do banco e chame `POST /api/links`. Confirme o status e o
   corpo. Depois use `exposeErrorDetails(true)` nessa cópia e veja o que muda. Não faça isso num banco que você
   usa de verdade.

## Próximo módulo

[Módulo 06: segurança, da chave de API ao JWT e ao limite de taxa](modulo-06.md). Vamos ver os limites da chave de
API do encurtador, o que `requireJwt` verifica num token, e como a ordem do limite de taxa muda o resultado.
