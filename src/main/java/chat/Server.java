package chat;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class Server {
    private static final Logger log = LoggerFactory.getLogger(Server.class);

    /** Подключённые клиенты: никнейм -> обработчик. */
    private final Map<String, ClientHandler> clients = new ConcurrentHashMap<>();

    /** Пул потоков: каждый клиент обслуживается отдельным потоком. */
    private final ExecutorService pool = Executors.newCachedThreadPool();

    public static void main(String[] args) {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : Protocol.DEFAULT_PORT;
        try {
            new Server().start(port);
        } catch (IOException e) {
            log.error("Не удалось запустить сервер", e);
            System.err.println("Не удалось запустить сервер: " + e.getMessage());
        }
    }

    public void start(int port) throws IOException {
        try (ServerSocket serverSocket = new ServerSocket(port)) {
            log.info("Сервер запущен на порту {}", port);
            while (!serverSocket.isClosed()) {
                Socket socket = serverSocket.accept();
                log.info("Новое подключение: {}", socket.getRemoteSocketAddress());
                pool.submit(new ClientHandler(socket, this));
            }
        } finally {
            pool.shutdownNow();
        }
    }

    /** Атомарно регистрирует никнейм. false — никнейм уже занят. */
    public boolean register(String nickname, ClientHandler handler) {
        return clients.putIfAbsent(nickname, handler) == null;
    }

    /** Удаляет клиента, только если за никнеймом закреплён именно этот handler. */
    public boolean unregister(String nickname, ClientHandler handler) {
        return clients.remove(nickname, handler);
    }

    public ClientHandler getClient(String nickname) {
        return clients.get(nickname);
    }

    public List<String> getOtherNicknames(String nickname) {
        return clients.keySet().stream()
                .filter(n -> !n.equals(nickname))
                .sorted()
                .toList();
    }

    public void broadcast(String message, ClientHandler exclude) {
        clients.values().forEach(client -> {
            if (client != exclude) {
                client.send(message);
            }
        });
    }
}