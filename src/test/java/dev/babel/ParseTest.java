package dev.babel;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Разбор ответов трёх движков.
 *
 * <p>Здесь ломается всё, что ломается снаружи: у Google формат без имён полей и
 * длинная фраза приезжает кусками, у DeepL и Libre исходный язык лежит в разных
 * местах и в разном регистре. Проверять это сервером нельзя — нужен интернет и
 * чужая доступность, — а строкой можно.
 */
class ParseTest {

    @Test
    void googleReturnsTranslationAndDetectedLanguage() {
        Said said = Google.parse("[[[\"привет\",\"привіт\",null,null,10]],null,\"uk\"]");
        assertEquals("привет", said.text());
        assertEquals("uk", said.from());
    }

    @Test
    void googleGluesEverySentence() {
        // Длинная фраза приезжает кусками: взять только первый - потерять полсообщения.
        Said said = Google.parse("[[[\"Привет. \",\"Привіт. \",null,null,3],"
                + "[\"Как дела?\",\"Як справи?\",null,null,3]],null,\"uk\"]");
        assertEquals("Привет. Как дела?", said.text());
    }

    @Test
    void googleWithoutTranslationIsAnError() {
        assertThrows(IllegalStateException.class, () -> Google.parse("[null,null,\"uk\"]"));
    }

    @Test
    void deeplLanguageComesInUpperCase() {
        Said said = DeepL.parse(
                "{\"translations\":[{\"detected_source_language\":\"UK\",\"text\":\"привет\"}]}");
        assertEquals("привет", said.text());
        assertEquals("uk", said.from(), "регистр обязан приводиться, иначе сравнение языков врёт");
    }

    @Test
    void libreKeepsLanguageInsideAnObject() {
        Said said = Libre.parse("{\"translatedText\":\"привет\","
                + "\"detectedLanguage\":{\"confidence\":92,\"language\":\"uk\"}}");
        assertEquals("привет", said.text());
        assertEquals("uk", said.from());
    }

    @Test
    void libreMayNotDetectAnything() {
        Said said = Libre.parse("{\"translatedText\":\"привет\"}");
        assertEquals("", said.from());
    }

    @Test
    void regionIsCutFromTheCode() {
        assertEquals("zh", Said.code("zh-CN"));
        assertEquals("en", Said.code(" EN "));
        assertEquals("", Said.code(null));
    }
}
