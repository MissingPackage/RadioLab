package app.radiolab.core.code

import app.radiolab.core.I18n
import app.radiolab.core.Language
import app.radiolab.core.Tr
import app.radiolab.core.notebook.NotebookFile
import app.radiolab.core.notebook.PercentFile
import app.radiolab.core.tr

/**
 * Notebooks that explain a subject starting from something observed. All of them run on the phone
 * alone, with computed data; [optional] is what can be added to measure for real.
 *
 * The text of both languages is in one file of the `learning` resources, so that the code is the
 * same: `# %% [it]` and `# %% [en]` begin a cell of text, `«italiano|English»` is a word inside
 * the code.
 */
enum class LearningNotebook(private val source: String, title: Tr, description: Tr, val optional: Hardware, private val script: String? = null) {
    FIRST_PROGRAM("01_first_program", Tr("Il mio primo programma Python in RadioLab", "My first Python program in RadioLab"), Tr("Perché la potenza ricevuta non sta mai ferma: numeri, grafici e cursori.", "Why the received power never stays put: numbers, plots and sliders."), Hardware.BLUETOOTH),
    FLIPPER("02_talking_to_flipper", Tr("Comunicare con il Flipper Zero", "Talking to the Flipper Zero"), Tr("I byte di una richiesta e quanto dura uno scambio.", "The bytes of a request and how long an exchange takes."), Hardware.FLIPPER),
    BATTERY("03_battery_gatt", Tr("Leggere la batteria attraverso GATT", "Reading the battery through GATT"), Tr("Servizi, caratteristiche e che cosa vuol dire davvero 87 %.", "Services, characteristics and what 87% really means."), Hardware.BLUETOOTH),
    NOTIFICATIONS("04_notifications", Tr("Ricevere notifiche BLE in tempo reale", "Receiving BLE notifications in real time"), Tr("Chiedere di continuo o farsi avvisare: ritardi e novità perse.", "Asking all the time or being told: delays and lost changes."), Hardware.BLUETOOTH),
    BTHOME("05_inside_bthome", Tr("Dentro un pacchetto BTHome", "Inside a BTHome packet"), Tr("Quindici byte ricevuti davvero, letti uno per uno.", "Fifteen bytes really received, read one by one."), Hardware.BLUETOOTH),
    BITS("06_bits_to_radio", Tr("Dal bit al segnale radio", "From bits to a radio signal"), Tr("Una lettera diventa un'onda, attraversa il rumore e torna lettera.", "A letter becomes a wave, crosses the noise and becomes a letter again."), Hardware.FLIPPER),
    MODULATIONS("07_ook_ask_fsk", Tr("Modulazioni OOK, ASK e FSK", "OOK, ASK and FSK modulations"), Tr("Gli stessi bit in tre modi, e che cosa succede quando il segnale si indebolisce.", "The same bits in three ways, and what happens when the signal gets weaker."), Hardware.FLIPPER),
    CONSTELLATIONS("08_psk_constellations", Tr("BPSK, QPSK e costellazioni IQ", "BPSK, QPSK and IQ constellations"), Tr("Simboli come punti su un piano, errori e fase che scivola.", "Symbols as points on a plane, errors and slipping phase."), Hardware.NONE),
    INTERFERENCE("09_phase_interference", Tr("Fase e interferenza", "Phase and interference"), Tr("Perché spostarsi di 6 cm può togliere 20 dB, e come puntano due antenne.", "Why moving by 6 cm can take away 20 dB, and how two antennas aim."), Hardware.BLUETOOTH),
    MULTIPATH("10_multipath", Tr("Propagazione multipath", "Multipath propagation"), Tr("Echi, minimi profondi e simboli che si accavallano.", "Echoes, deep minima and overlapping symbols."), Hardware.BLUETOOTH),
    DECIBELS("11_decibels", Tr("Decibel, dBm e potenza", "Decibels, dBm and power"), Tr("Moltiplicazioni che diventano somme, e il tranello delle medie.", "Multiplications that become sums, and the trap of means."), Hardware.NONE),
    DISTANCE("12_rssi_distance", Tr("RSSI e distanza", "RSSI and distance"), Tr("Quanto credere a una distanza stimata dalla potenza.", "How far to trust a distance estimated from the power."), Hardware.BLUETOOTH),
    NOISE("13_noise_snr", Tr("Rumore e rapporto segnale-rumore", "Noise and signal-to-noise ratio"), Tr("Il fondo che non va mai a zero, la sensibilità e la scelta della soglia.", "The background that never reaches zero, sensitivity and choosing a threshold."), Hardware.FLIPPER),
    FOURIER("14_fourier", Tr("Fourier, FFT e spettrogrammi", "Fourier, FFT and spectrograms"), Tr("Separare voci mescolate, e lo scambio fra tempo e frequenza.", "Separating mixed voices, and the trade-off between time and frequency."), Hardware.NONE),
    FILTERS("15_digital_filters", Tr("Filtri digitali", "Digital filters"), Tr("Dalla media mobile al filtro adattato.", "From the moving average to the matched filter."), Hardware.NONE),
    STATISTICS("16_signal_statistics", Tr("Analisi statistica dei segnali", "Statistical analysis of signals"), Tr("Quante letture indipendenti ci sono davvero in una registrazione.", "How many independent readings there really are in a recording."), Hardware.BLUETOOTH),
    PROTOCOLS("17_subghz_protocols", Tr("Introduzione ai protocolli Sub-GHz", "Introduction to Sub-GHz protocols"), Tr("Sincronismo, dati, controllo e codici variabili, con un protocollo inventato.", "Sync, data, check and rolling codes, with an invented protocol."), Hardware.FLIPPER),
    RAW("18_flipper_raw", Tr("Analisi di registrazioni RAW del Flipper", "Analysis of RAW recordings of the Flipper"), Tr("Da una fila di durate ai bit di un dispositivo sconosciuto.", "From a row of durations to the bits of an unknown device."), Hardware.FLIPPER),
    JAVASCRIPT("19_first_javascript", Tr("Il mio primo script JavaScript embedded", "My first embedded JavaScript script"), Tr("Il LED del Flipper scrive una parola in Morse.", "The LED of the Flipper writes a word in Morse."), Hardware.FLIPPER, "morse.js"),
    BOTH("20_python_and_javascript", Tr("Python e JavaScript nello stesso esperimento", "Python and JavaScript in the same experiment"), Tr("Il Flipper misura due frequenze, il telefono decide quale è più silenziosa.", "The Flipper measures two frequencies, the phone decides which is quieter."), Hardware.FLIPPER, "two_bands.js");

