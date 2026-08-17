package dev.babel;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

/**
 * Google без ключа — та самая точка, которой живёт браузерный переводчик.
 *
 * <p><b>Что это.</b> {@code translate_a/single} — внутренний адрес Google
 * Translate: ни регистрации, ни ключа, ни счёта. Качество ровно то же, что на
 * translate.google.com, включая пару русский/украинский.
 *
 * <p><b>Чем платим.</b> Адрес неофициальный. Он не обещает работать завтра и
 * при большом потоке отвечает 429 по IP. Для чата на десяток человек это сотни
 * запросов в день — величина, которой Google не замечает; для публичного
 * сервера на сотни игроков нужен ключ, и тогда {@code engine: deepl}.
 *
 * <p><b>Ответ — массив без имён полей</b>, вот такой:
 * <pre>
 *   [[["привет","привіт",null,null,10]],null,"uk", ... ]
 *     └ куски перевода: [перевод, оригинал]        └ определённый язык
 * </pre>
 * Длинная фраза приезжает несколькими кусками — их надо склеить, иначе от
 * сообщения останется первое предложение. Разбор вынесен в {@link #parse}
 * отдельно от сети: это единственное место, где формат может однажды
 * поменяться, и проверять его надо строкой, а не сервером.
 */
final class Google implements Engine {

    /**
     * Без узнаваемого User-Agent адрес отвечает 403.
     *
     * <p>Java-клиент по умолчанию представляется своим именем, и на такое имя
     * там смотрят косо.
     */
    private static final String AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko)"
                    + " Chrome/124.0 Safari/537.36";

    private final HttpClient http;
    private final Duration timeout;

    Google(HttpClient http, Duration timeout) {
        this.http = http;
        this.timeout = timeout;
    }

    @Override
    public String name() {
        return "google-free";
    }

    @Override
    public CompletableFuture<Said> say(String text, String to) {
        URI where = URI.create("https://translate.googleapis.com/translate_a/single"
                + "?client=gtx&sl=auto&dt=t"
                + "&tl=" + URLEncoder.encode(to, StandardCharsets.UTF_8)
                + "&q=" + URLEncoder.encode(text, StandardCharsets.UTF_8));
        HttpRequest request = HttpRequest.newBuilder(where)
                .timeout(timeout)
                .header("User-Agent", AGENT)
                .GET()
                .build();
        return http.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(response -> {
                    if (response.statusCode() / 100 != 2) {
                        throw new IllegalStateException("Google ответил " + response.statusCode()
                                + (response.statusCode() == 429
                                        ? " — это ограничение по IP, поставь ключ (engine: deepl)"
                                        : ""));
                    }
                    return parse(response.body());
                });
    }

    /** Разбор ответа. Отдельно от сети — чтобы его можно было проверить строкой. */
    static Said parse(String body) {
        JsonArray top = JsonParser.parseString(body).getAsJsonArray();

        StringBuilder said = new StringBuilder();
        JsonElement pieces = top.isEmpty() ? null : top.get(0);
        if (pieces != null && pieces.isJsonArray()) {
            for (JsonElement piece : pieces.getAsJsonArray()) {
                if (!piece.isJsonArray()) {
                    continue;
                }
                JsonArray pair = piece.getAsJsonArray();
                if (!pair.isEmpty() && pair.get(0).isJsonPrimitive()) {
                    said.append(pair.get(0).getAsString());
                }
            }
        }
        if (said.isEmpty()) {
            throw new IllegalStateException("в ответе Google нет перевода: " + shorten(body));
        }

        String from = "";
        if (top.size() > 2 && top.get(2).isJsonPrimitive()) {
            from = top.get(2).getAsString();
        }
        return new Said(said.toString(), Said.code(from));
    }

    private static String shorten(String body) {
        return body.length() <= 200 ? body : body.substring(0, 200) + "…";
    }
}
