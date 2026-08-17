package dev.babel;

import java.util.Locale;

/**
 * Что вернул переводчик: сам перевод и язык, на котором это было сказано.
 *
 * @param text перевод
 * @param from определённый исходный язык, двухбуквенный код в нижнем регистре;
 *             пустая строка, если движок промолчал
 */
record Said(String text, String from) {

    /**
     * Привести код языка к тому виду, в котором его сравнивают.
     *
     * <p>Движки отвечают вразнобой: {@code UK}, {@code uk}, {@code zh-CN}.
     * Сравнение кода с кодом происходит в одном месте — здесь, — иначе
     * «перевод не нужен» однажды не сработает из-за регистра буквы.
     */
    static String code(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim().toLowerCase(Locale.ROOT);
        int dash = trimmed.indexOf('-');
        return dash > 0 ? trimmed.substring(0, dash) : trimmed;
    }

    Said normalized() {
        return new Said(text, code(from));
    }
}
