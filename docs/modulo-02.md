# Módulo 02: JSON por dentro

No Módulo 01, o corpo `{"url":"..."}` virou um `LinkRequest` com uma chamada: `ctx.bodyAs(LinkRequest.class)`.
Em Spring Boot, isso é o Jackson trabalhando por baixo do `@RequestBody`. Este módulo abre essa caixa.

Antes, o reconhecimento: o Jackson é uma das bibliotecas mais usadas do ecossistema Java. Ele tem modos de
leitura por streaming, árvore e binding, uma lista grande de anotações (`@JsonProperty`, `@JsonIgnore`,
`@JsonFormat`), módulos para tipos como datas e Optional, e uma quantidade grande de casos de borda já tratados.
Não há motivo para trocá-lo num projeto real. O que o Bedrock faz aqui é um parser pequeno, num arquivo só, para
que você consiga ler inteiro.

## Objetivos

- Entender as duas etapas de qualquer binding JSON: texto → árvore, e árvore → objeto.
- Ver quais regras o parser aplica, e os erros que ele devolve ao cliente.
- Saber o que acontece com números, campos desconhecidos, POJOs e `@BedrockIgnore`.

## As duas etapas

Quando você chama `ctx.bodyAs(LinkRequest.class)`, o `BedrockJson.fromJson` faz duas coisas:

1. **Texto → árvore.** Um leitor recursivo (`JsonReader`) percorre o texto e produz nós genéricos: `Map` para
   objetos, `List` para arrays, `String`, `Long` ou `Double` para números, `Boolean` e `null`.
2. **Árvore → objeto.** Com reflexão, o framework monta o tipo pedido. Para um record, usa os componentes do record
   e o construtor canônico. Para um POJO, precisa de um construtor sem argumentos e de `@BedrockBindable`.

Essa divisão é a mesma do Jackson (nó genérico e binding), só que aqui você vê as duas etapas separadas no código.

## Passo 1: o leitor de texto

O leitor é um parser descendente recursivo. Cada tipo de valor tem um método próprio (`parseObject`,
`parseArray`, `parseString`, `parseNumber`), e um despachante decide qual deles chamar pelo primeiro caractere.

Algumas regras do leitor, todas verificadas no código e com exemplos reais:

| Entrada | Resultado |
|---------|-----------|
| `{"url":01}` | 400: `Malformed JSON number '01': leading zeros are not allowed.` |
| `{"url":"a\qb"}` | 400: `invalid escape sequence '\q'` |
| `{"url":"a<tab literal>b"}` | 400: `unescaped control character` (código 9) |
| `{"url":"x"} lixo` | 400: `unexpected characters trailing after JSON payload` |
| `{"url":"aé\n"}` | aceito, o texto vira `aé` seguido de quebra de linha |

Repare em `é`: o leitor converte o código hexadecimal para o caractere antes de guardar. Quem chama não sabe
que o JSON original tinha uma sequência de escape.

Os números merecem atenção, porque o leitor escolhe o tipo Java assim:

- Se o número tem ponto ou expoente, vira `Double`. `1.5e3` vira `1500.0`.
- Se é inteiro e cabe em `Long`, vira `Long`.
- Se é inteiro e **não** cabe em `Long`, vira `Double` **sem aviso**. `12345678901234567890` vira
  `1.2345678901234567E19`, e os últimos dígitos se perdem.

O Jackson tem opções para isso (por exemplo, ler como `BigInteger` ou `BigDecimal`), e um parser de produção
precisa decidir essa questão. Aqui fica como uma escolha explícita e visível: o caso é raro, mas acontece em IDs
grandes.

## Passo 2: da árvore para o objeto

Com a árvore pronta, o framework monta o tipo pedido. Para records, a regra é simples: cada componente do record
é preenchido com o valor de mesmo nome, e os campos que não existem no record são **ignorados**.

```java
public record LinkRequest(String url) {}
// {"url":"x","clicks":9}  →  LinkRequest[url=x]   (clicks é ignorado)
```

Para POJOs, há duas exigências, verificadas com erros reais:

- A classe precisa de `@BedrockBindable`. Sem a anotação, o framework recusa com uma mensagem que explica o motivo:
  `Refusing to bind request JSON into 'Plain': the class is not marked @BedrockBindable.`
