package dev.babel;

import org.bukkit.command.PluginCommand;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.java.JavaPlugin;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Locale;

/**
 * Перевод чата — и ничего больше.
 *
 * <p><b>Плагин намеренно ничего не знает про соседний покемон-плагин.</b> Свои
 * строки — названия приёмов, подписи в интерфейсе — переводятся словарём, а не
 * машиной: у машины «Razor Leaf» станет «Бритвенным листом» по-разному в
 * каждом окне, а ширину шрифта в интерфейсе она не считает вовсе. Это другая
 * задача, другой механизм и другой плагин. Здесь только чужая живая речь.
 *
 * <p>Всё устройство — четыре части: {@link Tongues} знает, кто на каком языке
 * читает, {@link Script} бесплатно отсекает то, что переводить не надо,
 * {@link Engine} переводит остальное, {@link Chat} собирает это в одно
 * сообщение, которое каждый видит по-своему.
 */
public final class BabelPlugin extends JavaPlugin {

    private HttpClient http;
    private volatile Tongues tongues;
    private volatile Engine engine;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        // Один клиент на весь плагин: он держит пул соединений, и создавать его
        // на каждое сообщение — значит каждый раз заново поднимать TLS.
        http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();

        rebuild();

        PluginCommand command = getCommand("lang");
        if (command != null) {
            LangCommand handler = new LangCommand(this);
            command.setExecutor(handler);
            command.setTabCompleter(handler);
        }
    }

    @Override
    public void onDisable() {
        if (tongues != null) {
            tongues.save();
        }
        if (http != null) {
            // Именно shutdownNow: close() ждёт, пока доедут все запросы, и
            // остановка сервера повисла бы на чужом молчащем адресе.
            http.shutdownNow();
        }
    }

    /**
     * Собрать всё заново по нынешнему config.yml.
     *
     * <p>Зовётся и при старте, и по {@code /lang reload}. Листенер снимается и
     * ставится новый, потому что настройки он держит в себе: иначе «перечитал»
     * означало бы «перечитал, но продолжаю ходить в старый движок».
     */
    void rebuild() {
        reloadConfig();
        HandlerList.unregisterAll(this);

        // Три секунды, а не полторы: первый запрос после старта поднимает TLS с
        // нуля, и в полторы он может не уложиться - а не уложившись, молчит.
        Duration timeout = Duration.ofMillis(Math.max(200, getConfig().getLong("timeout-ms", 3000)));
        Rules rules = new Rules(
                getConfig().getInt("min-letters", 3),
                getConfig().getInt("max-length", 256),
                timeout.toMillis(),
                getConfig().getBoolean("marker", true),
                getConfig().getBoolean("hover-original", true),
                getConfig().getBoolean("translate-my-own", true),
                getConfig().getBoolean("debug", false));

        tongues = new Tongues(this, getConfig().getString("default-language", "ru"));
        engine = engine(timeout);
        Cache cache = new Cache(Math.max(64, getConfig().getInt("cache-size", 2000)));

        getServer().getPluginManager()
                .registerEvents(new Chat(this, tongues, cache, engine, rules), this);
        // Метку babel:lang ставит сам Tongues при входе игрока - см. его onJoin.
        getServer().getPluginManager().registerEvents(tongues, this);
        getLogger().info("перевод чата включён, движок: " + engine.name()
                + ", ждём ответа до " + timeout.toMillis() + " мс");
    }

    private Engine engine(Duration timeout) {
        String choice = getConfig().getString("engine", "google-free").toLowerCase(Locale.ROOT);
        switch (choice) {
            case "deepl" -> {
                String key = getConfig().getString("deepl.key", "").trim();
                if (key.isEmpty()) {
                    getLogger().warning("engine: deepl, но ключа нет — беру google-free");
                    return new Google(http, timeout);
                }
                return new DeepL(http, timeout, key);
            }
            case "libretranslate" -> {
                String url = getConfig().getString("libretranslate.url", "http://127.0.0.1:5000");
                return new Libre(http, timeout, url,
                        getConfig().getString("libretranslate.key", ""));
            }
            case "google-free" -> {
                return new Google(http, timeout);
            }
            default -> {
                getLogger().warning("неизвестный engine: " + choice + " — беру google-free");
                return new Google(http, timeout);
            }
        }
    }

    Tongues tongues() {
        return tongues;
    }

    String engineName() {
        return engine.name();
    }
}
