# Guia de Defesa — Programação Concorrente

> Material de estudo para arguição oral. Referencia variáveis e métodos exatos do código.

---

## 1. Arquitetura Distribuída

### Como os processos se comunicam?

A comunicação é feita exclusivamente via **sockets TCP** (`java.net.Socket` / `ServerSocket`). Não há memória compartilhada entre processos — todo dado é serializado e trafegado pela rede.

### Camadas de comunicação

**Fábrica → Loja (conexão persistente)**

Cada `LojaServer` mantém **uma única conexão TCP de longa duração** com a fábrica. Essa conexão é aberta na thread `reabastecerDeFabrica` e dura enquanto o servidor estiver vivo.

O protocolo de turno funciona assim:
1. Loja envia `"GET"` para a fábrica (`outFabrica.writeObject("GET")`).
2. Fábrica retira um veículo do pátio (`patio.retirar()`) e o envia serializado.
3. Loja recebe o `Veiculo`, calcula sua posição na esteira, coloca na `esteiraLoja` e envia de volta o número da posição (`outFabrica.writeObject(posicao)`).
4. Fábrica lê o `posicaoLoja`, registra no log e só então aceita o próximo `"GET"`.

Esse protocolo de confirmação (ACK) é a chave do **controle de fluxo** (veja seção 3).

**Loja → Cliente (conexão por compra)**

Cada cliente cria uma **nova conexão TCP para cada compra** e a fecha logo após receber o veículo. O protocolo é simples:
1. Cliente envia `"BUY <clienteId>"`.
2. Loja retira um veículo da `esteiraLoja`, associa o `clienteId` e devolve o objeto serializado.

### Cuidado com deadlock na serialização

Em todo ponto onde ambos os lados criam streams (`ObjectOutputStream` e `ObjectInputStream`), o `ObjectOutputStream` é **sempre criado primeiro e `flush()` é chamado imediatamente**:

```java
out = new ObjectOutputStream(socket.getOutputStream());
out.flush();                        // envia o header do stream
in = new ObjectInputStream(socket.getInputStream()); // agora pode ler o header do outro lado
```

Se ambos os lados criassem o `ObjectInputStream` primeiro, entrariam em deadlock aguardando o header um do outro.

Outro detalhe: antes de cada `writeObject(Veiculo)` é chamado `out.reset()`, que limpa o cache de serialização do Java. Sem isso, reutilizar o mesmo stream enviaria referências ao objeto original em vez de um novo objeto serializado.

---

## 2. O Jantar dos Filósofos (Estações de Produção)

### O problema

Cada estação de produção (`iniciarEstacao`) cria 5 funcionários e 5 ferramentas dispostas em círculo. Cada funcionário precisa de **duas ferramentas** — a da esquerda e a da direita — para montar um veículo. Se todos pegarem a ferramenta esquerda ao mesmo tempo, nenhum consegue a direita: **deadlock circular**.

### As ferramentas são Semáforos

```java
Semaphore[] ferramentas = new Semaphore[NUM_FUNCIONARIOS];
for (int i = 0; i < NUM_FUNCIONARIOS; i++) {
    ferramentas[i] = new Semaphore(1);  // cada ferramenta = mutex binário
}
```

Cada `ferramentas[i]` tem permissão 1 — só um funcionário pode segurá-la por vez.

### A solução assimétrica (quebra da espera circular)

No método `trabalhar`, os índices são calculados como:

```java
int idx = funcId - 1;
int esquerda = idx;
int direita = (idx + 1) % NUM_FUNCIONARIOS;
```

Funcionários 1 a 4 adquirem sempre **esquerda → direita**:

```java
ferramentas[esquerda].acquire();
ferramentas[direita].acquire();
```

O funcionário 5 (`funcId == NUM_FUNCIONARIOS`) adquire na **ordem inversa — direita → esquerda**:

```java
ferramentas[direita].acquire();
ferramentas[esquerda].acquire();
```

**Por que isso resolve o deadlock?**

Para ocorrer deadlock, seria necessário que todos os 5 estivessem bloqueados esperando a segunda ferramenta enquanto seguram a primeira. Com a ordem padrão (esq→dir), os funcionários 1, 2, 3 e 4 formariam uma cadeia circular: 1 segura f[0] e espera f[1]; 2 segura f[1] e espera f[2]; etc. O funcionário 5 completaria o ciclo ao segurar f[4] e esperar f[0]. Porém, com a ordem invertida, o funcionário 5 tenta pegar f[4] (`direita`) primeiro — a mesma ferramenta que o funcionário 4 precisa como segunda. Isso **quebra a simetria circular**: nunca pode ocorrer o cenário em que todos seguram exatamente uma ferramenta e esperam pela próxima na mesma direção.

