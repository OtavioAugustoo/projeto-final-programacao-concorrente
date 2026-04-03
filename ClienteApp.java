import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class ClienteApp {

    private static final String[] LOJA_HOSTS = {"localhost", "localhost", "localhost"};
    private static final int[] LOJA_PORTAS = {5001, 5002, 5003};
    private static final int NUM_CLIENTES = 20;
    private static final int MIN_COMPRAS = 3;
    private static final int MAX_COMPRAS = 7;
    private static final int RETRY_INTERVALO_MS = 2000;
    private static final int PAUSA_ENTRE_COMPRAS_MS = 1000;

    public static void main(String[] args) {
        System.out.println("=== CLIENTES INICIANDO (" + NUM_CLIENTES + " clientes) ===\n");
        for (int i = 1; i <= NUM_CLIENTES; i++) {
            final int clienteId = i;
            new Thread(() -> executarCliente(clienteId)).start();
        }
    }

    private static void executarCliente(int clienteId) {
        Random rng = new Random();
        List<Veiculo> garagem = new ArrayList<>();
        int numCompras = MIN_COMPRAS + rng.nextInt(MAX_COMPRAS - MIN_COMPRAS + 1);

        System.out.println("[CLIENTE " + clienteId + "] Iniciado. Plano: comprar " + numCompras + " veiculo(s).");

        for (int i = 0; i < numCompras; i++) {
            boolean comprado = false;
            while (!comprado) {
                int lojaIdx = rng.nextInt(LOJA_HOSTS.length);
                int lojaId = lojaIdx + 1;

                Socket socket = null;
                ObjectOutputStream out = null;
                ObjectInputStream in = null;

                try {
                    socket = new Socket(LOJA_HOSTS[lojaIdx], LOJA_PORTAS[lojaIdx]);
                    out = new ObjectOutputStream(socket.getOutputStream());
                    out.flush();
                    in = new ObjectInputStream(socket.getInputStream());

                    out.writeObject("BUY " + clienteId);
                    out.flush();

                    Veiculo v = (Veiculo) in.readObject();
                    garagem.add(v);

                    System.out.println("[CLIENTE " + clienteId + " | COMPRA #" + (i + 1) + " na LOJA " + lojaId + "] " + v);
                    System.out.println("[CLIENTE " + clienteId + " | GARAGEM] Total atual: " + garagem.size() + " veiculo(s)");

                    comprado = true;

                } catch (Exception e) {
                    System.out.println("[CLIENTE " + clienteId + "] Loja " + lojaId + " indisponivel. Tentando novamente...");
                    try {
                        Thread.sleep(RETRY_INTERVALO_MS);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                } finally {
                    try { if (out != null) out.close(); } catch (Exception ignored) {}
                    try { if (in != null) in.close(); } catch (Exception ignored) {}
                    try { if (socket != null) socket.close(); } catch (Exception ignored) {}
                }
            }

            try {
                Thread.sleep(rng.nextInt(PAUSA_ENTRE_COMPRAS_MS) + 500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }

        System.out.println("\n[CLIENTE " + clienteId + " | FINALIZADO] Garagem completa com " + garagem.size() + " veiculo(s):");
        for (Veiculo v : garagem) {
            System.out.println("  " + v);
        }
    }
}
