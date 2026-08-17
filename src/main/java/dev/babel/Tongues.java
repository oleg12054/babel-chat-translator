package dev.babel;

import org.bukkit.NamespacedKey;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Кто на каком языке читает.
 *
 * <p><b>Спрашивать никого не надо.</b> Клиент Minecraft сам сообщает серверу
 * выбранный в настройках язык — тот самый, на котором игрок видит «Инвентарь» и
 * «Одиночная игра». Это и есть ответ на вопрос «какой язык твой», данный
 * заранее и без единой команды. Плагин, который вместо этого встречает новичка
 * просьбой выбрать язык, спрашивает то, что ему уже сказали.
 *
 * <p><b>Команда нужна меньшинству, и потому она есть.</b> Играют с английским
 * клиентом по привычке, а читают по-русски; сидят с чужого аккаунта; просто не
 * хотят перевода. {@code /lang} перекрывает клиент, {@code /lang off} выключает
 * перевод целиком. Выбор переживает перезаход — иначе его пришлось бы делать
 * каждый вечер заново.
 *
 * <p><b>Выбор виден и другим плагинам.</b> Он же пишется игроку в
 * {@code babel:lang} — в тот самый контейнер, который сервер хранит рядом с
 * инвентарём. Это делает {@code /lang} одной командой на весь сервер: соседний
 * покемон-плагин читает ту же метку и называет Бульбазавра так, как человек
 * попросил здесь. Метка, а не общий класс, выбрана нарочно — плагины остаются
 * незнакомы друг с другом, и любой из них можно снять, не сломав второй.
 *
 * <p>Читают отсюда потоки асинхронного чата, пишет главный поток из команды,
 * поэтому карта потокобезопасная.
 */
final class Tongues implements Listener {

    /** «Мне не переводить»: не язык, а его отсутствие. */
    static final String OFF = "off";

    private final Plugin plugin;
    private final String fallback;
    private final File file;
    private final NamespacedKey mark;
    private final Map<UUID, String> chosen = new ConcurrentHashMap<>();

    Tongues(Plugin plugin, String fallback) {
        this.plugin = plugin;
        this.fallback = valid(fallback) ? fallback : "ru";
        this.file = new File(plugin.getDataFolder(), "langs.yml");
        this.mark = new NamespacedKey(plugin, "lang");
        load();
    }

    /**
     * Язык этого игрока: его выбор, а если выбора не было — язык клиента.
     *
     * @return двухбуквенный код или {@link #OFF}
     */
    String of(Player player) {
        String own = chosen.get(player.getUniqueId());
        return own != null ? own : fromClient(player);
    }

    /**
     * Что говорит клиент.
     *
     * <p>Приходит в виде {@code ru_ru}, {@code uk_ua}, {@code en_gb} — нам нужна
     * первая половина. Бывают и локали вроде {@code lol_us}: код там из трёх
     * букв, {@link #valid} его не пропустит, и такой игрок читает на языке
     * сервера — просить у движка перевод на «lolcat» значит получить 400.
     */
    String fromClient(Player player) {
        Locale locale = player.locale();
        String code = locale == null ? "" : locale.getLanguage().toLowerCase(Locale.ROOT);
        return valid(code) ? code : fallback;
    }

    /** Был ли выбор сделан руками — это меняет ответ команды, а не поведение. */
    boolean isOwnChoice(Player player) {
        return chosen.containsKey(player.getUniqueId());
    }

    void set(Player player, String code) {
        chosen.put(player.getUniqueId(), code);
        player.getPersistentDataContainer().set(mark, PersistentDataType.STRING, code);
        save();
    }

    /** Обратно к клиенту. */
    void clear(Player player) {
        chosen.remove(player.getUniqueId());
        player.getPersistentDataContainer().remove(mark);
        save();
    }

    /**
     * Метка ставится и при входе.
     *
     * <p>Выбор живёт в нашем langs.yml, а метка — у игрока, и разъехаться им
     * есть где: выбор сделан до того, как метка появилась; файл принесли с
     * другой машины; игрока откатили из бэкапа. Тот, кто читает метку, о наших
     * файлах ничего не знает и знать не должен, поэтому при каждом входе она
     * приводится в соответствие с выбором.
     */
    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        String own = chosen.get(player.getUniqueId());
        if (own == null) {
            player.getPersistentDataContainer().remove(mark);
        } else {
            player.getPersistentDataContainer().set(mark, PersistentDataType.STRING, own);
        }
    }

    static boolean valid(String code) {
        if (code == null || code.length() != 2) {
            return false;
        }
        return code.chars().allMatch(letter -> letter >= 'a' && letter <= 'z');
    }

    private void load() {
        if (!file.isFile()) {
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        for (String id : yaml.getKeys(false)) {
            try {
                chosen.put(UUID.fromString(id), yaml.getString(id, fallback));
            } catch (IllegalArgumentException broken) {
                plugin.getLogger().warning("в langs.yml строка не про игрока: " + id);
            }
        }
    }

    /**
     * Файл переписывается при каждом выборе.
     *
     * <p>Он размером в строчку на игрока, а выбор делается раз в жизни: копить
     * такую запись и терять её при падении сервера — экономия на спичках.
     */
    void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        chosen.forEach((id, code) -> yaml.set(id.toString(), code));
        try {
            if (!file.getParentFile().isDirectory() && !file.getParentFile().mkdirs()) {
                plugin.getLogger().warning("не создать папку плагина — выбор языка не сохранится");
                return;
            }
            yaml.save(file);
        } catch (IOException broken) {
            plugin.getLogger().warning("не записать langs.yml: " + broken.getMessage());
        }
    }
}
