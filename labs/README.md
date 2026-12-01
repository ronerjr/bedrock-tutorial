# Labs: como o Bedrock funciona por dentro

Cada lab é independente e pequeno. Você roda um programa, compara o resultado com o que o texto prevê, e depois
mexe no código para ver o que muda. Os labs usam o framework 3.0.0 que já está no `app/` (veja o `pom.xml`).

| Lab | Assunto | O que você vê |
|-----|---------|---------------|
| [lab-01-handshake](lab-01-handshake/README.md) | Handshake WebSocket (RFC 6455) | O cálculo de `Sec-WebSocket-Accept` e as respostas 101, 400, 403, 404 e 426, feitas com um cliente Python sem dependências |
| [lab-02-json-roundtrip](lab-02-json-roundtrip/README.md) | Ida e volta do `BedrockJson` | Quais textos voltam iguais, e o caso em que o número perde precisão |
| [lab-03-fila-de-saida](lab-03-fila-de-saida/README.md) | Fila de saída de cada sessão WebSocket | O limite de 1024 quadros, e quem é desconectado quando uma rajada passa dele |

## Preparação

Você precisa de Java 21 e Maven. O Python 3 só é necessário no Lab 01.

Gere o classpath do framework uma vez, dentro de `app/`:

```bash
cd app
mvn dependency:build-classpath -Dmdep.outputFile=target/cp.txt
cd ..
```

Depois, em cada lab, compile para a pasta `target/` do próprio lab (que o `.gitignore` já ignora) e rode com o
classpath:

```bash
CP="$(cat app/target/cp.txt)"
```
