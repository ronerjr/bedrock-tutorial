# Módulo 06: segurança, da chave de API ao JWT e ao limite de taxa

Até aqui, a única barreira do encurtador é a chave de API do Módulo 00. Ela funciona, mas tem limites que só
aparecem quando você pensa em quem mais pode ver a requisição. Este módulo mostra três mecanismos: a chave de API,
um JWT assinado com HS256 e um limite de taxa por cliente. Para cada um, vemos o que o Bedrock verifica, o que
ele deixa para você, e como a ordem dos middlewares muda o resultado.

Antes, o reconhecimento. O Spring Security é uma das partes mais completas do Spring. Ele monta uma cadeia de
filtros, traz autenticação por formulário, OAuth2 e OpenID Connect, validação de JWT contra chaves públicas (JWK),
codificadores de senha como BCrypt, proteção contra CSRF, CORS, e autorização por método (`@PreAuthorize`). É
um domínio grande, com anos de revisão de segurança por muita gente. Para qualquer sistema que guarda senhas de
usuários ou aceita login de terceiros, o caminho certo é ele, não um código caseiro.

O Bedrock aqui tem três peças pequenas: `requireJwt`, `rateLimit` e a chave do encurtador. Não há login, não há
senha, não há revogação de token, e não há CORS. O objetivo é mostrar como essas peças funcionam por dentro.

## Objetivos

- Entender por que a chave de API no query string tem riscos, e o que o encurtador ainda faz com ela.
- Ver o que `requireJwt` verifica num token, e as rejeições que o framework testa.
- Ver como o limite de taxa conta requisições, e por que a ordem dos middlewares muda o resultado.

## Passo 1: a chave de API, e o que ela não protege

O `ApiKeyMiddleware` do encurtador (Módulo 00) confere `?key=` em todas as rotas que começam com `/api/`. A
chave fica no código:

```java
private static final String API_KEY = "chave-secreta-bedrock";
```

Ela tem três limites:

- **Vai para a URL.** Como `?key=...` faz parte do caminho da requisição, ela costuma aparecer em logs de acesso
  de proxies e servidores, no histórico do navegador e em ferramentas de monitoramento. Um cabeçalho como
  `Authorization` tem menos desses vazamentos, embora também possa aparecer em logs se alguém configurar assim.
- **É uma senha compartilhada.** Quem tem a chave tem acesso total, e não há como saber quem usou. Revogar exige
  trocar a chave para todo mundo.
- **Está no código-fonte.** Quem lê o repositório lê a chave. Para estudo, tudo bem. Em produção, a chave vem de
  uma variável de ambiente ou de um cofre de segredos.

A comparação é `key.equals(API_KEY)`. Ela não é de tempo constante, então, em teoria, o tempo de resposta pode
dar pistas sobre o valor. Na prática, isso exige muitas medições, e o risco é pequeno comparado aos três limites
acima. Vale uma nota, não um capítulo.

No Módulo 00, a correção foi trocar `ctx.badRequest` por uma exceção. Ela não muda nenhum desses limites, só garante
que a requisição para quando a chave falha.

## Passo 2: JWT, o que o Bedrock verifica

Um JWT é uma string com três partes separadas por ponto: cabeçalho, carga (os claims) e assinatura. Cada parte é
Base64url. Testado com um token gerado pelo framework: a carga decodifica para
`{"sub":"ana","exp":1796085074}`, e o cabeçalho para `{"alg":"HS256","typ":"JWT"}`.

Isso significa que a carga **não é secreta**. Ela é só codificada, e qualquer um que tenha o token lê o conteúdo.
Não coloque senha, CPF ou dado sensível num claim. A assinatura só garante que ninguém alterou o conteúdo.

O `requireJwt` é uma linha no `BedrockApp`:

```java
byte[] secret = ...; // pelo menos 32 bytes, de uma variável de ambiente
app.requireJwt(secret, "/api/");
```

Para cada requisição cujo caminho começa com `/api/`, o framework:

1. Procura `Authorization: Bearer <token>`. Sem o cabeçalho, responde 401.
2. Confere o cabeçalho do token: aceita **só** `HS256`. O algoritmo declarado no token não decide nada; quem decide
   é a política do servidor.
