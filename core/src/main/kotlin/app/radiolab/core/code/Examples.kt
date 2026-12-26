package app.radiolab.core.code

import app.radiolab.core.I18n
import app.radiolab.core.Tr
import app.radiolab.core.mjs.ScriptTemplate
import app.radiolab.core.notebook.NotebookFile
import app.radiolab.core.notebook.PercentFile
import app.radiolab.core.tr

/** Starting points for a project. The programs are in the `examples` resources, one file per language. */
enum class Example(title: Tr, description: Tr) {
    NEW(Tr("Progetto vuoto", "Empty project"), Tr("Un file pronto da modificare, con un primo grafico.", "A file ready to be edited, with a first plot.")),
    NOTEBOOK(Tr("Notebook interattivo", "Interactive notebook"), Tr("Testo, formule e codice insieme, con cursori che ridisegnano i grafici.", "Text, formulas and code together, with sliders that redraw the plots.")),
    SPECTRUM(Tr("Spettro di un segnale", "Spectrum of a signal"), Tr("Tre sinusoidi nel rumore, separate con la FFT di NumPy.", "Three sinusoids in noise, separated with NumPy's FFT.")),
    FSK(Tr("Messaggio in FSK", "FSK message"), Tr("Modulazione, rumore, spettrogramma e rilettura dei bit.", "Modulation, noise, spectrogram and reading the bits back.")),
    BER(Tr("Tasso d'errore", "Bit error rate"), Tr("Simulazione Monte Carlo di BPSK, OOK e FSK contro la teoria.", "Monte Carlo simulation of BPSK, OOK and FSK against theory.")),
    PATH_LOSS(Tr("RSSI e distanza", "RSSI and distance"), Tr("Regressione, residui e l'incertezza della distanza stimata.", "Regression, residuals and the uncertainty of the estimated distance.")),
    SUBGHZ(Tr("Impulsi Sub-GHz", "Sub-GHz pulses"), Tr("Istogrammi, gruppi di durate e decodifica di un protocollo didattico.", "Histograms, groups of durations and decoding of a teaching protocol.")),
    BTHOME(Tr("Pacchetto BTHome", "BTHome packet"), Tr("Un annuncio BLE letto byte per byte.", "A BLE advertisement read byte by byte.")),
    BLE_LIVE(Tr("RSSI dal vivo", "Live RSSI"), Tr("Ascolta un dispositivo Bluetooth vicino, lo disegna mentre arriva e salva la misura.", "Listens to a nearby Bluetooth device, plots it as it arrives and saves the measurement.")),
    FLIPPER(Tr("Il mio Flipper", "My Flipper"), Tr("Firmware, batteria, file e tempi di risposta del Flipper, via Bluetooth.", "Firmware, battery, files and response times of the Flipper, over Bluetooth.")),
    SCRIPT(Tr("Script per il Flipper", "Script for the Flipper"), Tr("Un programma JavaScript che gira sul Flipper: si scrive qui, si carica e si avvia via Bluetooth.", "A JavaScript program that runs on the Flipper: written here, uploaded and started over Bluetooth.")),
    EXPERIMENT(Tr("Python guida il Flipper", "Python guides the Flipper"), Tr("Uno script del Flipper misura il fondo radio Sub-GHz; un programma sul telefono lo carica, lo avvia e ne studia i risultati.", "A script on the Flipper measures the Sub-GHz background; a program on the phone uploads it, starts it and studies the results.")),
    PROPAGATION(Tr("Dal Flipper al telefono", "From the Flipper to the phone"), Tr("Notebook: un beacon a più potenze, quanto ne arriva al telefono e come cala con la distanza. Prima simulato, poi vero.", "Notebook: a beacon at several powers, how much of it reaches the phone and how it falls with the distance. First simulated, then real."));

    val title: String by title
    val description: String by description

    /** It needs a Bluetooth device nearby, so it cannot run by itself. */
    val needsDevice: Boolean get() = this == BLE_LIVE || this == FLIPPER || this == EXPERIMENT || this == PROPAGATION
    val isNotebook: Boolean get() = this == NOTEBOOK || this == PROPAGATION

    val program: String
        get() = if (this == SCRIPT) ScriptTemplate.HELLO.program else Example::class.java.getResourceAsStream("/app/radiolab/core/examples/${name.lowercase()}.${I18n.language.code}.py")!!.use { it.reader().readText() }

    /** Files of a new project called [project]. */
    fun files(project: String): Map<String, String> = if (this == SCRIPT) mapOf(
        SCRIPT_FILE to program,
        "README.md" to "# $project\n\n$description\n\n" + tr("- `$SCRIPT_FILE`: lo script, da caricare sul Flipper\n", "- `$SCRIPT_FILE`: the script, to be uploaded to the Flipper\n"),
    ) else mapOf(
        if (isNotebook) NOTEBOOK_FILE to NotebookFile.write(PercentFile.read(program)) else "main.py" to program,
        "config.json" to "{\n  \"seed\": 42\n}\n",
        "README.md" to "# $project\n\n" + (if (this == NEW) "" else "$description\n\n") + tr(
            (if (isNotebook) "- `$NOTEBOOK_FILE`: il notebook\n" else "- `main.py`: il programma\n") + "- `config.json`: i parametri, da leggere con `files.load_json(\"config.json\")`\n- `results/`: i risultati salvati dal programma\n",
            (if (isNotebook) "- `$NOTEBOOK_FILE`: the notebook\n" else "- `main.py`: the program\n") + "- `config.json`: the parameters, to be read with `files.load_json(\"config.json\")`\n- `results/`: the results saved by the program\n",
        ),
    ) + if (this == EXPERIMENT) mapOf(LOGGER_FILE to Example::class.java.getResourceAsStream("/app/radiolab/core/mjs/library/noise_logger.${I18n.language.code}.js")!!.use { it.reader().readText() }) else emptyMap()

    companion object {
        const val NOTEBOOK_FILE = "main.ipynb"
        const val SCRIPT_FILE = "main.js"
        private const val LOGGER_FILE = "noise_logger.js"
    }
}