    enum class Hardware { NONE, BLUETOOTH, FLIPPER }

    val title: String by title
    val description: String by description

    /** Name of the project where the user's copy is kept. */
    val project: String get() = "%02d %s".format(ordinal + 1, title)

    fun files(): Map<String, String> = buildMap {
        put(Example.NOTEBOOK_FILE, NotebookFile.write(PercentFile.read(read("$source.py"))))
        script?.let { put(it, read(it)) }
        put(
            "README.md",
            "# $title\n\n$description\n\n" + tr(
                "- `${Example.NOTEBOOK_FILE}`: il notebook, da modificare liberamente\n" + (script?.let { "- `$it`: lo script per il Flipper\n" } ?: "") + "\nPer riavere l'originale elimina o rinomina il progetto e riapri il notebook dall'elenco.\n",
                "- `${Example.NOTEBOOK_FILE}`: the notebook, to be changed freely\n" + (script?.let { "- `$it`: the script for the Flipper\n" } ?: "") + "\nTo get the original back, delete or rename the project and open the notebook from the list again.\n",
            ),
        )
    }

    private fun read(name: String): String =
        inLanguage(LearningNotebook::class.java.getResourceAsStream("/app/radiolab/core/learning/$name")!!.use { it.reader().readText() }, I18n.language)

    internal companion object {
        private val TEXT = Regex("# %% \\[(it|en)]")
        private val WORDS = Regex("«([^«»|]*)\\|([^«»|]*)»")

        /** The text of a resource in one language. */
        fun inLanguage(text: String, language: Language): String {
            val out = StringBuilder()
            var other = false
            for (line in text.lines()) {
                val m = TEXT.matchEntire(line)
                if (line.startsWith("# %%")) other = m != null && m.groupValues[1] != language.code
                if (other) continue
                out.append(if (m != null) "# %% [markdown]" else WORDS.replace(line) { it.groupValues[if (language == Language.ITALIAN) 1 else 2] }).append('\n')
            }
            return out.toString().trimEnd('\n') + "\n"
        }
    }
}