3. Calcula a assinatura HMAC-SHA256 com a chave do servidor e compara com a do token, com `MessageDigest.isEqual`
   (comparação de tempo constante).
4. Confere `exp` (expiração) e `nbf` (válido a partir de), com os segundos do relógio do servidor.
5. Coloca os claims em `ctx.claims()`, para o handler usar.

O segredo precisa ter pelo menos 32 bytes. Se for menor, o framework recusa a inicialização, com a mensagem
"JWT secret must be at least 32 bytes (256 bits)". Esse caso está no código (`JwtCodec.requireStrongSecret`);
não testei a mensagem exata ao subir o servidor.

Rejeições testadas, com um servidor de demonstração:

| Token enviado | Status | Motivo no log (`[AUTH]`, nível WARN) |
|---------------|--------|--------------------------------------|
| Sem o cabeçalho | 401, com `Www-authenticate: Bearer error="invalid_token"` | `Missing 'Authorization: Bearer' header.` |
| Expirado (`exp` no passado) | 401 | `Token has expired.` |
| Assinado com outra chave | 401 | `Signature mismatch.` |
| `nbf` no futuro | 401 | `Token is not valid yet.` |
| Cabeçalho `alg: none`, sem assinatura | 401 | `Unsupported algorithm: only HS256 is accepted.` |
| Válido, dentro do prazo | 200, com `ctx.claims()` acessível no handler | — |

Repare no corpo: todas as rejeições respondem o mesmo `detail`, "Missing or invalid bearer token.". O motivo real
fica só no log. Isso impede um atacante de saber se errou a chave ou se o token expirou, e de descobrir o que
ajustar para forjar outro. O custo é que, sem acesso ao log, o cliente legítimo também não sabe por que foi
recusado.

### Emitindo tokens

O framework verifica tokens, mas não emite um. Quem cria o token é a sua aplicação, depois de confirmar a
identidade do usuário (senha, OAuth, o que for). Para isso, o framework tem `JwtCodec.sign(claims, secret)`:

```java
import com.bedrock.core.security.JwtCodec;

String token = JwtCodec.sign(Map.of("sub", "ana", "exp", agora + 3600), secret);
```

Testado: o token gerado passou no `requireJwt` e o handler leu `sub = ana`. A parte que o framework não faz é
verificar a senha da Ana, e essa é a parte que você deve delegar a quem sabe fazer.

### O que não existe

- **Revogação.** Um token válido vale até `exp`. Se você precisar cancelar um token antes disso, precisa manter
  uma lista de tokens revogados e consultá-la. O framework não tem isso: a busca por "revok" e "blacklist" no código
  do `bedrock-core` não retorna nada.
- **Renovação.** Não há refresh token. Quem precisa estender a sessão emite um token novo.
- **Chaves assimétricas.** Só HS256, com uma chave compartilhada. Não há JWKS nem chave pública para validar
  tokens de outro serviço. Num sistema com vários serviços, isso é um limite real.

No Spring Boot, o `spring-boot-starter-oauth2-resource-server` cuida da validação com chaves públicas, de emissores
conhecidos e de claims padrão. O Spring Security também resolve a parte de login.

## Passo 3: o limite de taxa

`rateLimit(capacity, refillPerSecond)` usa um balde de tokens por cliente. Cada cliente começa com `capacity`
fichas, e cada requisição gasta uma. O balde se recompõe a `refillPerSecond` fichas por segundo. Quando acaba, a
resposta é 429, com `Retry-After`.

O cliente é identificado pelo endereço TCP de quem conectou (`ctx.remoteAddress()`), e não por `X-Forwarded-For`.
O cabeçalho é fácil de forjar, então o Bedrock não confia nele por padrão.

Testado com `rateLimit(3, 1.0)`:

- Quatro requisições seguidas, sem token, com o limite antes do JWT: 401, 401, 401 e, na quarta, 429. O balde
  tinha três fichas, e a quarta requisição encontrou o balde vazio. A resposta 429 traz `Retry-After: 1`.
- Depois de um segundo, uma ficha voltou, e a próxima requisição passa com 200.

Consequência prática: atrás de um proxy reverso, todos os clientes chegam com o mesmo endereço (o do proxy). O
limite então conta todos juntos. O próprio Javadoc do `rateLimit` avisa isso, e a solução é aplicar o limite no
proxy.

