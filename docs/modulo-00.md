# Módulo 00: o que acontece entre o navegador e o seu método

Se você já usa Spring Boot, você sabe escrever uma API em poucos minutos: `@RestController`, `@GetMapping`,
e a aplicação sobe. Este tutorial parte disso. A pergunta é: o que acontece entre o navegador e o seu método,
e como seria se você tivesse que fazer tudo isso à mão?

Este módulo não escreve código novo. Ele roda o encurtador, observa o caminho de uma requisição e prepara o
vocabulário dos próximos.

## Objetivos

- Rodar a aplicação e os testes.
- Identificar os quatro trabalhos que um servidor faz a cada requisição.
- Ver onde o Spring Boot faz cada um desses trabalhos, e onde o Bedrock faz.

## O que o Spring Boot faz muito bem

Antes de tudo, vale dizer o que o Spring Boot resolve, porque é muito:

- **Ecossistema.** Spring Security, Spring Data, Actuator, observabilidade, integração com quase tudo o que
  uma empresa usa. Não existe equivalente no Bedrock, e não é o objetivo dele ter.
- **Maturidade.** Muitos anos rodando em produção, em equipes e escalas diferentes, com os casos de borda
  já encontrados e resolvidos por milhares de pessoas.
- **Autoconfiguração.** Você adiciona uma dependência e a maior parte já funciona com padrões sensatos.
  Essa "mágica" é intencional: ela deixa a equipe focar no domínio.
- **Testes.** Os testes com slices (`@WebMvcTest`, `@DataJpaTest`) permitem testar camadas isoladas com pouca
  configuração.

O que o Bedrock faz aqui é uma fatia pequena dessas ideias, escrita de forma que dê para ler inteira. Quando o
Spring esconde um detalhe, o Bedrock às vezes mostra. Quando o Spring resolve um problema que o Bedrock nem
tenta resolver, a resposta certa é usar o Spring. Este tutorial serve para entender o que está por baixo dos
dois, não para escolher um deles.

## Os quatro trabalhos de um servidor

A cada requisição, um servidor HTTP precisa resolver quatro coisas:

1. **Escutar** uma porta e aceitar conexões TCP.
2. **Interpretar** a requisição: método (`GET`, `POST`), caminho (`/go/abc123`), cabeçalhos e corpo.
3. **Decidir** qual código responde a essa combinação de método e caminho (roteamento).
4. **Escrever** a resposta: status, cabeçalhos e corpo.

No dia a dia, com Spring Boot, você escreve quase só a parte 3 e a lógica de negócio. As outras três são
feitas por componentes que você não precisa ver. Isso é um ganho enorme de produtividade. O custo é que, quando
algo sai do esperado, você precisa saber onde procurar.

## Onde cada trabalho acontece

| Trabalho | Spring Boot | Bedrock |
|----------|-------------|---------|
| Subir o servidor | `SpringApplication.run(...)`, com um servidor embutido (Tomcat) configurado por autoconfiguração | `BedrockApp.create(8080)`, sobre o `HttpServer` que já vem no JDK |
| Registrar rotas | `@RestController` e `@GetMapping`, lidos pelo `RequestMappingHandlerMapping` | `@BedrockController` e `@BedrockGet`, lidos por reflexão em `bindController` |
| Injeção de dependência | Contêiner do Spring, com `@Service`, `@Repository` e varredura de pacotes | `BedrockContainer`, com `@BedrockComponent`, e a lista de classes é explícita |
| Interceptar a requisição | `Filter` e `HandlerInterceptor` | `Middleware` (antes do handler) e `AfterMiddleware` (depois) |
| Threads | Pool de threads do servidor, com virtual threads como opção | Um executor de virtual threads, uma por requisição |
| Dependências de runtime | Várias, mas gerenciadas pelo starter | Nenhuma além do JDK 21 |

Repare que as linhas da tabela se correspondem, mas nem sempre com a mesma profundidade. O Tomcat do Spring
oferece muito mais opções de configuração de conexões e threads, e um conjunto maior de recursos prontos para
produção, do que o `HttpServer` do JDK. Essa é uma diferença real, e não um detalhe.

## O caminho de uma requisição no Bedrock

Quando você chama `app.start()`, o framework cria um `HttpServer` e registra um único contexto `/`. Toda
requisição chega nesse contexto e segue o mesmo caminho, implementado em `BedrockApp.start()`:

```
requisição HTTP
   │
   ▼
new Context(exchange, pathParams)        ← envolve o HttpExchange do JDK
   │
   ▼
middlewares "before" (ex.: ApiKeyMiddleware)
   │  rodam em sequência. Uma exceção lançada aqui interrompe o fluxo.
   │  Escrever uma resposta no Context NÃO interrompe (ver o caso de estudo abaixo)
   ▼
router.findHandler(método, caminho)      ← casa com as rotas e preenche pathParams
   │
   ├── achou → handler (seu método do controller)
   └── não achou → 404 "Route ... not mapped in Bedrock."
   │
   ▼
middlewares "after"
   │
   ▼
ctx.flush()                              ← só aqui os bytes saem pela rede
```

Dois detalhes valem atenção:

- **O `Context` não escreve na rede.** `ctx.ok(...)` só guarda o status e o corpo. Quem escreve é o `flush()`,
  no fim do pipeline. Por isso um middleware "after" consegue alterar cabeçalhos antes da resposta sair.
- **Erros viram respostas.** Se o handler lançar exceção, `handleException` converte o erro em HTTP: 400 para
  validação, 401 para autenticação, 413 para corpo grande demais, 429 para limite de taxa, e 500 para o resto
  (sem detalhes, a menos que você ligue `exposeErrorDetails(true)`).

