# Lab 02: ida e volta do BedrockJson

O Módulo 02 mostrou o parser. Este lab pergunta outra coisa: se você lê um JSON e o escreve de volta, o resultado é
o mesmo? A resposta depende do que você chama de "o mesmo".

## O que está no lab

`JsonRoundTrip.java` tem uma lista de textos JSON. Para cada um, faz:

1. `fromJson(texto)`: vira um valor Java;
2. `toJson(valor)`: vira texto de novo;
3. `fromJson(texto de novo)`: vira um valor Java, e compara com o primeiro.

## Passos

Na raiz do repositório:

```bash
CP="$(cat app/target/cp.txt)"
cd labs/lab-02-json-roundtrip
javac -d target -cp "$CP" JsonRoundTrip.java
java -cp "target:$CP" JsonRoundTrip
```

## O que você deve ver

Resultado testado (resumido):

```
OK      {"a":9223372036854775807}
        tipo=LinkedHashMap  saida={"a":9223372036854775807}
OK      {"a":9223372036854775808}
        tipo=LinkedHashMap  saida={"a":9.223372036854776E18}
OK      {"a":"surrogate isolado \uD83D"}
        tipo=LinkedHashMap  saida={"a":"surrogate isolado ?"}
...
ok=15 falhou=0
```

Todos os 15 casos voltam com valores Java iguais. Mas o `OK` diz só isso. Compare a coluna `saida` com a entrada:

- **Número grande.** `9223372036854775808` (2⁶³) não cabe em `Long`, então vira `Double`. A saída
  `9.223372036854776E18` tem o mesmo valor aproximado, mas não o mesmo número. O segundo parse não percebe a
  diferença, porque compara dois `Double`.
- **Surrogate isolado.** `\uD83D` sozinho passa pelo parser e pelo `toJson`. Dentro do programa, a string
  continua com o caractere. Ao ser impresso (e, em geral, ao ser codificado como UTF-8), ele vira `?`. O parser não
  valida pares substitutos, como o Módulo 02 já dizia.

## Exercícios

1. Antes de rodar, diga a saída de `{"a":1.0}`. Ela é igual à entrada? Depois adicione o caso e confira.
2. Ache o maior inteiro que ainda volta como `Long` sem perder precisão, e o menor que vira `Double`. Use a
   comparação de texto, não a de valores.
3. Adicione `{"a":"\u0000"}` (caractere nulo). Ele passa pelo parser? Ele volta como `\u0000` na saída?
4. Adicione as entradas inválidas do Módulo 02, como `{"url":01}` (zero à esquerda) e `{"url":"a\qb"}` (escape
   inválido). Antes de rodar, diga o que o programa deve imprimir para elas. Se alguma delas não der erro, escreva a
   entrada e o que o parser fez.
