package dev.babel;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Догадка о языке — единственное место, где ошибка не видна в логе.
 *
 * <p>Сказала неправду — перевод не случился, и человек молча читает чужой язык.
 * Поэтому проверяется и то, что она узнаёт, и то, что она честно молчит.
 */
class ScriptTest {

    @Test
    void ukrainianLettersDecideAtOnce() {
        assertEquals("uk", Script.guess("привіт, як справи"));
        assertEquals("uk", Script.guess("це моє"));
        assertEquals("uk", Script.guess("ґанок"));
    }

    @Test
    void russianLettersDecideAtOnce() {
        assertEquals("ru", Script.guess("ты где"));
        assertEquals("ru", Script.guess("объявляю бой"));
        assertEquals("ru", Script.guess("ещё раз"));
    }

    @Test
    void wordsDecideWhenLettersAreShared() {
        // Ни одной приметной буквы — но слова разные.
        assertEquals("ru", Script.guess("привет"));
        assertEquals("uk", Script.guess("дякую"));
        assertEquals("ru", Script.guess("что там"));
        assertEquals("uk", Script.guess("що там"));
    }

    @Test
    void englishIsDecidedByItsFunctionWords() {
        assertEquals("en", Script.guess("where are you"));
        assertEquals("en", Script.guess("hey, ready for a battle?"));
        assertEquals("en", Script.guess("can you help me with this"));
    }

    @Test
    void translitIsNotEnglish() {
        // Буквы английские, слов ни одного - это русский, написанный латиницей.
        // Объявить такое английским значит оставить читателя без перевода.
        assertNull(Script.guess("privet kak dela"));
        assertNull(Script.guess("go na arenu"));
        assertNull(Script.guess("gg wp"));
    }

    @Test
    void theDominantScriptDecides() {
        // Одно английское слово внутри русской фразы её английской не делает.
        assertEquals("ru", Script.guess("привет, ready?"));
    }

    @Test
    void staysSilentWhenUnsure() {
        assertNull(Script.guess("ок"), "две буквы без примет - не повод решать");
        assertNull(Script.guess("го на арену"), "общие слова обоих языков");
        assertNull(Script.guess(":) 12:30 ))))"), "букв нет вовсе");
        assertNull(Script.guess("привет, як справи"), "приметы обоих языков разом");
    }

    @Test
    void countsOnlyLetters() {
        assertEquals(0, Script.letters("))) 12:30 !!!"));
        assertEquals(2, Script.letters("ок!"));
        assertEquals(6, Script.letters("привет, 15"));
    }
}
