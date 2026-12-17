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
import java.util.Locale;

public class ClientHandler implements Runnable {
    private static final Logger log = LoggerFactory.getLogger(ClientHandler.class);

    private final Socket socket;
    private final Server server;

    private BufferedReader in;
    private PrintWriter out;
    private volatile boolean closing = false;
    private String nickname;

    public ClientHandler(Socket socket, Server server) {
        this.socket = socket;
        this.server = server;
    }

    @Override
    public void run() {
        try {
            in = new BufferedReader(new InputStreamReader(
                    socket.getInputStream(), StandardCharsets.UTF_8));
            out = new PrintWriter(new OutputStreamWriter(
                    socket.getOutputStream(), StandardCharsets.UTF_8), true);

            if (!register()) {
                return;
            }

            String line;
            while ((line = in.readLine()) != null) {
                handle(line);
            }
        } catch (IOException e) {
            if (!closing) {
                log.error("Ошибка ввода-вывода у клиента {}", nickname, e);
            }
        } catch (RuntimeException e) {
            log.error("Непредвиденная ошибка у клиента {}", nickname, e);
        } finally {
            disconnect();
        }
    }

    /** Читает никнейм, при ошибке просит повторить. */
    private boolean register() throws IOException {
        while (true) {
            String name = in.readLine();
            if (name == null) {
                return false;
            }
            name = name.trim();

            if (!Protocol.isValidNickname(name)) {
                send(Protocol.ERROR_PREFIX
                        + "Некорректный никнейм: 1-20 букв, цифр, '_' или '-'");
                log.warn("Некорректный никнейм при регистрации: '{}'", name);
                continue;
            }

            if (!server.register(name, this)) {
                send(Protocol.ERROR_PREFIX + "Никнейм уже занят");
                log.warn("Попытка занять существующий никнейм: {}", name);
                continue;
            }

            nickname = name;
            send(Protocol.OK);
            log.info("Пользователь подключился: {}", nickname);
            server.broadcast(Protocol.systemMessage(
                    nickname + " присоединился к чату"), null);
            return true;
        }
    }

    /** Потокобезопасная отправка строки клиенту. */
    public void send(String message) {
        synchronized (this) {
            if (out != null) {
                out.println(message);
            }
        }
    }

    private void handle(String line) {
        if (line.isBlank()) {
            return;
        }

        int idx = line.indexOf(':');
        String command = (idx < 0 ? line : line.substring(0, idx))
                .trim().toUpperCase(Locale.ROOT);

        switch (command) {
            case Protocol.CMD_QUIT -> closeQuietly();
            case Protocol.CMD_LIST -> handleList();
            case Protocol.CMD_ALL -> {
                if (idx < 0) {
                    send(Protocol.ERROR_PREFIX + "Ожидается формат ALL:текст");
                    return;
                }
                handleBroadcast(line.substring(idx + 1).trim());
            }
            case Protocol.CMD_MSG -> handlePrivate(line, idx);
            default -> {
                log.warn("Неизвестная команда от {}: {}", nickname, line);
                send(Protocol.ERROR_PREFIX + "Неизвестная команда");
            }
        }
    }

    private void handleList() {
        List<String> others = server.getOtherNicknames(nickname);
        send(Protocol.USERS_PREFIX + String.join(",", others));
    }

    private void handlePrivate(String line, int firstColon) {
        if (firstColon < 0) {
            send(Protocol.ERROR_PREFIX + "Ожидается формат MSG:получатель:текст");
            return;
        }

        String rest = line.substring(firstColon + 1);
        int secondColon = rest.indexOf(':');
        if (secondColon < 0) {
            send(Protocol.ERROR_PREFIX + "Ожидается формат MSG:получатель:текст");
            return;
        }

        String recipient = rest.substring(0, secondColon).trim();
        String text = rest.substring(secondColon + 1).trim();

        if (recipient.isEmpty() || text.isEmpty()) {
            send(Protocol.ERROR_PREFIX + "Получатель и текст не могут быть пустыми");
            log.warn("Пустое личное сообщение от {} (получатель='{}')",
                    nickname, recipient);
            return;
        }

        ClientHandler target = server.getClient(recipient);
        if (target == null) {
            send(Protocol.ERROR_PREFIX + "Пользователь '" + recipient + "' не найден");
            log.warn("Получатель не найден: {} -> {}", nickname, recipient);
            return;
        }

        String message = Protocol.privateMessage(nickname, recipient, text);
        target.send(message);
        if (target != this) {
            send(message); // отправитель тоже видит своё сообщение
        }
        log.info("Личное сообщение: {} -> {}: {}", nickname, recipient, text);
    }

    private void handleBroadcast(String text) {
        if (text.isEmpty()) {
            send(Protocol.ERROR_PREFIX + "Текст сообщения не может быть пустым");
            log.warn("Пустое широковещательное сообщение от {}", nickname);
            return;
        }

        server.broadcast(Protocol.broadcastMessage(nickname, text), null);
        log.info("Широковещательное сообщение: {} -> ALL: {}", nickname, text);
    }

    private void disconnect() {
        closeQuietly();
        if (nickname != null && server.unregister(nickname, this)) {
            log.info("Пользователь отключился: {}", nickname);
            server.broadcast(Protocol.systemMessage(
                    nickname + " покинул чат"), null);
        }
    }

    private void closeQuietly() {
        closing = true;
        try {
            if (socket != null && !socket.isClosed()) {
                socket.close();
            }
        } catch (IOException e) {
            log.warn("Ошибка при закрытии сокета {}: {}", nickname, e.getMessage());
        }
    }
}