### Liberação imediata das ferramentas

Após `Thread.sleep(TEMPO_PRODUCAO_MS)` (500 ms simulando a montagem), as ferramentas são liberadas **antes** de `patio.colocar(v)`:

```java
ferramentas[esquerda].release();
ferramentas[direita].release();

patio.colocar(v);  // pode bloquear se patio estiver cheio
```

Isso garante que um funcionário não segure ferramentas enquanto aguarda vaga no pátio.

---

## 3. Controle de Fluxo e Buffers

### A `EsteiraCircular` — produtor/consumidor clássico

Toda fila do sistema usa a classe `EsteiraCircular`, que implementa o padrão produtor-consumidor com três semáforos:

| Semáforo  | Valor inicial  | Papel                                         |
|-----------|----------------|-----------------------------------------------|
| `vazios`  | `capacidade`   | Conta slots livres. Bloqueia o **produtor** quando cheio. |
| `cheios`  | `0`            | Conta itens presentes. Bloqueia o **consumidor** quando vazio. |
| `mutex`   | `1`            | Protege `cabeca` e `cauda` (região crítica).   |

**Inserção** (`colocar`):
```java
vazios.acquire();   // decrementa slots livres; bloqueia se não houver nenhum
mutex.acquire();    // entra na região crítica
buffer[cauda] = item;
cauda = (cauda + 1) % capacidade;
mutex.release();
cheios.release();   // avisa que há um novo item disponível
```

**Retirada** (`retirar`):
```java
cheios.acquire();   // decrementa itens disponíveis; bloqueia se vazio
mutex.acquire();
Object item = buffer[cabeca];
buffer[cabeca] = null;
cabeca = (cabeca + 1) % capacidade;
mutex.release();
vazios.release();   // avisa que um slot ficou livre
```

### Instâncias de `EsteiraCircular` no sistema

| Instância      | Capacidade | Produtor              | Consumidor               |
|----------------|------------|-----------------------|--------------------------|
| `patio`        | 40 slots   | Funcionários da fábrica (`trabalhar`) | Thread `atenderLoja` (por loja) |
| `esteiraLoja`  | 20 slots   | Thread `reabastecerDeFabrica` | Thread `atenderCliente` (por cliente) |

### Como o bloqueio se propaga (backpressure)

O sistema trava naturalmente de forma em cadeia, sem nenhuma lógica extra:

1. **Clientes param de comprar** → `esteiraLoja.retirar()` não é chamado → `cheios` da `esteiraLoja` permanece alto.
2. **Esteira da loja fica cheia** → `esteiraLoja.colocar(v)` em `reabastecerDeFabrica` bloqueia em `vazios.acquire()`.
3. **O ACK de posição nunca é enviado à fábrica** → `atenderLoja` está bloqueado em `in.readObject()` aguardando `posicaoLoja`.
4. **A fábrica não envia o próximo veículo** → o pátio começa a acumular.
5. **Pátio atinge 40 veículos** → `patio.colocar(v)` em `trabalhar` bloqueia em `vazios.acquire()`.
6. **Funcionários param de produzir** → peças deixam de ser consumidas (`estoquePecas` para de ser decrementado).

A fábrica trava de forma limpa e retoma automaticamente quando os clientes voltam a comprar.

### O semáforo `esteiraDistribuicao`

```java
private static final Semaphore esteiraDistribuicao = new Semaphore(MAX_ESTEIRA_DISTRIBUICAO); // 5
```

Este semáforo garante que no máximo 5 funcionários (de todas as estações) buscam peças simultaneamente, evitando contenção excessiva no `estoquePecas`:

```java
esteiraDistribuicao.acquire();
estoquePecas.acquire();        // consome uma peça do estoque
esteiraDistribuicao.release(); // libera a "fila de acesso" ao estoque
```

---

## 4. Variáveis Críticas e Seus Mutex

Toda variável compartilhada que pode ser modificada por múltiplas threads simultaneamente é protegida por um `Semaphore(1)` agindo como mutex (exclusão mútua).

