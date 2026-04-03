# Sistema de Fábrica e Venda de Veículos — Manual de Execução

## Pré-requisitos

- Java 11 ou superior instalado e no `PATH`.
- Todos os arquivos `.java` no mesmo diretório.

## Compilação

Abra um terminal na pasta do projeto e compile todos os arquivos de uma vez:

```bash
javac *.java
```

Arquivos gerados: `FabricaServer.class`, `LojaServer.class`, `ClienteApp.class`, `EsteiraCircular.class`, `Veiculo.class`.

---

## Ordem de Execução

**Abra 6 terminais separados** e execute na ordem abaixo. Cada processo precisa estar rodando antes de iniciar o próximo.

### Terminal 1 — Fábrica

```bash
java FabricaServer
```

- Escuta na **porta TCP 5000**.
- Inicia 4 estações de produção com 5 funcionários cada.
- Aguarda conexões das lojas antes de aceitar pedidos.

### Terminal 2 — Loja 1

```bash
java LojaServer 1 5001
```

- Argumentos: `<lojaId> <porta>`.
- Escuta clientes na **porta TCP 5001**.
- Conecta-se automaticamente à fábrica na porta 5000.

### Terminal 3 — Loja 2

```bash
java LojaServer 2 5002
```

- Escuta clientes na **porta TCP 5002**.

### Terminal 4 — Loja 3

```bash
java LojaServer 3 5003
```

- Escuta clientes na **porta TCP 5003**.

### Terminal 5 — Clientes

```bash
java ClienteApp
```

- Lança 20 threads de clientes simultaneamente.
- Cada cliente compra entre 3 e 7 veículos, escolhendo uma loja aleatoriamente a cada compra.

---

## Mapa de Portas TCP

| Processo        | Papel         | Porta |
|----------------|---------------|-------|
| `FabricaServer` | Servidor      | 5000  |
| `LojaServer 1`  | Servidor      | 5001  |
| `LojaServer 2`  | Servidor      | 5002  |
| `LojaServer 3`  | Servidor      | 5003  |

> Toda comunicação usa **sockets TCP** (`java.net.Socket` / `ServerSocket`) com serialização de objetos via `ObjectOutputStream` / `ObjectInputStream`. Não há RMI no projeto.

---

## Fluxo de Dados Resumido

```
ClienteApp (20 threads)
    │  nova conexão TCP por compra
    ▼
LojaServer (portas 5001/5002/5003)
    │  conexão TCP persistente (1 por loja)
    ▼
FabricaServer (porta 5000)
```

---

## Parâmetros Configuráveis (constantes no código)

| Constante                  | Classe          | Valor | Significado                        |
|----------------------------|-----------------|-------|------------------------------------|
| `ESTOQUE_INICIAL`          | FabricaServer   | 500   | Peças disponíveis para produção    |
| `CAPACIDADE_PATIO`         | FabricaServer   | 40    | Slots do pátio (buffer da fábrica) |
| `MAX_ESTEIRA_DISTRIBUICAO` | FabricaServer   | 5     | Máx. funcionários buscando peças   |
| `TEMPO_PRODUCAO_MS`        | FabricaServer   | 500   | Tempo de montagem por veículo (ms) |
| `CAPACIDADE_ESTEIRA_LOJA`  | LojaServer      | 20    | Slots da esteira de cada loja      |
| `NUM_CLIENTES`             | ClienteApp      | 20    | Threads de clientes                |
| `MIN_COMPRAS` / `MAX_COMPRAS` | ClienteApp   | 3–7   | Compras por cliente                |
