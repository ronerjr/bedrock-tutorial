# Bedrock Tutorial: do zero ao Spring, passo a passo

Este repositório ensina como um framework web funciona por dentro, construindo uma aplicação real
(um encurtador de links) em módulos. Cada módulo compara a versão com
[Bedrock](https://github.com/ronerjr/bedrock-framework) com a equivalente em Spring Boot, e mostra o que
acontece por trás de cada anotação.

## Estrutura

| Pasta | Conteúdo |
|-------|----------|
| `docs/` | Um texto por módulo, com o problema, a comparação e o exercício |
| `app/` | O encurtador, que evolui a cada módulo |
| `labs/` | Laboratórios pequenos sobre os internals (handshake WebSocket, parser JSON, fila de saída) |

## Trilha

Os módulos estão sendo escritos. Cada um terá uma tag (`modulo-00`, `modulo-01`, ...) para você
começar de qualquer ponto.

## Como rodar a aplicação

```bash
cd app
mvn test
```

O framework precisa estar disponível localmente ou no Maven Central (veja `app/pom.xml`).
