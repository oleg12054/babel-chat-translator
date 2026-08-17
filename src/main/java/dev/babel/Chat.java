package dev.babel;

import io.papermc.paper.chat.ChatRenderer;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Одно сообщение — столько прочтений, сколько языков в чате.
 *
 * <p><b>Как строка доезжает до каждого своя.</b> Получатели перевода вынимаются
 * из списка зрителей и получают своё сообщение напрямую, см. {@link #deliver}.
 * Первая версия полагалась на {@link ChatRenderer} — он обещает вызов на
 * каждого зрителя, — и это оказалось неправдой на живом сервере: строка
 * рисовалась один раз и уходила всем одинаковая. Оформление у рисовальщика
 * по-прежнему берётся, так что серверный формат чата сохраняется.
 *
 * <p>Событие берётся последним ({@code HIGHEST}) — к этому времени формат уже
 * назначен тем плагином, который его ставит.
 *
 * <p><b>Перевод делается ДО показа, а не после.</b> Соблазн ответить сразу и
 * дослать перевод строкой ниже велик, но тогда каждое сообщение в чате двоится,
 * а половина разговора едет с чужим отставанием. Событие асинхронное — ждать в
 * нём можно, главный поток стоит в стороне. Ждём один раз на все языки сразу и
 * не дольше {@link Rules#timeoutMs()}: не ответили — показываем оригинал, как
 * будто плагина нет.
 *
 * <p><b>Подпись сообщения при этом теряется</b> — изменённый текст сервер
 * отправляет как системный. Это цена перевода вообще: подписан клиентским
 * ключом ровно тот текст, который человек напечатал, и другого подписать нельзя.
 */
final class Chat implements Listener {

    private static final PlainTextComponentSerializer PLAIN =
            PlainTextComponentSerializer.plainText();

    /** Реже раза в минуту об одной и той же беде в логе писать незачем. */
    private static final long COMPLAIN_EVERY_MS = 60_000L;

    private final Plugin plugin;
    private final Tongues tongues;
    private final Cache cache;
    private final Engine engine;
    private final Rules rules;

    private volatile long complainedAt;

    Chat(Plugin plugin, Tongues tongues, Cache cache, Engine engine, Rules rules) {
        this.plugin = plugin;
        this.tongues = tongues;
        this.cache = cache;
        this.engine = engine;
        this.rules = rules;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        // Событие бывает и синхронным — когда чат шлёт плагин. Тогда мы в
        // главном потоке, и ждать сеть здесь означает уронить tps всего сервера.
        if (!event.isAsynchronous()) {
            return;
        }

        String text = PLAIN.serialize(event.message()).trim();
        if (text.isEmpty() || text.length() > rules.maxLength()
                || Script.letters(text) < rules.minLetters()) {
            return;
        }

        String guess = Script.guess(text);
        Set<String> targets = targets(event, guess);
        if (targets.isEmpty()) {
            return;
        }

        Map<String, Said> shown = translate(text, targets, guess);
        if (rules.debug()) {
            // Одна строка на сообщение, и в ней весь путь решения: что за язык
            // сочли своим, кому переводили и что вышло. Без неё «не работает»
            // невозможно отличить от «нечего было переводить».
            plugin.getLogger().info("«" + text + "» язык=" + (guess == null ? "?" : guess)
                    + " кому=" + targets + " вышло=" + shown);
        }
        if (shown.isEmpty()) {
            return;
        }

        deliver(event, shown, text);
    }

    /**
     * Каждому свою строку — руками, а не через рисовальщика.
     *
     * <p><b>Почему не {@link ChatRenderer}, хотя он для этого и сделан.</b> Он
     * обещает вызов на каждого зрителя, но обещание держит не всегда: в живом
     * бою обнаружилось, что строка рисуется ОДИН раз и уходит всем одинаковая.
     * Выдала это консоль — она не игрок, переводить ей нечего, а в логе стояла
     * переведённая фраза. Пока рисовальщик считался главным, половина разговора
     * приходила на чужом языке, и выглядело это как «перевод не работает».
     *
     * <p>Поэтому получатели перевода вынимаются из рассылки и получают своё
     * сообщение напрямую. Оформление берётся у того же рисовальщика — префикс,
     * ник и цвета остаются серверными, — но отправка наша, и зависеть ей больше
     * не от чего.
     *
     * <p>Остальные (консоль, тот, кому переводить нечего) остаются в списке и
     * получают оригинал обычным путём.
     */
    private void deliver(AsyncChatEvent event, Map<String, Said> shown, String text) {
        ChatRenderer renderer = event.renderer();
        Player source = event.getPlayer();
        Component display = source.displayName();
        java.util.Iterator<Audience> viewers = event.viewers().iterator();
        while (viewers.hasNext()) {
            if (!(viewers.next() instanceof Player reader)) {
                continue;
            }
            if (!rules.own() && reader.equals(source)) {
                continue;
            }
            String mine = tongues.of(reader);
            Said said = shown.get(mine);
            if (said == null) {
                continue;
            }
            Component line = renderer.render(source, display,
                    Component.text(said.text()), reader);
            // Сначала вынуть, потом отправить — порядок здесь не вкусовой.
            // Оставшийся в списке получил бы ту же фразу дважды, на двух языках
            // подряд; а если вынуть не дадут вовсе, лучше не отправить ничего и
            // оставить человеку оригинал, чем показать ему двойника.
            viewers.remove();
            reader.sendMessage(rules.marker() ? line.append(mark(said, text, mine)) : line);
        }
    }

    /**
     * На какие языки вообще надо переводить это сообщение.
     *
     * <p>Здесь же снимается основная часть работы: если побуквенная догадка
     * уверенно совпала с языком читающего, запроса не будет вовсе — ни
     * задержки, ни трафика. Двое русских между собой плагина не заметят.
     */
    private Set<String> targets(AsyncChatEvent event, String guess) {
        Set<String> targets = new HashSet<>();
        for (Audience viewer : event.viewers()) {
            if (!(viewer instanceof Player reader)
                    || (!rules.own() && reader.equals(event.getPlayer()))) {
                continue;
            }
            String mine = tongues.of(reader);
            if (Tongues.OFF.equals(mine) || mine.equals(guess)) {
                continue;
            }
            targets.add(mine);
        }
        return targets;
    }

    /**
     * Перевести на все нужные языки разом.
     *
     * <p>Запросы уходят вместе и ждутся одним таймаутом: три языка — это три
     * запроса, но одно ожидание. Не успевший к сроку просто не попадёт в ответ,
     * и его читатель увидит оригинал.
     */
    private Map<String, Said> translate(String text, Set<String> targets, String guess) {
        Map<String, Said> shown = new HashMap<>();
        Map<String, CompletableFuture<Said>> asked = new HashMap<>();

        for (String to : targets) {
            Said known = cache.get(to, text);
            if (known != null) {
                keep(shown, to, known, text, guess);
                continue;
            }
            asked.put(to, engine.say(text, to).handle((said, error) -> {
                if (error != null) {
                    complain(error);
                    return null;
                }
                return said;
            }));
        }

        if (!asked.isEmpty()) {
            try {
                CompletableFuture.allOf(asked.values().toArray(new CompletableFuture[0]))
                        .get(rules.timeoutMs(), TimeUnit.MILLISECONDS);
            } catch (TimeoutException | ExecutionException slow) {
                // Не успели — покажем то, что успело. Оставшиеся запросы
                // доедут сами и лягут в кэш: следующему такому сообщению
                // ждать уже не придётся.
                //
                // Уровень WARNING, а не FINE, и это исправление своей же
                // ошибки: с FINE лог молчал, и «перевода нет» выглядело как
                // «плагин не работает» без единой зацепки. Молчаливых путей
                // здесь больше нет.
                complain(new IllegalStateException("не уложился в " + rules.timeoutMs() + " мс"));
            } catch (InterruptedException stopped) {
                // Сервер гасят посреди сообщения. Флаг возвращаем на место и
                // уходим: тут нам уже нечего делать.
                Thread.currentThread().interrupt();
                return shown;
            }
            asked.forEach((to, future) -> {
                Said said = future.getNow(null);
                if (said != null) {
                    cache.put(to, text, said);
                    keep(shown, to, said, text, guess);
                }
            });
        }
        return shown;
    }

    /**
     * Показывать ли этот перевод.
     *
     * <p>Движок мог ответить «это и так русский» или вернуть ту же строку —
     * тогда пометка была бы враньём: перевода не было.
     */
    private void keep(Map<String, Said> shown, String to, Said said, String text, String guess) {
        if (said.from().equalsIgnoreCase(to) || said.text().equalsIgnoreCase(text)) {
            return;
        }
        String from = said.from().isEmpty() ? (guess == null ? "" : guess) : said.from();
        shown.put(to, new Said(said.text(), from));
    }

    /** Серая пометка в конце строки: откуда и куда, а под курсором — оригинал. */
    private Component mark(Said said, String original, String to) {
        String from = said.from().isEmpty() ? "?" : said.from().toUpperCase(Locale.ROOT);
        Component tag = Component.text(" [" + from + "→" + to.toUpperCase(Locale.ROOT) + "]",
                NamedTextColor.DARK_GRAY);
        if (!rules.hover()) {
            return tag;
        }
        return tag.hoverEvent(HoverEvent.showText(
                Component.text(original, NamedTextColor.WHITE)
                        .append(Component.newline())
                        .append(Component.text("машинный перевод", NamedTextColor.GRAY))));
    }

    private void complain(Throwable error) {
        long now = System.currentTimeMillis();
        if (now - complainedAt < COMPLAIN_EVERY_MS) {
            return;
        }
        complainedAt = now;
        Throwable real = error.getCause() == null ? error : error.getCause();
        plugin.getLogger().warning(engine.name() + " не ответил: " + real.getMessage()
                + " — чат пока идёт без перевода");
    }
}
