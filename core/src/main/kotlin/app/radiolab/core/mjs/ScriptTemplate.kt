package app.radiolab.core.mjs

import app.radiolab.core.I18n
import app.radiolab.core.Tr

/** Starting points for a script of the Flipper. The programs are in the `scripts` resources, one file per language. */
enum class ScriptTemplate(title: Tr, description: Tr) {
    HELLO(Tr("Primo script", "First script"), Tr("Scrive sullo schermo del Flipper e fa lampeggiare il LED.", "Writes on the screen of the Flipper and blinks the LED.")),
    BEACON(Tr("Beacon Bluetooth", "Bluetooth beacon"), Tr("Trasmette per un minuto un annuncio scritto byte per byte.", "Transmits for a minute an advertisement written byte by byte.")),
    VOLTAGE(Tr("Tensione nel tempo", "Voltage over time"), Tr("Misura un piedino e scrive i valori in un file CSV.", "Measures a pin and writes the values to a CSV file.")),
    NOISE(Tr("Fondo radio Sub-GHz", "Sub-GHz background"), Tr("Registra la potenza ricevuta su una frequenza.", "Records the power received on a frequency.")),
    I2C(Tr("Ricerca sul bus I2C", "I2C bus search"), Tr("Elenca i sensori collegati ai piedini.", "Lists the sensors connected to the pins.")),
    MENU(Tr("Menu con i tasti", "Menu with the keys"), Tr("Una schermata sul Flipper, con gli eventi.", "A screen on the Flipper, with events."));

    val title: String by title
    val description: String by description

    val program: String
        get() = ScriptTemplate::class.java.getResourceAsStream("/app/radiolab/core/mjs/scripts/${name.lowercase()}.${I18n.language.code}.js")!!.use { it.reader().readText() }
}
