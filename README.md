# Bedrock Tutorial: do zero ao Spring, passo a passo

Este repositório ensina como um framework web funciona por dentro, construindo uma aplicação real
(um encurtador de links) em módulos. Cada módulo compara a versão com
[Bedrock](https://github.com/ronerjr/bedrock-framework) com a equivalente em Spring Boot, e mostra o que
acontece por trás de cada anotação.

## Estrutura

| Pasta | Conteúdo |
|-------|----------|
| `docs/` | Um texto por módulo, com o problema, a comparação e o exercício |
| `app/` | O encurtador, usado como exemplo em todos os módulos (veja [`app/README.md`](app/README.md)) |
| `labs/` | Laboratórios pequenos sobre os internals: handshake WebSocket, ida e volta do JSON, fila de saída |

## Trilha

| Módulo | Assunto |
|--------|---------|
| [00](docs/modulo-00.md) | O que acontece entre o navegador e o seu método |
| [01](docs/modulo-01.md) | Uma rota, do JSON ao JSON |
| [02](docs/modulo-02.md) | JSON por dentro |
| [03](docs/modulo-03.md) | O contêiner de dependências |
| [04](docs/modulo-04.md) | JDBC e os recursos que precisam ser fechados |
| [05](docs/modulo-05.md) | Erros, do banco ao cliente |
| [06](docs/modulo-06.md) | Segurança: chave de API, JWT e limite de taxa |
| [07](docs/modulo-07.md) | WebSockets, quando a conexão fica aberta |

Leia em ordem: cada módulo usa conceitos e exemplos dos anteriores. O código de `app/` é o mesmo em todos os módulos;
os textos explicam partes dele, não uma evolução por etapas.

## Labs

| Lab | Assunto |
|-----|---------|
| [lab-01-handshake](labs/lab-01-handshake/README.md) | Handshake WebSocket (RFC 6455), feito à mão |
| [lab-02-json-roundtrip](labs/lab-02-json-roundtrip/README.md) | Ida e volta do `BedrockJson` |
| [lab-03-fila-de-saida](labs/lab-03-fila-de-saida/README.md) | Fila de saída de cada sessão WebSocket e o consumidor lento |

Veja [`labs/README.md`](labs/README.md) para os pré-requisitos.

## Como rodar a aplicação

```bash
cd app
mvn test
```

O `pom.xml` resolve o framework (`bedrock-core` 3.0.0) pelo Maven Central.

Para subir o servidor, rode a classe `com.example.encurtador.Application`. Ela escuta na porta 8080. O módulo 00
mostra o caminho completo, com `curl`.
