import java.util.concurrent.Semaphore;

public class EsteiraCircular {

    private final Object[] buffer;
    private final int capacidade;
    private int cabeca = 0;
    private int cauda = 0;
    private final Semaphore mutex;
    private final Semaphore vazios;
    private final Semaphore cheios;

    public EsteiraCircular(int capacidade) {
        this.capacidade = capacidade;
        this.buffer = new Object[capacidade];
        this.mutex = new Semaphore(1);
        this.vazios = new Semaphore(capacidade);
        this.cheios = new Semaphore(0);
    }

    public void colocar(Object item) throws InterruptedException {
        vazios.acquire();
        mutex.acquire();
        buffer[cauda] = item;
        cauda = (cauda + 1) % capacidade;
        mutex.release();
        cheios.release();
    }

    public Object retirar() throws InterruptedException {
        cheios.acquire();
        mutex.acquire();
        Object item = buffer[cabeca];
        buffer[cabeca] = null;
        cabeca = (cabeca + 1) % capacidade;
        mutex.release();
        vazios.release();
        return item;
    }

    public int getCapacidade() {
        return capacidade;
    }

    public Semaphore getVazios() {
        return vazios;
    }
}
