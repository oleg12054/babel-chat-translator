package dev.babel;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

/**
 * LibreTranslate — свой сервер, никуда не выходящий.
 *
 * <p>Поднимается докером на той же машине; модели лежат рядом, интернет не
 * нужен, лимитов нет вовсе. Платим качеством: это не Google, простые фразы
 * переводит хорошо, шутки и сленг — как получится.
 *
 * <pre>
 *   docker run -d -p 5000:5000 libretranslate/libretranslate --load-only ru,uk,en
 * </pre>
 *
 * <p>Ключ нужен только если сервер запущен с {@code --api-keys}; своему,
 * стоящему на 127.0.0.1, он ни к чему.
 */
final class Libre implements Engine {

    private final HttpClient http;
    private final Duration timeout;
    private final String url;
    private final String key;

    Libre(HttpClient http, Duration timeout, String url, String key) {
        this.http = http;
        this.timeout = timeout;
        // Слэш на конце — самая частая опечатка в адресе, и она даёт 404 без
        // объяснений. Дешевле снять его здесь, чем однажды искать глазами.
        this.url = url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
        this.key = key;
    }

    @Override
    public String name() {
        return "libretranslate";
    }

    @Override
    public CompletableFuture<Said> say(String text, String to) {
        JsonObject body = new JsonObject();
        body.addProperty("q", text);
        body.addProperty("source", "auto");
        body.addProperty("target", to);
        body.addProperty("format", "text");
        if (!key.isBlank()) {
            body.addProperty("api_key", key);
        }

        HttpRequest request = HttpRequest.newBuilder(URI.create(url + "/translate"))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))
                .build();

        return http.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(response -> {
                    if (response.statusCode() / 100 != 2) {
                        throw new IllegalStateException("LibreTranslate ответил "
                                + response.statusCode() + " (" + url + ")");
                    }
                    return parse(response.body());
                });
    }

    static Said parse(String body) {
        JsonObject root = JsonParser.parseString(body).getAsJsonObject();
        if (!root.has("translatedText")) {
            throw new IllegalStateException("в ответе LibreTranslate нет перевода");
        }
        String said = root.get("translatedText").getAsString();
        String from = "";
        if (root.has("detectedLanguage") && root.get("detectedLanguage").isJsonObject()) {
            JsonObject detected = root.getAsJsonObject("detectedLanguage");
            if (detected.has("language")) {
                from = detected.get("language").getAsString();
            }
        }
        return new Said(said, Said.code(from));
    }
}