### `contadorVeiculos` — `mutexContador` (FabricaServer)

```java
private static final Semaphore mutexContador = new Semaphore(1);
private static int contadorVeiculos = 0;

private static int proximoId() throws InterruptedException {
    mutexContador.acquire();
    int id = ++contadorVeiculos;   // incremento + leitura: operação não atômica
    mutexContador.release();
    return id;
}
```

**Por que precisa de mutex?** `++contadorVeiculos` em Java é uma operação de leitura-incremento-escrita (3 passos). Sem proteção, dois funcionários poderiam ler o mesmo valor, incrementar separadamente e gerar IDs duplicados. O `mutexContador` garante que cada ID seja único e sequencial.

**Detalhe importante:** o `proximoId()` é chamado **após** liberar as ferramentas e **antes** de `patio.colocar(v)`. A posição na esteira da fábrica é calculada a partir do ID logo após a obtenção:

```java
int veiculoId = proximoId();
int posicao = ((veiculoId - 1) % CAPACIDADE_PATIO) + 1;
```

Isso garante que posição e ID são calculados atomicamente em sequência, sem risco de outro funcionário interferir entre os dois cálculos.

### `contadorPosicao` — `mutexPosicao` (LojaServer)

```java
private static final Semaphore mutexPosicao = new Semaphore(1);
private static int contadorPosicao = 0;

private static int proximaPosicao() throws InterruptedException {
    mutexPosicao.acquire();
    contadorPosicao = (contadorPosicao % CAPACIDADE_ESTEIRA_LOJA) + 1;
    int pos = contadorPosicao;
    mutexPosicao.release();
    return pos;
}
```

**Por que precisa de mutex?** Embora cada `LojaServer` tenha apenas uma thread de reabastecimento, o `contadorPosicao` é `static`. Se houvesse múltiplas threads concorrendo, haveria condição de corrida no cálculo módulo/incremento. O `mutexPosicao` protege essa variável de estado compartilhado.

### `cabeca` e `cauda` — `mutex` da `EsteiraCircular`

```java
private final Semaphore mutex;  // Semaphore(1) criado no construtor

public void colocar(Object item) throws InterruptedException {
    vazios.acquire();
    mutex.acquire();
    buffer[cauda] = item;       // escrita em cauda
    cauda = (cauda + 1) % capacidade;
    mutex.release();
    cheios.release();
}
```

`cabeca` e `cauda` são os ponteiros do buffer circular. Sem o `mutex`, um produtor e um consumidor poderiam ler/escrever no `buffer[]` ao mesmo tempo, corrompendo os dados ou apontando para a mesma posição.

### Tabela resumo

| Variável crítica     | Mutex (Semaphore(1)) | Classe         | Condição de corrida evitada                    |
|----------------------|---------------------|----------------|------------------------------------------------|
| `contadorVeiculos`   | `mutexContador`     | FabricaServer  | IDs duplicados por 20 threads produtoras       |
| `contadorPosicao`    | `mutexPosicao`      | LojaServer     | Posições duplicadas na esteira da loja         |
| `cabeca`, `cauda`    | `mutex`             | EsteiraCircular | Corrupção do buffer por produtor/consumidor    |

---

## Resumo Visual do Sistema de Semáforos

```
FabricaServer
├── estoquePecas          Semaphore(500)   — controla consumo de peças
├── esteiraDistribuicao   Semaphore(5)     — limita acesso simultâneo ao estoque
├── mutexContador         Semaphore(1)     — mutex do contadorVeiculos
├── patio (EsteiraCircular, cap=40)
│   ├── vazios            Semaphore(40)    — bloqueia produtor se pátio cheio
│   ├── cheios            Semaphore(0)     — bloqueia consumidor se pátio vazio
│   └── mutex             Semaphore(1)     — protege cabeca/cauda do buffer
└── Por estação (×4):
    └── ferramentas[5]    Semaphore(1) ×5  — uma por ferramenta (filósofo)

LojaServer (×3)
├── mutexPosicao          Semaphore(1)     — mutex do contadorPosicao
└── esteiraLoja (EsteiraCircular, cap=20)
    ├── vazios            Semaphore(20)    — bloqueia reabastecimento se loja cheia
    ├── cheios            Semaphore(0)     — bloqueia venda se loja vazia
    └── mutex             Semaphore(1)     — protege cabeca/cauda do buffer
```
