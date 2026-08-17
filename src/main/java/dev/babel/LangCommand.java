package dev.babel;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@code /lang} — единственная команда плагина, и та почти никому не нужна.
 *
 * <p>Язык уже известен от клиента (см. {@link Tongues}), поэтому команда решает
 * только исключения: играю с английским клиентом, а читать хочу по-русски; или
 * не хочу перевода вовсе.
 *
 * <p>Двухбуквенный код не проверяется по списку языков нарочно. Список пришлось
 * бы держать в двух местах — здесь и в движке, — и он разошёлся бы в первый же
 * день. Неизвестный код просто не переведётся, и это видно сразу.
 */
final class LangCommand implements CommandExecutor, TabCompleter {

    /** Что предлагать по Tab. Не ограничение, а подсказка для частых случаев. */
    private static final List<String> COMMON =
            List.of("auto", "off", "ru", "uk", "en", "be", "pl", "de", "fr", "es");

    private final BabelPlugin plugin;

    LangCommand(BabelPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        Tongues tongues = plugin.tongues();

        if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission("babel.admin")) {
                sender.sendMessage(Component.text("Это не твоя команда.", NamedTextColor.RED));
                return true;
            }
            plugin.rebuild();
            sender.sendMessage(Component.text("Babel перечитан: движок " + plugin.engineName() + ".",
                    NamedTextColor.GREEN));
            return true;
        }

        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Из консоли доступно только /lang reload."));
            return true;
        }

        if (args.length == 0) {
            String mine = tongues.of(player);
            if (Tongues.OFF.equals(mine)) {
                player.sendMessage(Component.text("Тебе ничего не переводят. "
                        + "/lang auto — вернуть перевод.", NamedTextColor.GRAY));
                return true;
            }
            String where = tongues.isOwnChoice(player) ? "твой выбор" : "язык клиента";
            player.sendMessage(Component.text("Читаешь чат на «" + mine + "» (" + where + "). ",
                            NamedTextColor.GRAY)
                    .append(Component.text("/lang en — сменить, /lang off — не переводить.",
                            NamedTextColor.DARK_GRAY)));
            return true;
        }

        String want = args[0].toLowerCase(Locale.ROOT);
        if (want.equals("auto")) {
            tongues.clear(player);
            player.sendMessage(Component.text("Снова беру язык у клиента: «"
                    + tongues.fromClient(player) + "».", NamedTextColor.GREEN));
            return true;
        }
        if (want.equals(Tongues.OFF)) {
            tongues.set(player, Tongues.OFF);
            player.sendMessage(Component.text("Больше ничего тебе не перевожу.",
                    NamedTextColor.GREEN));
            return true;
        }
        if (!Tongues.valid(want)) {
            player.sendMessage(Component.text("Язык — это две латинские буквы: ru, uk, en. "
                    + "Ещё есть auto и off.", NamedTextColor.RED));
            return true;
        }
        tongues.set(player, want);
        player.sendMessage(Component.text("Теперь чат приходит тебе на «" + want + "»"
                + " — и имена существ тоже, если сервер их показывает.",
                NamedTextColor.GREEN));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label,
                                      String[] args) {
        if (args.length != 1) {
            return List.of();
        }
        List<String> all = new ArrayList<>(COMMON);
        if (sender.hasPermission("babel.admin")) {
            all.add("reload");
        }
        String start = args[0].toLowerCase(Locale.ROOT);
        return all.stream().filter(one -> one.startsWith(start)).toList();
    }
}
