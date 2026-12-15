package com.securedoc.platform.application.detection.ownlabel;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.List;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Check 1 phase 1: the language pack's misread table for short labels (design §3; C's should 2). */
class MisreadTableTest {

    private static String misread(String word) {
        return KindLabels.misread(new PageWord(word, 0, word.length(), 0.1, 0.1, 0.05, 0.01, 0.9));
    }

    @Test
    void aHashReadAsALetterOrOneSwapIsTheShortLabel() {
        assertEquals("ssn", misread("SSNE"));
        assertEquals("ssn", misread("SSNI:"));
        assertEquals("lic", misread("LICH"));
        assertEquals("dob", misread("DDB"));
    }

    @Test
    void oneChangePerWordAndNeverAnExactPackWord() {
        for (String w : List.of("S5NE", "D0BH", "SSNEE", "SSN", "DOB", "Pine", "born", "burn", "Suc", "No")) {
            assertNull(misread(w), w);
        }
    }

    @Test
    void everyLanguageHasTheTableKeys() throws Exception {
        for (String lang : LanguagePack.LANGUAGES) {
            Properties p = new Properties();
            try (InputStream in = LanguagePack.class.getResourceAsStream("/detection/labels/" + lang + ".properties")) {
                p.load(in);
            }
            for (String key : List.of("label-misread-short", "label-misread-hash", "label-misread-swap")) {
                assertNotNull(p.getProperty(key), lang + " " + key);
            }
        }
    }
}
