package com.javier.finanzas

import com.javier.finanzas.data.SecretBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import javax.crypto.KeyGenerator

class SecretBoxTest {
    private fun box() = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().let { k -> SecretBox { k } }

    @Test fun cifraYRecupera() {
        val b = box()
        val s = b.seal("frase con ñ")
        assertFalse(s.contains("frase")); assertEquals("frase con ñ", b.open(s))
        assertNotEquals(s, b.seal("frase con ñ")) // nunca se repite
        assertNull(box().open(s)); assertNull(b.open("dañado"))
    }
}
