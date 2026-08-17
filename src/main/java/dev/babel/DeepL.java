package dev.babel;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/**
 * DeepL — когда нужен официальный адрес и лучшее качество на нашей паре языков.
 *
 * <p>Бесплатный ключ даёт 500 000 знаков в месяц; чат столько не наговаривает
 * и за полгода. Ключ бесплатного тарифа кончается на {@code :fx}, и по этому
 * суффиксу выбирается адрес — отдельной настройки не нужно, а ошибиться в ней
 * можно только молча (запросы уходят и возвращаются 403).
 */
final class DeepL implements Engine {

    private final HttpClient http;
    private final Duration timeout;
    private final String key;

    DeepL(HttpClient http, Duration timeout, String key) {
        this.http = http;
        this.timeout = timeout;
        this.key = key;
    }

    @Override
    public String name() {
        return "deepl";
    }

    @Override
    public CompletableFuture<Said> say(String text, String to) {
        JsonArray texts = new JsonArray();
        texts.add(text);
        JsonObject body = new JsonObject();
        body.add("text", texts);
        body.addProperty("target_lang", target(to));

        String host = key.endsWith(":fx") ? "https://api-free.deepl.com" : "https://api.deepl.com";
        HttpRequest request = HttpRequest.newBuilder(URI.create(host + "/v2/translate"))
                .timeout(timeout)
                .header("Authorization", "DeepL-Auth-Key " + key)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))
                .build();

        return http.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(response -> {
                    if (response.statusCode() / 100 != 2) {
                        throw new IllegalStateException("DeepL ответил " + response.statusCode()
                                + (response.statusCode() == 456 ? " — месячный лимит исчерпан" : "")
                                + (response.statusCode() == 403 ? " — ключ не принят" : ""));
                    }
                    return parse(response.body());
                });
    }

    static Said parse(String body) {
        JsonObject root = JsonParser.parseString(body).getAsJsonObject();
        JsonArray list = root.getAsJsonArray("translations");
        if (list == null || list.isEmpty()) {
            throw new IllegalStateException("в ответе DeepL нет перевода");
        }
        JsonObject first = list.get(0).getAsJsonObject();
        String said = first.get("text").getAsString();
        String from = first.has("detected_source_language")
                ? first.get("detected_source_language").getAsString()
                : "";
        return new Said(said, Said.code(from));
    }

    /**
     * Код языка в том виде, в каком его хочет DeepL.
     *
     * <p>Для английского и португальского там требуют указать, какой именно:
     * просто {@code EN} принимается, но помечено устаревшим и однажды перестанет.
     */
    private static String target(String to) {
        String code = to.toUpperCase(Locale.ROOT);
        return switch (code) {
            case "EN" -> "EN-US";
            case "PT" -> "PT-PT";
            default -> code;
        };
    }
}
