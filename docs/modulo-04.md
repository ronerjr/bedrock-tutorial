# Módulo 04: JDBC e os recursos que precisam ser fechados

No Módulo 03, o contêiner entregou um `BedrockJdbc` ao `LinkRepository`. Este módulo mostra o que o
`BedrockJdbc` faz quando o repositório chama `query`, `update` ou `insertAndGetGeneratedKey`, e o que acontece com
a conexão com o banco em cada caso.

Antes, o reconhecimento. O Spring Boot faz muito pelo acesso a dados: configura um `DataSource` automaticamente,
usa o HikariCP como pool padrão quando ele está no classpath (com tamanho máximo de 10 conexões por padrão), e
oferece `JdbcTemplate`, Spring Data JPA com Hibernate, e `@Transactional`. Essa última anotação é a parte mais
valiosa: ela abre uma transação, faz commit no fim do método e faz rollback quando a coisa dá errado. Não há um
equivalente disso no Bedrock, e para um projeto com dinheiro ou estoque envolvido, isso importa muito.

O que o Bedrock faz aqui é mostrar o básico do JDBC, sem esconder a conexão. O `BedrockJdbc` tem cerca de 240
linhas, e o pool opcional tem cerca de 150.

## Objetivos

- Entender o ciclo de vida de uma conexão no modo padrão, e como ela é fechada mesmo quando há erro.
- Ver o que o pool opcional faz, e quando vale a pena usá-lo.
- Conhecer os erros que chegam ao cliente e o que o Bedrock não oferece (transações).

## Passo 1: uma conexão por operação

Por padrão, `BedrockJdbc.of(url)` abre uma conexão para cada operação e a fecha no fim. Cada método segue o mesmo
desenho: um `try-with-resources` obtém a conexão, prepara a instrução e executa.

Testado com um provedor que conta aberturas e fechamentos, em três operações (`execute`, `update` e `query`):
três conexões abertas, três fechadas.

O custo é que cada operação paga o preço de abrir uma conexão nova (rede, autenticação, sessão). Para uma aplicação
pequena, ou para o módulo de estudo, isso é aceitável, e tem a vantagem de não existir conexão esquecida aberta.

## Passo 2: o pool, como opção

```java
BedrockJdbc jdbc = BedrockJdbc.pooled("jdbc:sqlite:links.db", 10);
```

`pooled` cria um `ConnectionPool` com no máximo 10 conexões físicas. Quando o código chama `close()` numa conexão
emprestada, ela não é fechada: volta para uma fila de conexões ociosas, para ser reutilizada. Isso é feito com um
`Proxy`, então o código que usa a conexão não precisa saber disso.

Testado: dez consultas seguidas, com um pool de tamanho 2, abriram **uma** conexão física. Ao final, uma conexão
estava ociosa na fila.

Antes de reutilizar uma conexão ociosa, o pool verifica se ela ainda está válida (`isValid(2)`). Se o banco tiver
derrubado a conexão, ela é descartada e outra é aberta no lugar.

### Quando o pool vale a pena

Com muitas operações, o pool evita abrir uma conexão por consulta. Mas ele também cria um limite: se todas as
conexões estiverem em uso, quem pede espera. Testado com um pool de tamanho 1 e uma conexão ocupada por 6 segundos:
a outra chamada esperou 5 segundos e recebeu `Timed out after 5s waiting for a connection; all 1 are in use.`

O HikariCP, que o Spring Boot usa por padrão, também tem limite de tamanho e tempo de espera, com nomes e padrões
diferentes. O princípio é o mesmo: um pool bem dimensionado protege o banco de ser inundado de conexões.

## Passo 3: os erros que chegam ao cliente

Qualquer `SQLException` vira `BedrockDatabaseException`, e a mensagem inclui o SQL e o motivo. Testado com uma tabela
que não existe:

```
Database execution failed: [SQLITE_ERROR] SQL error or missing database (no such table: tabela_que_nao_existe)
```

Depois do erro, o pool continua funcionando: a próxima consulta retorna normalmente. A vaga que a operação ocupou no
pool foi devolvida.

No Módulo 01, vimos que erros de validação viram 400. Erros de banco não são tratados de forma especial pelo
framework: viram 500, com a mensagem genérica, a menos que você ligue `exposeErrorDetails(true)`. Isso protege o
cliente de ver o SQL, mas exige que você saiba olhar o log.

## Passo 4: consultas, com parâmetros

