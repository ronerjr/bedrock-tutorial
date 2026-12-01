# Encurtador de Links (exemplo do tutorial)

O encurtador é a aplicação que os módulos de [`docs/`](../docs/) usam como exemplo. Ele é pequeno de propósito:
uma API protegida por chave, um redirecionamento público, um banco SQLite e testes em cada camada.

## Funcionalidades

- **Encurtar:** `POST /api/links` com um corpo JSON `{"url": "..."}`. Responde `201` com o `hash` e a `shortUrl`.
- **Redirecionar:** `GET /go/{hash}` responde `200` com uma página `meta refresh` para a URL original. Não é um
  redirecionamento `302`.
- **Métricas:** `GET /api/links/metrics/{hash}` responde o número de cliques.
- **Autenticação:** as rotas `/api/` exigem a chave no parâmetro `?key=`. Sem ela, ou com outra chave, a
  resposta é `401`. O cabeçalho `X-API-KEY` não é mais aceito.

## Arquitetura

| Camada | Classe | Papel |
|--------|--------|-------|
| Web | `LinkController`, `RedirectController` | Rotas e respostas |
| Middleware | `ApiKeyMiddleware` | Confere a chave nas rotas `/api/` |
| Serviço | `LinkService` | Gera o hash e conta os cliques |
| Repositório | `LinkRepository` | SQL com `BedrockJdbc` |
| Banco | `links.db` (SQLite) | Criado na primeira execução |

O `Application` monta tudo: abre o banco, registra o `BedrockJdbc` com `registerInstance`, instala o middleware e
chama `bindControllers`.

## Como rodar

```bash
cd app
mvn test
```

Os testes cobrem controllers, serviço, repositório e middleware, e um teste de integração (`AuthIntegrationTest`)
sobe o servidor de verdade e confere os `401`.

Para subir o servidor, rode `com.example.encurtador.Application` pela sua IDE. Ele escuta em `http://localhost:8080`.

## Exemplos

```bash
# Criar (precisa da chave)
curl -i -X POST "http://localhost:8080/api/links?key=chave-secreta-bedrock" \
  -H "Content-Type: application/json" \
  -d '{"url":"github.com/ronerjr/bedrock-framework"}'

# Redirecionar (público)
curl -i "http://localhost:8080/go/3f9a1c"

# Métricas (precisa da chave)
curl -i "http://localhost:8080/api/links/metrics/3f9a1c?key=chave-secreta-bedrock"
```

## Limites conhecidos

- A chave está no código-fonte e vai para a URL. Para estudo, serve. Em produção, use uma variável de ambiente e
  um cabeçalho. O Módulo 06 do tutorial explica isso.
- Não há JWT nem limite de taxa neste app. O Módulo 06 mostra como o framework faz isso com `requireJwt` e
  `rateLimit`.
- Não há transação entre operações. O Módulo 04 mostra por quê.
- Com a versão 3.0.0 do framework, o backlog do servidor é o padrão do JDK (0), e uma rajada de muitas conexões
  simultâneas pode ter latência de vários segundos. A correção (backlog 1024) está no framework e sai na próxima
  versão. Veja o CHANGELOG do framework.
