package dev.babel;

import java.util.Locale;
import java.util.Set;

/**
 * Догадка о языке по самим буквам — бесплатная и мгновенная.
 *
 * <p><b>Зачем она, если движок и сам определяет язык.</b> Затем, что определяет
 * он его ПОСЛЕ запроса. Двое русских переписываются между собой — и без этой
 * догадки каждое слово всё равно улетало бы в сеть, чтобы вернуться с ответом
 * «это русский, переводить некуда». Здесь такие случаи отсекаются, не выходя из
 * процесса: сообщение показывается без задержки и без запроса.
 *
 * <p><b>Поэтому догадка обязана молчать, когда не уверена.</b> Ошибка тут не
 * «неточность», а пропавший перевод: сказали «не надо» — человек прочитает
 * чужой язык. {@code null} значит «не знаю, спроси движок», и это нормальный,
 * частый, дешёвый ответ.
 *
 * <p><b>Главная пара — русский и английский, и решаются они разными способами.</b>
 * Кириллица против латиницы отделяет одно от другого сразу; дальше внутри
 * кириллицы русский от украинского отделяют буквы, которых нет у соседа
 * (ы э ъ ё против і ї є ґ), а английский от латинского транслита — короткий
 * список служебных слов. Транслит («privet», «kak dela») — как раз то, о чём
 * догадка обязана промолчать: букв там английских, а слов ни одного.
 */
final class Script {

    /** Буквы, которые есть в русском и которых нет в украинском. */
    private static final String RUSSIAN_ONLY = "ыэъё";

    /** И наоборот. Апостроф не в счёт: его в чате не ставят. */
    private static final String UKRAINIAN_ONLY = "іїєґ";

    /** Белорусская «ў» не встречается больше нигде — редкий, но точный признак. */
    private static final String BELARUSIAN_ONLY = "ў";

    /**
     * Слова-приметы русского и украинского: те же по смыслу, разные по написанию.
     *
     * <p>Список короткий нарочно. Каждое слово здесь — обещание «за это ручаюсь»,
     * а неверное обещание стоит дороже, чем лишний запрос к движку.
     */
    private static final Set<String> RUSSIAN_WORDS = Set.of(
            "что", "как", "это", "привет", "спасибо", "пожалуйста", "хорошо",
            "тебе", "мне", "здесь", "сейчас", "почему", "нет", "надо", "давай");

    private static final Set<String> UKRAINIAN_WORDS = Set.of(
            "що", "як", "це", "привіт", "дякую", "будь", "ласка", "добре",
            "тобі", "мені", "тут", "зараз", "чому", "треба", "давай", "гаразд");

    /**
     * Служебные слова английского.
     *
     * <p><b>Чего здесь нарочно нет.</b> «go», «da», «no», «net» — то, что в
     * русском чате пишут латиницей каждый день. Одно такое слово в списке — и
     * «go на арену» объявляется английским, а его читатель остаётся без
     * перевода. Взяты только те слова, которые в транслите не встречаются:
     * артикли, местоимения, вспомогательные глаголы, вопросительные.
     */
    private static final Set<String> ENGLISH_WORDS = Set.of(
            "the", "and", "you", "your", "are", "is", "was", "this", "that",
            "what", "how", "why", "where", "when", "who", "hello", "hey",
            "thanks", "thank", "please", "sorry", "can", "will", "would",
            "need", "want", "let", "lets", "with", "for", "from", "have",
            "has", "here", "there", "they", "them", "my", "me", "we", "our",
            "good", "nice", "ready", "wait", "help", "sure", "know", "think",
            "just", "about", "again", "some", "any", "much", "many", "too");

    private Script() {
    }

    /**
     * Язык строки — или {@code null}, если наверняка сказать нельзя.
     *
     * @return двухбуквенный код: ru, uk, be, en
     */
    static String guess(String text) {
        int cyrillic = 0;
        int latin = 0;
        boolean russian = false;
        boolean ukrainian = false;
        boolean belarusian = false;

        for (int i = 0; i < text.length(); i++) {
            char letter = Character.toLowerCase(text.charAt(i));
            if (letter >= 'а' && letter <= 'я' || letter == 'ё'
                    || UKRAINIAN_ONLY.indexOf(letter) >= 0 || letter == 'ў') {
                cyrillic++;
            } else if (letter >= 'a' && letter <= 'z') {
                latin++;
            }
            if (RUSSIAN_ONLY.indexOf(letter) >= 0) {
                russian = true;
            }
            if (UKRAINIAN_ONLY.indexOf(letter) >= 0) {
                ukrainian = true;
            }
            if (BELARUSIAN_ONLY.indexOf(letter) >= 0) {
                belarusian = true;
            }
        }

        if (cyrillic == 0 && latin == 0) {
            return null;
        }

        String[] words = text.toLowerCase(Locale.ROOT).split("[^\\p{L}]+");

        // Смешанную строку решает то, чего больше: одно английское слово внутри
        // русской фразы её английской не делает, и наоборот.
        if (latin > cyrillic) {
            return says(words, ENGLISH_WORDS) ? "en" : null;
        }
        if (belarusian) {
            return "be";
        }
        // Обе приметы разом — это либо цитата, либо суржик. Пусть смотрит движок.
        if (russian && ukrainian) {
            return null;
        }
        if (russian) {
            return "ru";
        }
        if (ukrainian) {
            return "uk";
        }
        // Приметных букв нет — «привет» и «добре» пишутся общими. Остаются слова,
        // и приметы обоих языков разом означают то же, что и их отсутствие.
        boolean saysRussian = says(words, RUSSIAN_WORDS);
        boolean saysUkrainian = says(words, UKRAINIAN_WORDS);
        if (saysRussian == saysUkrainian) {
            return null;
        }
        return saysRussian ? "ru" : "uk";
    }

    private static boolean says(String[] words, Set<String> marks) {
        for (String word : words) {
            if (marks.contains(word)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Сколько в строке букв вообще.
     *
     * <p>Порог по буквам, а не по длине: «))))))», «12:30» и «:D» — не разговор,
     * переводить там нечего, а запрос стоил бы столько же, сколько настоящий.
     */
    static int letters(String text) {
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            if (Character.isLetter(text.charAt(i))) {
                count++;
            }
        }
        return count;
    }
}
