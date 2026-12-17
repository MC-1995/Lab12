package chat;

import java.util.regex.Pattern;

/**
 * Общие константы и правила протокола клиент-сервер.
 *
 * Команды клиента (по одной строке):
 *   <никнейм>                 — первая строка при подключении
 *   LIST                      — запросить список пользователей
 *   ALL:<текст>               — широковещательное сообщение
 *   MSG:<получатель>:<текст>  — личное сообщение
 *   QUIT                      — отключиться
 *
 * Ответы сервера:
 *   OK
 *   ERROR:<причина>
 *   USERS:<ник1>,<ник2>,...
 *   [отправитель -> получатель]: текст
 *   [отправитель -> ALL]: текст
 *   [SERVER -> ALL]: текст
 */
public final class Protocol {
    public static final int DEFAULT_PORT = 8080;

    public static final String OK = "OK";
    public static final String ERROR_PREFIX = "ERROR:";
    public static final String USERS_PREFIX = "USERS:";

    public static final String CMD_LIST = "LIST";
    public static final String CMD_QUIT = "QUIT";
    public static final String CMD_ALL  = "ALL";
    public static final String CMD_MSG  = "MSG";

    private static final Pattern NICKNAME_PATTERN =
            Pattern.compile("[\\p{L}\\p{N}_-]{1,20}");

    private Protocol() {
    }

    public static boolean isValidNickname(String nickname) {
        return nickname != null && NICKNAME_PATTERN.matcher(nickname).matches();
    }

    public static String privateMessage(String from, String to, String text) {
        return "[" + from + " -> " + to + "]: " + text;
    }

    public static String broadcastMessage(String from, String text) {
        return "[" + from + " -> ALL]: " + text;
    }

    public static String systemMessage(String text) {
        return "[SERVER -> ALL]: " + text;
    }
}