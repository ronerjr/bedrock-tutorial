# Módulo 03: o contêiner de dependências

No Módulo 01, o `LinkController` recebia um `LinkService`, que recebia um `LinkRepository`, que recebia um
`BedrockJdbc`. Ninguém criou esses objetos com `new` dentro do controller. Alguém montou a cadeia. Este módulo
mostra quem é esse alguém, e como ele decide a ordem.

O Spring Boot faz isso muito bem. Você marca as classes com `@Service`, `@Repository` ou `@Component`, o
framework varre os pacotes, e os construtores recebem as dependências sem que você precise pensar nisso.
Além da injeção básica, o contêiner do Spring tem escopos (singleton, prototype, request), `@Primary` e
`@Qualifier` para escolher entre implementações, proxies que aplicam `@Transactional` e outras anotações,
inicialização preguiçosa com `@Lazy`, e um vocabulário grande de condições para cadastrar ou não um bean.
Esse conjunto é o que torna o Spring adequado para aplicações grandes. Não vamos chegar nem perto disso aqui.

O que o Bedrock faz é uma fatia pequena: um mapa de classes, a resolução recursiva pelos construtores, e dois
ganchos de ciclo de vida. São cerca de 360 linhas, num arquivo só, e tudo o que acontece aparece no código.

## Objetivos

- Entender como o `BedrockContainer` resolve dependências pelos construtores.
- Ver as regras para interfaces, os erros que o contêiner devolve, e por que ele recusa certos casos.
- Usar os ganhos do ciclo de vida: `@BedrockInit` e `@BedrockDestroy`.

## Passo 1: registrar as classes

```java
BedrockContainer c = new BedrockContainer();
c.bind(Repo.class, RepoA.class);
c.register(Svc.class, RepoA.class);
```

`register` faz duas coisas em ordem: primeiro adiciona **todas** as classes ao conjunto de classes registradas, e
só depois cria cada uma. Por isso a ordem da lista não importa: quando `Svc` pede um `Repo`, o contêiner já sabe
de `RepoA`. Testado: sem o `bind` do exemplo, só com `register(Svc.class, RepoA.class)`, o resultado é `svc.repo=A`.

Isso é uma diferença de estilo em relação ao Spring. Lá, a varredura de pacotes descobre as classes, e você raramente
pensa em registrar algo. Aqui você diz quais classes existem, e o contêiner cuida das dependências entre elas.

## Passo 2: como uma classe é criada

Para cada classe registrada, `resolveAndInstantiate` faz quatro coisas, nesta ordem:

1. Se a classe já tem uma instância, devolve a mesma (um singleton por classe).
2. Se é uma interface, procura a implementação: primeiro um `bind` explícito, depois a única implementação
   registrada.
3. Confere que a classe foi registrada, e que ela não está no meio de uma cadeia de criação (ciclo).
4. Escolhe um construtor, resolve cada parâmetro recursivamente e chama o construtor.

O último passo é o que faz a injeção: cada parâmetro vira outra chamada de `resolveAndInstantiate`. Um
`LinkService` não sabe que existe um `LinkRepository`. Ele só declara o parâmetro, e o contêiner resolve o resto.

## Passo 3: interfaces, e quando o contêiner se recusa a adivinhar

Este é o ponto em que o contêiner mais se diferencia do Spring. Com uma interface, há três situações:

| Situação | Resultado |
|----------|-----------|
| Uma única implementação registrada, sem `bind` | Usa essa implementação. Testado: `svc.repo=solo`. |
| Duas implementações, sem `bind` | Erro: `Ambiguous dependency: more than one class implements 'Repo' ('RepoA' and 'RepoB').` |
| Duas implementações, com `bind(Repo.class, RepoB.class)` | Usa a ligada explicitamente. Testado: `svc.repo=B`. |

O Spring também tem que decidir o que fazer com duas implementações. Ele usa `@Primary`, `@Qualifier` ou o nome do
parâmetro como desempate. O Bedrock não desempata sozinho: se houver dúvida, ele para e pede um `bind`. Você
perde comodidade, e ganha uma decisão visível no código.

## Passo 4: os erros que o contêiner devolve

Três erros aparecem com frequência. As mensagens abaixo são as reais:

- **Dependência não registrada.** `register(Svc.class)` sem nenhum `Repo`:
  `Could not resolve dependency for interface 'Repo'.` A ação sugerida diz para ligar uma implementação com
  `bind` ou registrar uma classe que a implemente.
