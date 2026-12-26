package app.radiolab.core

import app.radiolab.core.ble.BtHome
import app.radiolab.core.ble.NameResolver
import app.radiolab.core.gatt.VirtualDevices
import app.radiolab.core.subghz.SyntheticProtocol
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class I18nTest {
    @After fun restore() { I18n.language = Language.ITALIAN }

    private fun <T> both(read: () -> T): Pair<T, T> {
        I18n.language = Language.ITALIAN
        val italian = read()
        I18n.language = Language.ENGLISH
        return italian to read()
    }

    @Test fun textsFollowTheLanguageAtRunTime() {
        assertEquals("Dispositivo sconosciuto" to "Unknown device", both { NameResolver.UNKNOWN })
        assertEquals("Temperatura" to "Temperature", both { BtHome.TYPES[0x02]!!.name })
        assertEquals("RL-1 Meteo" to "RL-1 Weather", both { SyntheticProtocol.WEATHER.title })
    }

    @Test fun onlyTextsChange() {
        val (a, b) = both { SyntheticProtocol.entries.map { p -> p.packetBits(p.fields.map { it.default }).toList() } }
        assertEquals(a, b)
        val (c, d) = both { VirtualDevices.ALL.map { s -> s.key to s.characteristics.map { it.key to it.uuid } } }
        assertEquals(c, d)
        val (e, f) = both { VirtualDevices.ALL.map { it.title } }
        assertNotEquals(e, f)
    }

    @Test fun englishIsTheLanguageForEveryoneElse() {
        assertEquals(Language.ITALIAN, Language.forSystem("it"))
        assertEquals(Language.ENGLISH, Language.forSystem("de"))
        assertNull(Language.fromCode(null))
        assertEquals(Language.ENGLISH, Language.fromCode("en"))
    }
}