No Spring, o equivalente de "interromper a cadeia" também é uma decisão explícita de quem escreve o filtro:
um `Filter` só deixa a requisição seguir se chamar `chain.doFilter(...)`. Um `HandlerInterceptor` interrompe se
`preHandle` retornar `false`, mas quem escreve a resposta de erro é o próprio interceptor: o Spring não a
escreve por ele. Os filtros rodam antes dos interceptors. São mecanismos diferentes, mas a pergunta é a mesma
em qualquer framework: quem decide que a requisição para, e quem escreve a resposta?

## Rodando o encurtador

```bash
cd app
mvn test
```

Você deve ver `Tests run: 16, Failures: 0, Errors: 0`. Só o `AuthIntegrationTest` sobe o servidor. Os demais
chamam controllers, serviços e middlewares direto, com o `Context` simulado. Isso mostra uma virtude do desenho:
a lógica não depende do servidor para ser testada.

Para subir o servidor, rode a classe `Application` pela sua IDE. Se preferir o terminal, o plugin `exec` não
vem declarado no POM, então o comando abaixo depende de o Maven baixar o plugin na hora:

```bash
cd app
mvn -q compile exec:java -Dexec.mainClass=com.example.encurtador.Application
```

Depois, em outro terminal:

```bash
curl -i http://127.0.0.1:8080/go/naoexiste
```

Você deve receber `404` com `{"error":"Link não encontrado"}`. Isso é o `RedirectController` respondendo, e não o
roteador dizendo que a rota não existe. Essa diferença é o assunto do Módulo 01.

## Caso de estudo: a chave de API que não bloqueava nada

Este bug apareceu durante a revisão do próprio encurtador. Ele é útil porque mostra a pergunta da seção anterior
em ação: quem decide que a requisição para?

Com o servidor rodando na versão anterior à correção:

```bash
# chave errada: deveria ser recusada, mas o link é criado
curl -i -X POST "http://127.0.0.1:8080/api/links?key=errada" \
  -H "Content-Type: application/json" -d '{"url":"x.com"}'
# HTTP/1.1 201 Created

# sem chave nenhuma, o metrics também responde 200
curl -i "http://127.0.0.1:8080/api/links/metrics/96f12d"
# HTTP/1.1 200 OK
```

A causa está em duas partes que se combinam:

1. O `ApiKeyMiddleware` fazia `ctx.badRequest(...)` e `return`. Isso só **escreve** uma resposta de erro no
   `Context`. Não lança exceção, e o middleware não tem como parar o pipeline.
2. O `BedrockApp.start()` roda os middlewares "before" em sequência e depois chama o handler de qualquer forma.
   O handler `create` chamava `ctx.created(...)`, que sobrescreveu o 400 com 201. A resposta de erro sumiu.

A correção foi trocar a escrita por uma exceção. O middleware agora lança `BedrockAuthException`, que o
framework converte em 401, e o mesmo `curl` passa a responder `401`, sem criar nenhum link.

**De quem é a responsabilidade?** Principalmente do app, que usou `badRequest` como se fosse uma barreira. Mas
a documentação do `Middleware` não deixa explícito que uma resposta escrita precisa ser seguida de uma exceção,
e o framework roda o handler sem avisar. O `requireJwt`, que já vem no framework, usa a forma certa (lança
`BedrockAuthException`). Se o framework deve parar a cadeia sozinho quando há uma resposta escrita, isso é uma
decisão de design em aberto.

**Por que os testes não pegaram antes:** o `ApiKeyMiddlewareTest` verificava que `badRequest` era chamado, não
que a requisição era bloqueada. Quem cobre o bug agora é o `AuthIntegrationTest`, que sobe o servidor e confere o
status e o banco. Se a versão antiga voltar, esse teste falha com `expected: <401> but was: <201>`.

## Nota sobre o README do app

O `app/README.md` descrevia uma versão anterior do encurtador: cabeçalho `X-API-KEY`, rota de métricas com o
hash antes de `/metrics` e repositório em memória. Ele foi atualizado e descreve a API atual:

| Versão antiga do README | Código atual |
|-------------------------|--------------|
| Cabeçalho `X-API-KEY` | Lê a chave do query param `?key=` (`ApiKeyMiddleware`) |
| `GET /api/links/{hash}/metrics` | `GET /api/links/metrics/{hash}` (`LinkController`) |
| Repositório em memória (`ConcurrentHashMap`) | SQLite, via `BedrockJdbc` (`Application`) |

## Exercício

1. Rode `mvn test` e confirme os 16 testes.
2. Antes de olhar a correção, explique por que `ctx.badRequest(...)` seguido de `return` não impede o handler de
   rodar. Depois compare com a sua explicação: o middleware lança `BedrockAuthException`, e o `BedrockApp`
   converte em 401.
3. Pense no Spring: num `Filter`, por que escrever a resposta de erro e não chamar `chain.doFilter(...)` é
   diferente de escrever a resposta de erro e chamar `chain.doFilter(...)`? Escreva sua hipótese antes de
   procurar a resposta na documentação do Servlet. Depois compare com o que acontece no Bedrock.
4. Em `BedrockApp.start()`, encontre a linha que chama `ctx.flush()` e a linha que chama os middlewares "after".
   Confirme que o flush vem por último.

## Próximo módulo

[Módulo 01: a primeira rota](modulo-01.md). Vamos seguir uma requisição de `POST /api/links` do começo ao fim,
do JSON que chega até o JSON que volta.
