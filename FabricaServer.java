import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.Semaphore;

public class FabricaServer {

    private static final int PORTA = 5000;
    private static final int ESTOQUE_INICIAL = 500;
    private static final int NUM_ESTACOES = 4;
    private static final int NUM_FUNCIONARIOS = 5;
    private static final int CAPACIDADE_PATIO = 40;
    private static final int MAX_ESTEIRA_DISTRIBUICAO = 5;
    private static final int TEMPO_PRODUCAO_MS = 500;

    private static final String[] CORES = {"VERMELHO", "VERDE", "AZUL"};
    private static final String[] TIPOS = {"SUV", "SEDAN"};

    private static final Semaphore estoquePecas = new Semaphore(ESTOQUE_INICIAL);
    private static final Semaphore esteiraDistribuicao = new Semaphore(MAX_ESTEIRA_DISTRIBUICAO);
    private static final EsteiraCircular patio = new EsteiraCircular(CAPACIDADE_PATIO);

    private static final Semaphore mutexContador = new Semaphore(1);
    private static int contadorVeiculos = 0;

    public static void main(String[] args) throws IOException {
        System.out.println("=== FABRICA INICIANDO ===");
        System.out.println("Estoque inicial: " + ESTOQUE_INICIAL + " pecas");
        System.out.println("Estacoes: " + NUM_ESTACOES + " | Funcionarios por estacao: " + NUM_FUNCIONARIOS);
        System.out.println("Capacidade do patio: " + CAPACIDADE_PATIO);

        for (int i = 1; i <= NUM_ESTACOES; i++) {
            final int estacaoId = i;
            new Thread(() -> iniciarEstacao(estacaoId)).start();
        }

        ServerSocket serverSocket = new ServerSocket(PORTA);
        System.out.println("Fabrica aguardando conexoes na porta " + PORTA + "...\n");

        while (true) {
            Socket socket = serverSocket.accept();
            new Thread(() -> atenderLoja(socket)).start();
        }
    }

    private static void iniciarEstacao(int estacaoId) {
        Semaphore[] ferramentas = new Semaphore[NUM_FUNCIONARIOS];
        for (int i = 0; i < NUM_FUNCIONARIOS; i++) {
            ferramentas[i] = new Semaphore(1);
        }
        for (int i = 0; i < NUM_FUNCIONARIOS; i++) {
            final int funcId = i + 1;
            new Thread(() -> trabalhar(estacaoId, funcId, ferramentas)).start();
        }
        System.out.println("[FABRICA | ESTACAO " + estacaoId + "] Iniciada com " + NUM_FUNCIONARIOS + " funcionarios.");
    }

    private static void trabalhar(int estacaoId, int funcId, Semaphore[] ferramentas) {
        int idx = funcId - 1;
        int esquerda = idx;
        int direita = (idx + 1) % NUM_FUNCIONARIOS;

        while (true) {
            try {
                esteiraDistribuicao.acquire();
                estoquePecas.acquire();
                esteiraDistribuicao.release();

                if (funcId == NUM_FUNCIONARIOS) {
                    ferramentas[direita].acquire();
                    ferramentas[esquerda].acquire();
                } else {
                    ferramentas[esquerda].acquire();
                    ferramentas[direita].acquire();
                }

                Thread.sleep(TEMPO_PRODUCAO_MS);

                int veiculoId = proximoId();
                String cor = CORES[(veiculoId - 1) % CORES.length];
                String tipo = TIPOS[(veiculoId - 1) % TIPOS.length];

                int posicao = ((veiculoId - 1) % CAPACIDADE_PATIO) + 1;
                Veiculo v = new Veiculo(veiculoId, cor, tipo, estacaoId, funcId);
                v.setPosicaoEsteiraFabrica(posicao);

                ferramentas[esquerda].release();
                ferramentas[direita].release();

                patio.colocar(v);

                System.out.println("[FABRICA | PRODUCAO] " + v);

            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private static int proximoId() throws InterruptedException {
        mutexContador.acquire();
        int id = ++contadorVeiculos;
        mutexContador.release();
        return id;
    }

    private static void atenderLoja(Socket socket) {
        ObjectOutputStream out = null;
        ObjectInputStream in = null;
        int lojaId = -1;
        try {
            out = new ObjectOutputStream(socket.getOutputStream());
            out.flush();
            in = new ObjectInputStream(socket.getInputStream());

            lojaId = (Integer) in.readObject();
            System.out.println("[FABRICA | CONEXAO] Loja " + lojaId + " conectada.");

            while (true) {
                String request = (String) in.readObject();
                if ("GET".equals(request)) {
                    Veiculo v = (Veiculo) patio.retirar();
                    v.setLojaId(lojaId);

                    out.reset();
                    out.writeObject(v);
                    out.flush();

                    int posicaoLoja = (Integer) in.readObject();
                    v.setPosicaoEsteiraLoja(posicaoLoja);

                    System.out.println("[FABRICA | VENDA -> LOJA " + lojaId + "] " + v);
                }
            }
        } catch (Exception e) {
            System.out.println("[FABRICA | DESCONEXAO] Loja " + lojaId + " encerrou conexao.");
        } finally {
            try { if (out != null) out.close(); } catch (Exception ignored) {}
            try { if (in != null) in.close(); } catch (Exception ignored) {}
            try { socket.close(); } catch (Exception ignored) {}
        }
    }
}