- A classe precisa de um construtor sem argumentos. O framework cria o objeto e preenche os campos por reflexão.

A anotação `@BedrockBindable` é uma decisão, e não uma formalidade: ela diz "eu revisei os campos desta classe e
o cliente pode escrevê-los". Campos sensíveis (senha, perfil de permissão, saldo) devem ter `@BedrockIgnore`.
Verificado: um campo `passwordHash` com `@BedrockIgnore` recebe `null` mesmo quando o cliente envia um valor.

No Spring Boot, o Jackson cria POJOs da mesma forma, mas o controle do que o cliente pode escrever costuma ficar
em anotações como `@JsonIgnore`, `@JsonProperty(access = READ_ONLY)` ou em DTOs separados. A ideia é parecida: ter
uma decisão explícita, e não deixar o binding aceitar tudo.

## Passo 3: do objeto para o JSON

`BedrockJson.toJson` faz o caminho inverso, com reflexão sobre records, POJOs, mapas e coleções. Três detalhes:

- **`@BedrockIgnore` também vale na saída.** Um record com um componente anotado escreve só os outros:
  `new Out("n", "s")` vira `{"name":"n"}`.
- **Valores não finitos viram `null`.** `Double.NaN` não tem representação em JSON, então o serializador escreve
  `null`. Vale saber disso quando um cálculo pode gerar `NaN`.
- **Escape de saída.** Caracteres de controle saem escapados (`\t`, `\n`, `\"`), e a barra `/` sai como está.

Repare que a ordem dos campos num `Map` vem da implementação do próprio `Map`. Se a ordem importar para o cliente,
use `LinkedHashMap` ou um record, que mantém a ordem de declaração.

## Passo 4: os limites

O parser recusa aninhamento acima de 128 níveis, para que um cliente não consiga estourar a pilha com um JSON
muito profundo:

- `[` repetido 128 vezes, com os `]` correspondentes: aceito.
- 129 níveis: 400, `nesting depth exceeds maximum of 128`.

O serializador tem um limite próprio de profundidade (também 128), pensado para grafos com ciclos. Esse limite
está no código, mas não testei o comportamento dele neste módulo.

Há outra limitação que vale conhecer: o parser não valida pares substitutos Unicode (surrogate pairs). Um
caractere isolado em `\uD83D` passa sem erro. Para uma API pública, isso pode importar.

## Comparação honesta

| | Jackson (Spring Boot) | `BedrockJson` |
|---|---|---|
| Leitura | Streaming e árvore, com alto desempenho | Árvore completa em memória, com limite de 1 MB no corpo |
| Números | Escolhas configuráveis (`BigInteger`, `BigDecimal`) | `Long` ou `Double`, sem configuração |
| Anotações | Muitas, para nomes, formatos, visibilidade, polimorfismo | `@BedrockBindable` e `@BedrockIgnore` |
| Tipos | Datas, `Optional`, módulos prontos | Primitivos, records, POJOs, mapas e listas |
| Tamanho | Biblioteca grande, muito testada | Um arquivo, legível de ponta a ponta |

O Bedrock não precisa competir com o Jackson. O objetivo é que você entenda as etapas, e que essas etapas
apareçam no código.

## Exercício

1. Explique, sem rodar, por que `{"n":1.0}` e `{"n":1}` viram tipos Java diferentes. Confirme depois com
   `BedrockJson.fromJson(...)` num `Map`.
2. Remova `@BedrockBindable` de uma classe de teste e veja a mensagem de erro. Depois coloque `@BedrockIgnore` num
   campo e confirme que o valor enviado pelo cliente é descartado.
3. Mude o aninhamento para 129 níveis e confirme o erro. Depois descubra onde está a constante
   `MAX_NESTING_DEPTH` e explique por que ela existe.
4. Teste `{"url":"a\uD83D"}` e explique por que o parser aceita. Depois pense no que aconteceria se esse texto
   fosse salvo num banco que espera UTF-8 válido.

## Próximo módulo

[Módulo 03: IoC, o contêiner de dependências](modulo-03.md). Vamos ver como o `BedrockContainer` resolve
`LinkController → LinkService → LinkRepository → BedrockJdbc` sem nenhuma anotação de injeção.
