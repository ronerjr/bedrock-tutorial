"""Lab 01: handshake WebSocket (RFC 6455) feito à mão, só com a biblioteca padrão do Python.

Uso: python3 handshake.py <porta-websocket>
Pré-requisito: EcoServer rodando nessa porta (veja o README do lab).
"""
import base64
import hashlib
import socket
import sys

GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"  # constante fixa do RFC 6455, §1.3


def accept_for(key: str) -> str:
    """Sec-WebSocket-Accept = base64(SHA-1(chave + GUID)). É o que o servidor precisa devolver."""
    digest = hashlib.sha1((key + GUID).encode("ascii")).digest()
    return base64.b64encode(digest).decode("ascii")


def request(port: int, path: str, *, key="dGhlIHNhbXBsZSBub25jZQ==", version="13",
            origin=None, host_header=True) -> bytes:
    """Envia um pedido de upgrade e devolve os bytes da resposta (cabeçalhos)."""
    lines = [f"GET {path} HTTP/1.1"]
    if host_header:
        lines.append(f"Host: 127.0.0.1:{port}")
    lines.append("Upgrade: websocket")
    lines.append("Connection: Upgrade")
    if key is not None:
        lines.append(f"Sec-WebSocket-Key: {key}")
    if version is not None:
        lines.append(f"Sec-WebSocket-Version: {version}")
    if origin is not None:
        lines.append(f"Origin: {origin}")
    raw = ("\r\n".join(lines) + "\r\n\r\n").encode("ascii")
    with socket.create_connection(("127.0.0.1", port), timeout=3) as s:
        s.sendall(raw)
        data = b""
        while b"\r\n\r\n" not in data:
            chunk = s.recv(4096)
            if not chunk:
                break
            data += chunk
    return data


def status_line(resp: bytes) -> str:
    return resp.split(b"\r\n", 1)[0].decode("ascii", "replace") if resp else "(sem resposta)"


def main():
    port = int(sys.argv[1])
    key = "dGhlIHNhbXBsZSBub25jZQ=="

    print("Chave de exemplo do RFC:", key)
    print("Accept calculado aqui:  ", accept_for(key), "(o RFC 6455 dá s3pPLMBiTxaQ9kYGzzhZRbK+xOo=)")
    print()

    cases = [
        ("1. pedido correto",          dict(path="/ws/eco")),
        ("2. versão 8 (não suportada)", dict(path="/ws/eco", version="8")),
        ("3. sem Sec-WebSocket-Key",   dict(path="/ws/eco", key=None)),
        ("4. caminho inexistente",     dict(path="/ws/nada")),
        ("5. Origin de outro site",    dict(path="/ws/eco", origin="https://evil.example")),
        ("6. Origin do mesmo host",    dict(path="/ws/eco", origin=f"http://127.0.0.1:{port}")),
    ]
    for label, kwargs in cases:
        resp = request(port, **kwargs)
        print(f"{label:32} -> {status_line(resp)}")
        if label.startswith("1."):
            accept = [l for l in resp.decode("ascii", "replace").split("\r\n")
                      if l.lower().startswith("sec-websocket-accept:")]
            print("   ", accept[0] if accept else "(sem Sec-WebSocket-Accept)")
            print("    confere com o calculado:", bool(accept) and accept[0].split(":", 1)[1].strip() == accept_for(key))


if __name__ == "__main__":
    main()
