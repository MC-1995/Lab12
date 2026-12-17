package chat;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

public class Client {
    private static final Logger log = LoggerFactory.getLogger(Client.class);

    /** Очередь ответов USERS:..., чтобы не смешивать их с обычными сообщениями. */
    private final BlockingQueue<String> usersQueue = new LinkedBlockingQueue<>();

    private volatile boolean running = true;

    private Socket socket;
    private BufferedReader in;
    private PrintWriter out;
    private BufferedReader console;

    public static void main(String[] args) {
        String host = args.length > 0 ? args[0] : "localhost";
        int port = args.length > 1 ? Integer.parseInt(args[1]) : Protocol.DEFAULT_PORT;

        try {
            new Client().start(host, port);
        } catch (IOException e) {
            log.error("Ошибка подключения к серверу", e);
            System.err.println("Не удалось подключиться к " + host + ":" + port
                    + " — " + e.getMessage());
        }
    }

    public void start(String host, int port) throws IOException {
        console = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        socket = new Socket(host, port);
        in = new BufferedReader(new InputStreamReader(
                socket.getInputStream(), StandardCharsets.UTF_8));
        out = new PrintWriter(new OutputStreamWriter(
                socket.getOutputStream(), StandardCharsets.UTF_8), true);

        if (!login()) {
            close();
            return;
        }

        Thread reader = new Thread(this::readLoop, "chat-reader");
        reader.setDaemon(true);
        reader.start();

        printMenu();
        String line;
        while (running && (line = console.readLine()) != null) {
            switch (line.trim()) {
                case "1" -> sendPrivate();
                case "2" -> sendBroadcast();
                case "3" -> showUsers();
                case "0", "4", "quit", "exit" -> {
                    quit();
                    return;
                }
                default -> System.out.println(
                        "Неизвестная команда. Введите 1-4 или 0 для выхода.");
            }
            if (running) {
                printMenu();
            }
        }
        close();
    }

    private boolean login() throws IOException {
        while (true) {
            System.out.print("Введите никнейм (пустая строка — выход): ");
            String name = console.readLine();
            if (name == null) {
                return false;
            }
            name = name.trim();
            if (name.isEmpty()) {
                return false;
            }
            if (!Protocol.isValidNickname(name)) {
                System.out.println("Никнейм: 1-20 букв, цифр, '_' или '-'.");
                continue;
            }

            out.println(name);
            String response = in.readLine();
            if (response == null) {
                System.out.println("Сервер закрыл соединение.");
                return false;
            }

            if (Protocol.OK.equals(response)) {
                System.out.println("Вы вошли в чат как " + name);
                return true;
            }
            if (response.startsWith(Protocol.ERROR_PREFIX)) {
                System.out.println("Сервер: "
                        + response.substring(Protocol.ERROR_PREFIX.length()));
            } else {
                System.out.println("Неожиданный ответ сервера: " + response);
            }
        }
    }

    /** Фоновое чтение сообщений от сервера. */
    private void readLoop() {
        try {
            String line;
            while ((line = in.readLine()) != null) {
                if (line.startsWith(Protocol.USERS_PREFIX)) {
                    usersQueue.offer(line.substring(Protocol.USERS_PREFIX.length()));
                } else {
                    System.out.println(line);
                }
            }
        } catch (IOException e) {
            if (running) {
                System.out.println("Соединение с сервером потеряно: " + e.getMessage());
            }
        } finally {
            running = false;
        }
    }

    private void sendPrivate() throws IOException {
        List<String> users = requestUsers();
        if (users == null) {
            return;
        }
        if (users.isEmpty()) {
            System.out.println("Нет других подключённых пользователей.");
            return;
        }

        System.out.println("Подключённые пользователи:");
        for (int i = 0; i < users.size(); i++) {
            System.out.printf("  %d) %s%n", i + 1, users.get(i));
        }

        System.out.print("Никнейм получателя: ");
        String recipient = readLine();
        if (recipient == null) {
            return;
        }
        if (!users.contains(recipient)) {
            System.out.println("Пользователь '" + recipient + "' отсутствует в списке.");
            return;
        }

        System.out.print("Текст сообщения: ");
        String text = readLine();
        if (text == null || text.isEmpty()) {
            System.out.println("Пустое сообщение не отправлено.");
            return;
        }

        out.println(Protocol.CMD_MSG + ":" + recipient + ":" + text);
    }

    private void sendBroadcast() throws IOException {
        System.out.print("Текст сообщения для всех: ");
        String text = readLine();
        if (text == null || text.isEmpty()) {
            System.out.println("Пустое сообщение не отправлено.");
            return;
        }
        out.println(Protocol.CMD_ALL + ":" + text);
    }

    private void showUsers() {
        List<String> users = requestUsers();
        if (users == null) {
            return;
        }
        if (users.isEmpty()) {
            System.out.println("Других пользователей нет.");
            return;
        }
        System.out.println("Подключённые пользователи: " + String.join(", ", users));
    }

    private List<String> requestUsers() {
        usersQueue.clear();
        out.println(Protocol.CMD_LIST);
        try {
            String response = usersQueue.poll(5, TimeUnit.SECONDS);
            if (response == null) {
                System.out.println("Сервер не ответил на запрос списка пользователей.");
                return null;
            }
            return response.isBlank() ? List.of() : List.of(response.split(","));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    private String readLine() throws IOException {
        String s = console.readLine();
        return s == null ? null : s.trim();
    }

    private void quit() {
        running = false;
        if (out != null) {
            out.println(Protocol.CMD_QUIT);
        }
        close();
        System.out.println("Вы вышли из чата.");
    }

    private void close() {
        try {
            if (socket != null && !socket.isClosed()) {
                socket.close();
            }
        } catch (IOException e) {
            log.warn("Ошибка при закрытии сокета: {}", e.getMessage());
        }
    }

    private void printMenu() {
        System.out.println();
        System.out.println("--- Меню ---");
        System.out.println("1 - личное сообщение");
        System.out.println("2 - широковещательное сообщение");
        System.out.println("3 - список пользователей");
        System.out.println("0 - выход");
        System.out.print("Выбор: ");
    }
}