- **Ciclo.** `CycleX(CycleY)` e `CycleY(CycleX)`:
  `Circular dependency detected! Class 'CycleX' is caught in an infinite resolution loop.`
- **`@BedrockInit` com parâmetros.** O método de inicialização precisa ser sem argumentos:
  `must take 0 parameters.`

O Spring também recusa ciclos por padrão desde o Spring Boot 2.6, e a resposta costuma ser quebrar o ciclo no
código. Dá para reativar com `spring.main.allow-circular-references=true`, mas a própria documentação trata isso
como último recurso. Aqui o contêiner recusa, sem opção de reativar, e a mensagem de erro recomenda redesenhar a
arquitetura. Quando um ciclo aparecer, quase sempre há uma classe que deveria receber menos dependências.

Fonte: [notas de versão do Spring Boot 2.6 (rascunho)](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-2.6-Draft-Release-Notes).

## Passo 5: qual construtor é usado

Se a classe tem um construtor marcado com `@BedrockInject`, esse é usado. Se não tem, o contêiner pega o **primeiro**
da lista que `getDeclaredConstructors()` devolve.

Esse "primeiro" não é uma regra da linguagem. A especificação do Java não garante a ordem, e o próprio comentário do
código diz "for simplicity". Testado com uma classe que tem `Two()` e `Two(Leaf)`, sem anotação: o contêiner
escolheu o construtor sem argumentos. Com `@BedrockInject` no `Injected(Leaf)`, escolheu esse.

Regra prática: se a classe tem mais de um construtor e você quer um específico, marque-o com `@BedrockInject`.

## Passo 6: o ciclo de vida

Duas anotações marcam métodos que o contêiner chama no momento certo:

- **`@BedrockInit`** roda logo depois que o bean é criado e as dependências já estão prontas. Testado: com
  `Middle(Leaf)`, o log mostra `init Leaf` antes de `init Middle`.
- **`@BedrockDestroy`** roda quando `c.destroy()` é chamado, em **ordem reversa**: o que depende de outro é
  destruído primeiro. Testado: `destroy Middle` antes de `destroy Leaf`.

No Spring, o equivalente são `@PostConstruct` e `@PreDestroy`, ou as interfaces `InitializingBean` e
`DisposableBean`. A ordem de destruição também segue a dependência, e isso é um ponto em comum.

### Quando usar `registerInstance`

Algumas coisas não são criadas pelo contêiner: uma conexão, um cliente HTTP, um objeto de configuração lido de um
arquivo. Para esses, `registerInstance(Tipo.class, objeto)` coloca o objeto no contêiner como se ele tivesse sido
criado ali. Testado: `Middle` recebeu exatamente a instância registrada.

É assim que o encurtador entrega o `BedrockJdbc` ao contêiner no `Application`: ele é criado com a URL do banco,
e depois registrado.

## O que o Bedrock não tem

Para não confundir a fatia com o todo:

- **Só singleton.** Não há escopo `prototype` nem `request`.
- **Sem proxies.** Nada de AOP automático, `@Transactional` ou `@Cacheable`.
- **Sem `@Primary`, `@Qualifier` ou `@Lazy`.** A escolha entre implementações é por `bind`.
- **Sem varredura de pacotes.** As classes precisam ser listadas.
- **Ciclos são recusados.**

Nenhuma dessas ausências é um defeito do ponto de vista de quem quer entender o mecanismo. Elas são os recursos que
o Spring acrescentou para atender a projetos grandes, e que você deve usar quando precisar deles.

## Exercício

1. Remova `RepoA` do `register` e confirme a mensagem `Could not resolve dependency for interface 'Repo'`. Leia a
   ação sugerida e explique por que ela não diz que a classe "falta na lista".
2. Crie uma terceira implementação de `Repo`, e confirme o erro de ambiguidade. Depois resolva com `bind`.
3. Crie uma classe com dois construtores sem anotação e rode-a várias vezes. Ela escolhe sempre o mesmo? Explique
   por que isso não é uma garantia, mesmo que escolha. Depois marque o construtor certo com `@BedrockInject`.
4. Coloque `@BedrockInit` e `@BedrockDestroy` em três classes de uma cadeia `A → B → C` e registre os efeitos num
   `List<String>`. Confirme a ordem de criação e a ordem de destruição.

## Próximo módulo

[Módulo 04: JDBC e recursos que precisam ser fechados](modulo-04.md). Vamos ver como o `BedrockJdbc` executa
consultas, o que acontece com as conexões, e por que o modo com pool é uma opção separada.
