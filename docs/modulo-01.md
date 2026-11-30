# Módulo 01: uma rota, do JSON ao JSON

O Módulo 00 mostrou o caminho de uma requisição. Agora vamos segui-lo com uma requisição real: criar um link
encurtado. Em Spring Boot, isso seria um `@PostMapping` com um `@RequestBody`. Aqui vamos ver cada peça que o
Spring costuma fazer por você.

```bash
curl -i -X POST "http://127.0.0.1:8080/api/links?key=chave-secreta-bedrock" \
  -H "Content-Type: application/json" \
  -d '{"url":"github.com/ronerjr/bedrock-framework"}'
```

Resposta esperada:

```
HTTP/1.1 201 Created
Content-Type: application/json; charset=UTF-8

{"hash":"3f9a1c","shortUrl":"http://localhost:8080/go/3f9a1c"}
```

O hash muda a cada chamada. Vamos ver de onde ele vem e por onde o JSON passa até virar esse texto.

## Objetivos

- Ler uma rota com `@BedrockController` e `@BedrockPost`.
- Entender como o corpo JSON vira um objeto Java, e como a resposta volta a ser JSON.
- Comparar cada passo com o equivalente em Spring Boot, reconhecendo o que o Spring faz de graça.
- Saber por que o record `LinkRequest` não precisa de configuração extra, e o que mudou na 3.0 para POJOs.

## Passo 1: o registro no `Application`

```java
BedrockApp app = BedrockApp.create(8080);

app.before(new ApiKeyMiddleware());
app.bindControllers(
    LinkRepository.class,
    LinkService.class,
    LinkController.class,
    RedirectController.class
);
app.start();
```

`bindControllers` faz duas coisas:

1. **Registra as classes no contêiner de IoC.** O `BedrockContainer` cria cada bean e resolve as dependências
   pelo construtor. `LinkController` pede um `LinkService`, que pede um `LinkRepository`, que pede um
   `BedrockJdbc`, registrado antes com `registerInstance`. A ordem da lista não importa, porque cada classe é
   resolvida recursivamente a partir das suas dependências. Mas toda dependência precisa estar na lista: se
   faltar uma, o contêiner recusa a inicialização e diz qual classe falta.
2. **Lê as rotas.** Para cada classe anotada com `@BedrockController`, `bindController` percorre os métodos,
   procura `@BedrockGet`, `@BedrockPost` e os demais, e guarda cada um numa tabela de rotas.

No Spring Boot, o equivalente é o `@SpringBootApplication` fazendo varredura de pacotes (component scan) a
partir da classe principal, e o `RequestMappingHandlerMapping` lendo os `@RequestMapping` na inicialização.
O resultado é parecido: uma tabela `método + caminho → método Java`. A diferença é que o Spring encontra as
classes sozinho, e o Bedrock recebe a lista explícita. O Spring é mais prático para projetos grandes, porque
você não precisa lembrar de registrar cada classe. A lista explícita tem a vantagem de deixar claro o que está
registrado, o que ajuda quando você está aprendendo.

## Passo 2: a rota

```java
@BedrockController
public class LinkController {

    @BedrockPost("/api/links")
    public void create(Context ctx) {
        LinkRequest req = ctx.bodyAs(LinkRequest.class);

        if (req == null || req.url() == null || req.url().isEmpty()) {
            ctx.badRequest("Missing 'url' in JSON body");
            return;
        }

        String originalUrl = req.url().startsWith("http") ? req.url() : "https://" + req.url();
        String hash = linkService.createShortLink(originalUrl);

        ctx.created(Map.of(
            "hash", hash,
            "shortUrl", "http://localhost:8080/go/" + hash
        ));
    }
}
```

Repare no que não aparece aqui: nenhum objeto de requisição injetado e nenhum objeto de resposta. O método
recebe só o `Context` e devolve `void`. A resposta é escrita chamando `ctx.created(...)` ou
`ctx.badRequest(...)`. Esse é o padrão de buffer do `Context`: os métodos guardam o status e o corpo, e o
`flush()` do Módulo 00 escreve na rede.

| Bedrock | Spring Boot |
|---------|-------------|
| `@BedrockPost("/api/links")` | `@PostMapping("/api/links")` |
| `void create(Context ctx)` | `ResponseEntity<Map<...>> create(@RequestBody LinkRequest req)` |
| `ctx.bodyAs(LinkRequest.class)` | `@RequestBody LinkRequest req` |
| `ctx.created(body)` | `ResponseEntity.status(201).body(body)` |
| `ctx.badRequest("...")` | `ResponseEntity.badRequest().body("...")` |

No Spring, o framework lê o corpo e entrega o objeto pronto no parâmetro. Isso é muito confortável no dia a dia,
e é a principal coisa que você ganha com a anotação. No Bedrock, a leitura acontece quando você chama
`bodyAs`. Isso torna explícito quando o corpo é lido, e explica por que ele só pode ser lido uma vez: o
`Context` guarda o stream da requisição, e uma segunda leitura não encontra mais nada.

## Passo 3: o corpo JSON vira um objeto

`ctx.bodyAs(LinkRequest.class)` faz duas coisas:

1. Lê o corpo como texto UTF-8, com limite de 1 MB (`Context.MAX_BODY_BYTES`). Acima disso, a resposta é 413, e
   o corpo nem chega a ser interpretado.
2. Chama `BedrockJson.fromJson`, um parser escrito no próprio projeto, sem Jackson nem Gson. Ele é estrito:
   rejeita zero à esquerda, escapes inválidos, caracteres de controle e lixo depois do JSON. Qualquer erro vira
   `BedrockValidationException`, que o framework converte em 400. Por exemplo, `{"url":01}` responde 400 com
   `Malformed JSON number '01': leading zeros are not allowed`, e `{"url":"a\qb"}` responde 400 com
   `invalid escape sequence '\q'`.