O limite também vale para **todas** as rotas, não só `/api/`. Testado: `GET /publico` respondeu 429 depois de
quatro requisições a `/api/ping` sem token, que tinham consumido o balde.

### A ordem muda o resultado

Os middlewares "before" rodam na ordem em que foram registrados. Com `requireJwt` e `rateLimit` juntos, há dois
casos, e os resultados são diferentes. Testado com `capacity = 3`:

**Caso A: `rateLimit` antes de `requireJwt`.**

- Quatro requisições **sem token** para `/api/ping`: 401, 401, 401, 429.
- Depois, uma requisição **com token válido**: 429. O balde já estava vazio.

As tentativas erradas consumiram o balde, e o cliente legítimo ficou bloqueado. Isso é o comportamento que você
quer contra força bruta: quem erra muito é contido, mesmo antes de a verificação do token acontecer.

**Caso B: `requireJwt` antes de `rateLimit`.**

- Cinco requisições com token ausente, expirado, com assinatura errada, com `nbf` no futuro ou com `alg: none`:
  401 em todas. O balde não foi consumido, porque a rejeição do JWT interrompe o pipeline antes do limite.
- Depois, uma requisição a `/publico` (200), e quatro requisições com token válido: 200, 200, 429, 429. A rota
  pública gastou uma ficha, então só sobraram duas para as requisições autenticadas.

Com a ordem B, o `rateLimit` não conta tentativas com token inválido, então elas não têm limite por esse
mecanismo. A verificação de JWT é barata (uma HMAC), então o custo por tentativa é pequeno, mas o volume não é
contido pelo framework.

Recomendação: para rotas que aceitam credenciais, coloque `rateLimit` **antes** de `requireJwt`. O custo é que um
cliente com token errado pode consumir o balde de um cliente legítimo que está atrás do mesmo endereço (por
exemplo, num escritório com um NAT). Esse trade-off precisa ser decidido pelo projeto.

## Passo 4: o que o Bedrock não tem nesta área

- **Login e senhas.** Não há hash de senha (BCrypt, Argon2). Quem armazena senha escolhe a biblioteca.
- **OAuth2 e OpenID Connect.** Nada pronto.
- **CORS.** Não há configuração de cabeçalhos `Access-Control-*`. Se um navegador de outro domínio precisa chamar a
  API, você escreve os cabeçalhos por conta própria.
- **Autorização por papel.** O `requireJwt` só confere a assinatura e o prazo. Se um claim `role` é `admin`, quem
  decide o que isso permite é o seu código.
- **Revogação e rotação de chaves.** Já mencionados acima.

## Comparação honesta

| | Spring Security (com Boot) | Bedrock |
|---|---|---|
| Autenticação | Filtros prontos: formulário, OAuth2, OIDC, JWT | Chave de API (seu middleware) e `requireJwt` (HS256) |
| Senhas | Codificadores como BCrypt | Não tem |
| JWT | Validação com JWK, emissores e chaves assimétricas | HS256 com chave compartilhada |
| Autorização | `@PreAuthorize`, regras por URL, papéis | Sua lógica no handler |
| CORS | Configuração pronta | Não tem |
| Limite de taxa | Não vem no núcleo; usa-se Bucket4j, gateway ou proxy | `rateLimit` por IP, em memória |

## Exercício

1. Reproduza o caso A e o caso B com `capacity = 3`. Escreva a sequência de status esperada antes de rodar, e
   confira depois.
2. Gere um token com `exp` daqui a 10 segundos. Use-o, espere, e use de novo. Confirme a mudança de 200 para 401
   e leia o motivo no log.
3. Decodifique a carga de um token com `base64` e confirme que ela é legível. Depois explique por que a senha do
   usuário nunca deve estar nela.
4. Coloque o `rateLimit` atrás de um proxy que você simule com `curl -H "X-Forwarded-For: ..."`. Confirme que o
   limite não muda com esse cabeçalho. Explique por que isso é o comportamento desejado.

## Próximo módulo

[Módulo 07: WebSockets, quando a conexão fica aberta](modulo-07.md). Vamos ver como uma conexão que fica aberta muda
a forma de pensar a requisição, e o que muda na autenticação quando o cliente não é um navegador comum.
