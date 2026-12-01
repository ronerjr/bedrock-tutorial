# Lab 01: o handshake WebSocket

Um WebSocket começa como uma requisição HTTP comum com cabeçalhos `Upgrade`. Se o servidor concorda, responde
`101 Switching Protocols`, e a mesma conexão passa a trocar frames. Este lab faz esse handshake à mão, para ver
cada decisão do servidor.

## O que está no lab

- `EcoServer.java`: um endpoint de eco em `/ws/eco`. O WebSocket sobe numa porta que você escolhe.
- `handshake.py`: um cliente que envia pedidos de upgrade com cabeçalhos diferentes e mostra a resposta. Só usa a
  biblioteca padrão do Python.

## Passos

Na raiz do repositório, num terminal:

```bash
CP="$(cat app/target/cp.txt)"
cd labs/lab-01-handshake
javac -d target -cp "$CP" EcoServer.java
java -cp "target:$CP" EcoServer 8081
```

Deixe esse terminal aberto (para parar o servidor, use Ctrl+C). Em outro terminal, na raiz do repositório:

```bash
cd labs/lab-01-handshake
python3 handshake.py 8081
```

## O que você deve ver

Resultado testado:

```
1. pedido correto                -> HTTP/1.1 101 Switching Protocols
    Sec-WebSocket-Accept: s3pPLMBiTxaQ9kYGzzhZRbK+xOo=
    confere com o calculado: True
2. versão 8 (não suportada)      -> HTTP/1.1 426 Upgrade Required
3. sem Sec-WebSocket-Key         -> HTTP/1.1 400 Bad Request
4. caminho inexistente           -> HTTP/1.1 404 Not Found
5. Origin de outro site          -> HTTP/1.1 403 Forbidden
6. Origin do mesmo host          -> HTTP/1.1 101 Switching Protocols
```

## Por que o `Accept` é esse

O servidor não devolve a chave do cliente. Ele devolve `base64(SHA-1(chave + GUID))`, em que o GUID é uma constante
fixa do RFC 6455. Isso prova que o servidor entendeu o pedido de WebSocket, e não só respondeu ao HTTP. A chave de
exemplo do RFC, `dGhlIHNhbXBsZSBub25jZQ==`, tem como resposta `s3pPLMBiTxaQ9kYGzzhZRbK+xOo=`. O script calcula os
dois e confere.

O `Accept` não autentica o cliente nem cifra a conexão. Ele só mostra que o servidor entendeu o pedido de
WebSocket.

## Exercícios

1. Antes de rodar, escreva o status que você espera para um pedido com `Sec-WebSocket-Key` de 8 bytes em vez de 16.
   Depois mude a chave em `handshake.py` e confira. O RFC exige 16 bytes codificados em base64.
2. O caso 5 usa `https://evil.example`. Teste com `null` como origem. Explique o que o navegador manda numa página
   aberta a partir de um arquivo local.
3. Mude o caso 4 para um caminho com `%2F` no meio, como `/ws%2Feco`. Diga o que você acha que o roteador faz, e
   confira. (Dica: o roteador compara o caminho cru, como no Módulo 01.)
4. Escreva em Python um frame de texto com máscara para a mensagem `oi`, depois da conexão em `/ws/eco`. Leia a
   resposta e confirme `eco: oi`. A máscara é obrigatória para o cliente (RFC 6455, §5.3).
