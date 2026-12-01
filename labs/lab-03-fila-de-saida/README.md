# Lab 03: a fila de saída e o consumidor lento

Quando você chama `session.send(texto)`, a mensagem não vai direto para a rede. Ela entra numa fila por sessão, de
até 1024 quadros (`StandardWebSocketSession.OUTBOUND_CAPACITY`), e uma thread virtual dedicada a leva ao socket.
Isso impede que um cliente lento trave o `broadcast` para todo mundo. Quando a fila de um cliente enche, o cliente
é desconectado como "consumidor lento".

## O que está no lab

`SlowConsumer.java` sobe um servidor com um endpoint `/fluxo` e três clientes:

- **remetente:** envia `flood N TAMANHO`, e o servidor faz `broadcast` de N mensagens de TAMANHO bytes;
- **leitor rápido:** lê tudo o que chega;
- **leitor lento:** faz o handshake e não lê mais nada. Os bytes ficam parados no socket.

O programa imprime quantas mensagens o leitor rápido recebeu, quanto tempo o laço de `broadcast` levou no
servidor, e quantas sessões sobraram no fim.

## Passos

Na raiz do repositório:

```bash
CP="$(cat app/target/cp.txt)"
cd labs/lab-03-fila-de-saida
javac -d target -cp "$CP" SlowConsumer.java
java -cp "target:$CP" SlowConsumer 500 1024
java -cp "target:$CP" SlowConsumer 3000 16384
```

Os argumentos são o número de mensagens e o tamanho de cada uma.

## O que você deve ver

Resultado testado:

| Rajada | Laço de `broadcast` no servidor | Leitor rápido recebeu | Desconexões por fila cheia | Sessões no fim |
|--------|-------------------------------|------------------------|----------------------------|----------------|
| 500 × 1 KB | 7 ms | 500 de 500 | nenhuma | 3 (nenhuma caiu) |
| 3000 × 16 KB | 162 a 168 ms | entre 1243 e 1807 de 3000 | três, incluindo o leitor rápido | 0 |

O número que o leitor rápido recebe varia de uma execução para outra, porque depende do momento em que a fila
enche. Os valores acima são de duas execuções. O que se repete é que a rajada grande derruba as três sessões.

Repare em duas coisas:

- **O `broadcast` não espera a rede.** Mesmo com 3000 mensagens, o laço no servidor leva menos de 200 ms, porque
  cada envio só coloca o quadro na fila.
- **O limite é de rajada, não de lentidão.** Na rajada grande, o leitor rápido também foi desconectado. O lab não
  mede a causa exata, mas a explicação mais provável é que o servidor enfileira os 48 MB muito mais depressa do que
  o cliente consegue escoá-los, e a fila de 1024 quadros transborda. O aviso no log é o mesmo para os três:
  `is not reading fast enough (1024 frames queued)`.

Ou seja, "consumidor lento" descreve a fila que transbordou, e não necessariamente um cliente parado. Um cliente
saudável pode ser derrubado por uma rajada grande que ele não consegue escoar a tempo. Se o seu caso tem rajadas assim, a capacidade da fila precisa
ser maior, ou as mensagens precisam ser agrupadas antes de entrar nela.

## Exercícios

1. Antes de rodar, escolha N e TAMANHO para que a rajada fique logo abaixo do limite de 1024 quadros para o
   leitor lento. Rode. Algum cliente cai? Depois suba o N até cair, e anote o valor.
2. Na rajada grande, o remetente também fica registrado, porque o filtro do `broadcast` aceita todas as sessões.
   Explique por que ele pode ter sido desconectado junto com os outros, e confira pelo número de sessões no fim.
3. A constante `OUTBOUND_CAPACITY` é `public static final`. Para mudá-la, você precisa de uma cópia do framework.
   Descreva, sem fazer, o que você mudaria e o que isso traz de risco (memória por sessão, por exemplo).
4. Pense no que acontece com o `broadcast` quando a fila de um cliente enche: o framework registra o aviso, fecha
   a sessão e a remove do registro. Explique por que essa remoção não interrompe o envio para os demais clientes
   na mesma chamada de `broadcast`. Depois confira no código de `WebSocketSessionRegistry.broadcast`.
