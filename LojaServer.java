import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.Semaphore;

public class LojaServer {

    private static final String FABRICA_HOST = "localhost";
    private static final int FABRICA_PORTA = 5000;
    private static final int CAPACIDADE_ESTEIRA_LOJA = 20;
    private static final int RETRY_INTERVALO_MS = 2000;

    private static final Semaphore mutexPosicao = new Semaphore(1);
    private static int contadorPosicao = 0;

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.out.println("Uso: java LojaServer <lojaId> <porta>");
            System.exit(1);
        }

        int lojaId = Integer.parseInt(args[0]);
        int porta = Integer.parseInt(args[1]);

        EsteiraCircular esteiraLoja = new EsteiraCircular(CAPACIDADE_ESTEIRA_LOJA);

        System.out.println("=== LOJA " + lojaId + " INICIANDO na porta " + porta + " ===");
        System.out.println("Capacidade da esteira: " + CAPACIDADE_ESTEIRA_LOJA);

        Thread reabastecimento = new Thread(() -> reabastecerDeFabrica(lojaId, esteiraLoja));
        reabastecimento.setDaemon(true);
        reabastecimento.start();

        ServerSocket serverSocket = new ServerSocket(porta);
        System.out.println("[LOJA " + lojaId + "] Aguardando clientes na porta " + porta + "...\n");

        while (true) {
            Socket socket = serverSocket.accept();
            new Thread(() -> atenderCliente(socket, lojaId, esteiraLoja)).start();
        }
    }

    private static void reabastecerDeFabrica(int lojaId, EsteiraCircular esteiraLoja) {
        Socket socket = null;
        while (socket == null) {
            try {
                socket = new Socket(FABRICA_HOST, FABRICA_PORTA);
            } catch (Exception e) {
                System.out.println("[LOJA " + lojaId + "] Aguardando fabrica iniciar...");
                try {
                    Thread.sleep(RETRY_INTERVALO_MS);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }

        ObjectOutputStream outFabrica = null;
        ObjectInputStream inFabrica = null;

        try {
            outFabrica = new ObjectOutputStream(socket.getOutputStream());
            outFabrica.flush();
            inFabrica = new ObjectInputStream(socket.getInputStream());

            outFabrica.writeObject(lojaId);
            outFabrica.flush();

            System.out.println("[LOJA " + lojaId + "] Conectada a fabrica com sucesso.");

            while (true) {
                outFabrica.writeObject("GET");
                outFabrica.flush();

                Veiculo v = (Veiculo) inFabrica.readObject();

                int posicao = proximaPosicao();
                v.setPosicaoEsteiraLoja(posicao);

                esteiraLoja.colocar(v);

                outFabrica.writeObject(posicao);
                outFabrica.flush();

                System.out.println("[LOJA " + lojaId + " | RECEBIMENTO] " + v);
            }

        } catch (Exception e) {
            System.out.println("[LOJA " + lojaId + "] Conexao com fabrica encerrada: " + e.getMessage());
        } finally {
            try { if (outFabrica != null) outFabrica.close(); } catch (Exception ignored) {}
            try { if (inFabrica != null) inFabrica.close(); } catch (Exception ignored) {}
            try { socket.close(); } catch (Exception ignored) {}
        }
    }

    private static int proximaPosicao() throws InterruptedException {
        mutexPosicao.acquire();
        contadorPosicao = (contadorPosicao % CAPACIDADE_ESTEIRA_LOJA) + 1;
        int pos = contadorPosicao;
        mutexPosicao.release();
        return pos;
    }

    private static void atenderCliente(Socket socket, int lojaId, EsteiraCircular esteiraLoja) {
        ObjectOutputStream out = null;
        ObjectInputStream in = null;
        try {
            out = new ObjectOutputStream(socket.getOutputStream());
            out.flush();
            in = new ObjectInputStream(socket.getInputStream());

            while (true) {
                String request = (String) in.readObject();
                if (request != null && request.startsWith("BUY")) {
                    int clienteId = Integer.parseInt(request.split(" ")[1]);

                    Veiculo v = (Veiculo) esteiraLoja.retirar();
                    v.setClienteId(clienteId);

                    out.reset();
                    out.writeObject(v);
                    out.flush();

                    System.out.println("[LOJA " + lojaId + " | VENDA -> CLIENTE " + clienteId + "] " + v);
                }
            }
        } catch (Exception e) {
            System.out.println("[LOJA " + lojaId + " | DESCONEXAO] Cliente encerrou conexao.");
        } finally {
            try { if (out != null) out.close(); } catch (Exception ignored) {}
            try { if (in != null) in.close(); } catch (Exception ignored) {}
            try { socket.close(); } catch (Exception ignored) {}
        }
    }
}
