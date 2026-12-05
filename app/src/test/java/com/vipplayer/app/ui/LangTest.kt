package com.vipplayer.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LangTest {
    private val table = "en\tfr\tar\the\n" +
        "Movies\tFilms\tأفلام\tסרטים\n" +
        "Updated: %s channels\tMise à jour : %s chaînes\tتم التحديث: %s قناة\tעודכן: %s ערוצים\n" +
        "Could not load: %s\tChargement impossible : %s\tتعذّر التحميل: %s\tהטעינה נכשלה: %s\n" +
        "Wrong username or password\tMot de passe incorrect\tكلمة المرور غير صحيحة\tסיסמה שגויה\n" +
        "Line one\\nLine two\tLigne 1\\nLigne 2\t\t\n"

    @Test
    fun translatesExactPatternsAndValues() {
        Lang.load(table)
        Lang.apply("fr")
        assertEquals("Films", Lang.t("Movies"))
        assertEquals("Mise à jour : 1200 chaînes", Lang.t("Updated: 1200 channels"))
        // The value inside a pattern is translated too when it is a known text.
        assertEquals("Chargement impossible : Mot de passe incorrect", Lang.t("Could not load: Wrong username or password"))
        assertEquals("Ligne 1\nLigne 2", Lang.t("Line one\nLine two"))
        // Unknown text (channel names) is left alone.
        assertEquals("BBC One HD", Lang.t("BBC One HD"))
        Lang.apply("he")
        assertTrue(Lang.rtl)
        assertEquals("סרטים", Lang.t("Movies"))
        // A missing translation falls back to English.
        assertEquals("Line one\nLine two", Lang.t("Line one\nLine two"))
        Lang.apply("en")
        assertEquals("Movies", Lang.t("Movies"))
        assertEquals("Films", Lang.f("Movies").let { Lang.apply("fr"); Lang.t("Movies") })
        Lang.apply("xx")
        assertEquals("en", Lang.code)
    }

    @Test
    fun shippedTableIsWellFormed() {
        val f = listOf("src/main/res/raw/lang.tsv", "app/src/main/res/raw/lang.tsv").map(::File).first { it.exists() }
        val lines = f.readLines().filter { it.isNotBlank() }
        assertEquals("en\tfr\tar\the", lines.first())
        for (l in lines.drop(1)) {
            val c = l.split('\t')
            assertEquals(l, 4, c.size)
            for (x in c.drop(1)) assertEquals(l, c[0].split("%s").size, x.split("%s").size)
        }
        Lang.load(f.readText())
        Lang.apply("ar")
        assertEquals("أفلام", Lang.t("Movies"))
    }
}