Uma consulta recebe o SQL, um `RowMapper` que transforma cada linha, e os parâmetros. O exemplo abaixo é ilustrativo:
o formato é o mesmo dos métodos usados no encurtador, mas essa consulta específica não foi executada.

```java
List<String> hashes = jdbc.query(
    "SELECT hash FROM links WHERE clicks > ?",
    rs -> rs.getString("hash"),
    10
);
```

Os `?` são preenchidos pelo driver, com `PreparedStatement`. Testado: um valor malicioso como
`x'); DROP TABLE links; --` foi gravado como texto, e a tabela continuou existindo. Esse é o motivo de nunca montar
SQL concatenando a entrada do usuário.

Dois detalhes que valem atenção:

- **`queryForObject` não reclama de mais de uma linha.** Testado com duas linhas: devolve `Optional[abc]`, a
  primeira, sem erro. Se a consulta deveria devolver uma só linha, use uma cláusula `LIMIT 1` e uma chave única.
- **`insertAndGetGeneratedKey` depende de o driver devolver a chave gerada.** Testado: a segunda linha inserida
  recebeu o id `2`. Se o driver não devolver nenhuma chave, o método lança um erro, com a orientação de usar uma
  coluna `AUTOINCREMENT` ou `SERIAL`.

## Passo 5: o que o Bedrock não tem: transações

Não há `commit`, `rollback` nem `setAutoCommit` no `BedrockJdbc`. Testado por busca no código e pelo comportamento:
cada `update` é uma operação independente. Como o JDBC abre a conexão com `autoCommit` ligado por padrão, cada
comando é confirmado assim que termina.

Isso significa que, se uma operação de duas etapas falhar na segunda, a primeira já está gravada. Um exemplo
concreto: transferir pontos de um usuário para outro, com um `UPDATE` para cada lado. Se o segundo falhar, o
primeiro não é desfeito.

No Spring, `@Transactional` resolve isso no nível do método. Ele abre a transação, deixa as duas operações
pendentes e confirma no fim, ou desfaz tudo se houver uma exceção de runtime. Vale notar um detalhe: por padrão, o
rollback só acontece para exceções de runtime. Uma exceção verificada (`Exception` que não é `RuntimeException`)
faz commit, a não ser que você diga `rollbackFor = Exception.class`. Essa regra é fácil de esquecer, e é um bom
motivo para conhecer o mecanismo antes de depender dele.

Fontes: [Spring Framework, rollback declarativo](https://docs.spring.io/spring-framework/reference/data-access/transaction/declarative/rolling-back.html)
e [Javadoc de `@Transactional`](https://docs.spring.io/spring-framework/docs/5.1.x/javadoc-api/org/springframework/transaction/annotation/Transactional.html).

Se o projeto precisa de transações, use Spring, JPA ou o próprio JDBC com `setAutoCommit(false)` e
`commit`/`rollback` escritos à mão. Este módulo não cobre isso.

## Passo 6: fechar o pool

`BedrockJdbc` implementa `AutoCloseable`. Com o pool, `close()` fecha as conexões ociosas. As que ainda estão em uso
são fechadas quando voltam. Testado: depois de `close()`, qualquer consulta falha com
`Connection pool is closed.`

O contêiner chama apenas métodos marcados com `@BedrockDestroy`. O `BedrockJdbc` não é fechado sozinho, então se
você usa o pool, precisa fechá-lo no desligamento da aplicação. No encurtador, o `Application` usa o modo padrão,
sem pool, então não há nada para fechar.

## Exercício

1. Com um pool de tamanho 2 e cinco threads fazendo consultas ao mesmo tempo, descubra quantas conexões físicas
   são abertas no total. Use `ConnectionPool.openedCount()` (é preciso obter o pool pelo campo `pool`, ou pela
   classe `ConnectionPool` diretamente).
2. Reproduza o timeout com pool de tamanho 1. Meça o tempo de espera e leia a mensagem de erro.
3. Procure onde o erro de SQL é registrado no log, antes de virar `BedrockDatabaseException`. O que aparece no
   log que não aparece para o cliente?
4. Escreva em texto uma transferência de pontos entre dois usuários que precisa ser atômica. Explique em que
   ponto ela pode ficar pela metade com o `BedrockJdbc` atual.

## Próximo módulo

[Módulo 05: erros, do banco ao cliente](modulo-05.md). Vamos seguir uma exceção desde o ponto em que ela é lançada
até a resposta HTTP, incluindo as que o framework já trata e as que você precisa tratar.