O Spring Boot usa o Jackson, que é maduro, rápido e cheio de recursos (anotações, módulos, formatos de data).
Escrever um parser próprio não é melhor, e o Jackson é uma escolha muito boa. O motivo de termos um parser aqui
é didático: dá para ler inteiro e ver as regras de aceitação.

`LinkRequest` é um record:

```java
public record LinkRequest(String url) {}
```

Records são o caso mais simples de binding. O parser chama o construtor canônico com os valores do JSON, e
nada mais. Um campo que não está no record não é lido, o que impede um cliente de enviar
`{"url":"...","clicks":999999}` e sobrescrever um campo interno. No Spring Boot 3.2, o `ObjectMapper` configurado automaticamente desabilita
`DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES`, então campos desconhecidos são ignorados por padrão. O guia
de referência (seção "Customize the Jackson ObjectMapper") diz isso e mapeia os recursos do Jackson para
`spring.jackson.deserialization.<feature_name>`, o que dá a chave `spring.jackson.deserialization.fail-on-unknown-properties`
para ligar a verificação de novo. No Spring Boot 4, que usa o Jackson 3, o padrão pode ser outro: confira a versão que você usa.

**Uma mudança na 3.0.** Até a 2.x, o parser também preenchia POJOs (classes com construtor vazio e setters).
Na 3.0, isso só acontece se a classe tiver `@BedrockBindable`. A intenção é que você decida, de forma
explícita, quais campos o cliente pode controlar. Sem a anotação, o framework recusa o binding e explica o
motivo. O encurtador usa um record porque ele não exige essa decisão.

## Passo 4: a resposta

`ctx.created(Map.of(...))` só guarda `201` e o mapa. Quem transforma o mapa em JSON é o `flush()`, com
`BedrockJson.toJson`. A ordem dos campos não é garantida: `Map.of` não tem ordem definida, então o JSON pode
sair com os campos em outra ordem. Se a ordem importar para o cliente, use `LinkedHashMap`. Aqui não importa.

O `Content-Type` sai como `application/json; charset=UTF-8`. Esse valor vem de `contentType` no `Context`, e é
trocado para `text/html` no `RedirectController`, que devolve uma página de redirecionamento.

## Passo 5: o caminho de erro

Teste o caso sem `url`:

```bash
curl -i -X POST "http://127.0.0.1:8080/api/links?key=chave-secreta-bedrock" \
  -H "Content-Type: application/json" \
  -d '{}'
```

A resposta é `400` com `{"error":"Missing 'url' in JSON body"}`. Esse é o `ctx.badRequest(...)` do controller.
Agora teste um JSON quebrado:

```bash
curl -i -X POST "http://127.0.0.1:8080/api/links?key=chave-secreta-bedrock" \
  -H "Content-Type: application/json" \
  -d '{"url":'
```

Esse `400` vem de outro lugar. O parser lança `BedrockValidationException` antes de o método do controller
ser chamado, e `handleException` monta a resposta. Ela tem o formato de problema do Bedrock, com `type`,
`title`, `status`, `detail` (o motivo), `parameter` e, quando houver, `action` com a orientação de correção.
Os dois casos usam o mesmo código HTTP, mas com corpos diferentes, e isso é intencional: o cliente recebe o
motivo. Erros inesperados (500) não vazam detalhes, a menos que `exposeErrorDetails(true)` esteja ligado.

No Spring Boot, o mesmo papel costuma ser de um `@ControllerAdvice` com `@ExceptionHandler`, ou do
`ProblemDetail` nas versões recentes. Essa é uma das áreas em que o Spring oferece muita coisa pronta, e vale
conhecer antes de montar algo próprio.

## Passo 6: a rota de redirecionamento

`RedirectController` usa `@BedrockGet("/go/{hash}")`. As chaves definem um parâmetro de caminho, e
`ctx.pathParam("hash")` devolve o valor. O roteador casa `/go/3f9a1c` com esse padrão e preenche `pathParams`
antes de chamar o handler.

Duas regras do roteador valem saber:

- **Caminho cru.** O roteador casa com `getRawPath()`, e não com o caminho decodificado. Assim, `%2F` não vira
  `/` e não cria um segmento a mais.
- **Rotas duplicadas são erro.** Se duas rotas tiverem o mesmo método e o mesmo padrão, o framework lança
  `BedrockException` na inicialização. O conflito aparece ao subir a aplicação, e não numa requisição.

## Exercício

1. Crie um link com a URL `https://example.com`. Confirme que o controller não acrescenta outro prefixo, e
   explique por que `startsWith("http")` deixa passar `https://`.
2. Faça o `POST` com `{"url":"x.com","clicks":999}` e depois consulte o endpoint de métricas com o hash
   devolvido. O record ignora `clicks`, então o valor precisa ser `0`, não `999`. Para ver a tabela direto no
   banco, use o `python3` (o `sqlite3` de linha de comando não vem instalado por padrão):
   `python3 -c "import sqlite3; print(sqlite3.connect('links.db').execute('select * from links').fetchall())"`
3. Troque o status de criação para `200` (`ctx.ok(...)`) e rode `mvn test`. Qual teste falha? Ele verifica o
   status ou o corpo? Desfaça a mudança depois.
4. Leia `RedirectControllerTest`. Ele chama o controller direto, sem subir o servidor. Escreva uma frase
   explicando por que isso é possível.

## Próximo módulo

O Módulo 02 vai tratar do JSON por dentro: o parser, o que é aceito e o que é rejeitado, e por que a 3.0 exige
`@BedrockBindable` para POJOs.
