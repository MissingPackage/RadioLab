package app.radiolab.ui.course

import app.radiolab.core.dsp.LineCode
import app.radiolab.core.dsp.Modulation
import app.radiolab.ui.Place
import app.radiolab.ui.ble.BleTool
import app.radiolab.ui.signals.LinkView
import app.radiolab.ui.signals.SignalTool
import app.radiolab.ui.stats.StatsTool
import app.radiolab.ui.subghz.SubTool
import kotlin.math.pow

internal val MODULATIONS = Chapter(
    "Dai bit all'onda",
    listOf(
        Lesson(
            "ook", "OOK e ASK", "Accendere, spegnere, attenuare", 10, Needs.PHONE,
            intuition = listOf(
                "Il modo più semplice di trasmettere un bit è accendere la portante per dire 1 e spegnerla per dire 0, come una torcia. È la OOK, usata da quasi tutti i sensori economici a 433 MHz.",
                "La ASK generalizza: invece di spegnere, abbassa. Il trasmettitore più semplice del mondo ha un rovescio: il ricevitore deve indovinare la soglia fra acceso e spento, e la soglia cambia con la distanza.",
            ),
            formulas = listOf(
                Formula("s(t) = a_k·cos(2πfc·t),  a_k ∈ {0, 1}", "OOK. Nella ASK il livello basso è maggiore di zero."),
                Formula("|z(t)| ≷ ½", "Ricevitore a inviluppo: confronta il modulo con la soglia, senza bisogno della fase."),
                Formula("Eb = ½·A²·T", "Energia media per bit in banda base: metà del tempo non si trasmette nulla."),
            ),
            visualHint = "Segui la stessa sequenza dall'onda trasmessa al segnale filtrato. Poi alza il livello basso in ASK.",
            visual = { OokVisual() },
            experiment = listOf(
                "Nel laboratorio scrivi una tua sequenza di bit e guardala in ogni vista della catena.",
                "Passa da OOK ad ASK con livello basso 0,8 e abbassa Es/N0 a 8 dB.",
                "Se hai il Flipper, apri Sub-GHz, Read RAW: con un tuo sensore meteo vedrai proprio acceso e spento.",
            ),
            labName = "Apri Dal bit all'onda in OOK",
            openLab = {
                it.signals.link = it.signals.link.copy(modulation = Modulation.OOK, lineCode = LineCode.NRZ)
                it.signals.view = LinkView.TRANSMITTED; it.signals.tool = SignalTool.LINK; it.go(Place.SIGNALS)
            },
            observations = listOf(
                "Durante gli zeri il ricevitore vede solo rumore: un ricevitore vero alza il guadagno e produce impulsi casuali.",
                "Con livelli vicini, 0,8 e 1, gli errori si moltiplicano: conta la distanza fra i livelli, non la potenza totale.",
            ),
            exercises = listOf(
                Exercise("In ASK il livello alto vale 1 e quello basso 0,35. Dove metti la soglia?", "A metà strada: (1 + 0,35)/2 = 0,675, se i due bit sono ugualmente probabili e il rumore è lo stesso.", 0.675),
                Exercise("Perché in OOK la soglia giusta dipende dalla distanza?", "Il livello alto ricevuto cala allontanandosi, quello basso resta zero. La metà fra i due si sposta e il ricevitore deve stimarla, di solito dal preambolo."),
            ),
        ),
        Lesson(
            "fsk", "FSK", "Un tono per lo zero, uno per l'uno", 12, Needs.PHONE,
            intuition = listOf(
                "Invece di accendere e spegnere si fischiano due note diverse. L'ampiezza resta costante, quindi non serve una soglia che insegua la distanza e l'amplificatore può lavorare sempre al massimo.",
                "Il Bluetooth Low Energy usa una FSK con transizioni ammorbidite (GFSK), un milione di simboli al secondo e uno scarto di circa ±250 kHz.",
            ),
            formulas = listOf(
                Formula("s(t) = cos(2π(fc ± Δf)t + φ)", "Il segno dello scarto è il bit."),
                Formula("h = 2Δf / Rs", "Indice di modulazione, con Rs velocità di simbolo. Per il BLE h ≈ 0,5."),
                Formula("B ≈ 2(Δf + Rs/2)", "Regola di Carson per la banda occupata."),
            ),
            visualHint = "Passa allo spettrogramma e aumenta l'indice: i due toni si separano.",
            visual = { FskVisual() },
            experiment = listOf(
                "Con h = 1 e poi h = 4 confronta lo spettro e lo spettrogramma.",
                "Abbassa Es/N0 e conta gli errori a parità di rumore fra FSK e OOK.",
                "Sul Flipper, Sub-GHz, Read RAW: in Config trovi FM238 e FM476, due preset FSK con scarti diversi.",
            ),
            labName = "Apri Dal bit all'onda in FSK",
            openLab = {
                it.signals.link = it.signals.link.copy(modulation = Modulation.FSK, fskIndex = 2.0)
                it.signals.view = LinkView.SPECTROGRAM; it.signals.tool = SignalTool.LINK; it.go(Place.SIGNALS)
            },
            observations = listOf(
                "Nello spettro compaiono due gobbe simmetriche a ±h/2 volte la velocità di simbolo.",
                "L'onda ha sempre la stessa altezza: l'informazione è solo nel ritmo.",
                "Uno scarto più ampio è più facile da vedere ma occupa più banda.",
            ),
            exercises = listOf(
                Exercise("Un sensore usa Δf = 47,6 kHz e 9,6 kBd. Quanto vale l'indice h?", "2·47,6/9,6 = 9,9: toni molto lontani, ricezione facile, banda sprecata.", 2 * 47.6 / 9.6),
                Exercise("E quanta banda occupa, secondo Carson, in kHz?", "2·(47,6 + 4,8) = 104,8 kHz.", 104.8, "kHz"),
            ),
        ),
        Lesson(
            "psk", "BPSK e QPSK", "L'informazione nella fase", 14, Needs.PHONE,
            intuition = listOf(
                "Qui la portante non si spegne e non cambia nota: salta avanti di mezzo giro (BPSK) o di quarti di giro (QPSK). Sul piano IQ i simboli sono punti ben separati, e la distanza fra i punti decide quanto rumore si sopporta.",
                "Il prezzo: il ricevitore deve conoscere la fase di partenza. Senza un riferimento, 0 e 1 si scambiano.",
            ),
            formulas = listOf(
                Formula("BPSK:  a_k = ±1", "Due punti, distanza 2."),
                Formula("QPSK:  a_k = (±1 ± j)/√2", "Quattro punti: due bit per simbolo nella stessa banda."),
                Formula("Es = 2·Eb", "In QPSK l'energia di simbolo si divide fra due bit: per bit la BER è la stessa della BPSK."),
            ),
            visualHint = "Ruota la fase di 45° in QPSK, poi accendi la correzione dal preambolo.",
            visual = { PskVisual() },
            experiment = listOf(
                "In BPSK ruota la fase di 180° e confronta i bit trasmessi e ricevuti.",
                "In QPSK trova la rotazione a cui iniziano gli errori.",
                "Accendi la correzione di fase e ripeti.",
            ),
            labName = "Apri la costellazione QPSK",
            openLab = {
                it.signals.link = it.signals.link.copy(modulation = Modulation.QPSK, lineCode = LineCode.NRZ)
                it.signals.view = LinkView.CONSTELLATION; it.signals.tool = SignalTool.LINK; it.go(Place.SIGNALS)
            },
            observations = listOf(
                "A 180° tutti i bit BPSK sono invertiti: i dati sono intatti ma capovolti.",
                "In QPSK a 45° i punti cadono esattamente sulle soglie e metà delle decisioni diventa casuale.",
                "La correzione stima la rotazione da simboli noti e la annulla, qualunque sia.",
            ),
            exercises = listOf(
                Exercise("Un canale porta 1 milione di simboli al secondo in QPSK. Quanti Mbit/s sono?", "Due bit per simbolo: 2 Mbit/s.", 2.0, "Mbit/s"),
                Exercise("Qual è la distanza minima fra due punti QPSK con energia di simbolo 1?", "I punti sono (±0,707, ±0,707): i vicini distano 2·0,707 = 1,414, contro 2 della BPSK.", 2.0.pow(0.5)),
                Exercise("Con la mappa di Gray simboli vicini differiscono di un solo bit. Perché conviene?", "L'errore più probabile è scambiare un punto col suo vicino. Così costa un bit sbagliato invece di due."),
            ),
        ),
        Lesson(
            "linecode", "Codifiche di linea", "NRZ, Manchester, larghezza d'impulso", 10, Needs.PHONE,
            intuition = listOf(
                "Se trasmetti cento zeri di fila in OOK, l'aria tace e il ricevitore perde il conto. La soluzione è mettere un po' di orologio dentro ai dati: ogni bit contiene sempre almeno una transizione.",
                "Il costo è la banda: per lo stesso numero di bit servono più simboli.",
            ),
            formulas = listOf(
                Formula("Manchester:  0 → 10,  1 → 01", "Convenzione IEEE 802.3. Quella di G. E. Thomas è opposta."),
                Formula("PWM:  0 → 100,  1 → 110", "Impulso corto o lungo, sempre preceduto da un fronte di salita."),
                Formula("Rs = Rb · chip per bit", "Velocità di simbolo: doppia per Manchester, tripla per questa PWM."),
            ),
            visualHint = "La sequenza contiene quattro zeri di fila. Conta le transizioni con ciascuna codifica.",
            visual = { LineCodeVisual() },
            experiment = listOf(
                "Con NRZ e poi Manchester, trova il tratto più lungo senza transizioni.",
                "Abbassa il segnale fino ad avere errori e guarda le violazioni di codice.",
                "Nel laboratorio Sub-GHz confronta i protocolli RL-1 (PWM) e RL-2 (Manchester).",
            ),
            labName = "Apri i chip nel laboratorio",
            openLab = {
                it.signals.link = it.signals.link.copy(modulation = Modulation.OOK, lineCode = LineCode.MANCHESTER)
                it.signals.view = LinkView.CHIPS; it.signals.tool = SignalTool.LINK; it.go(Place.SIGNALS)
            },
            observations = listOf(
                "Con Manchester non passano mai più di due chip senza una transizione.",
                "Le coppie 00 e 11 in Manchester sono impossibili: quando compaiono, il ricevitore sa di aver sbagliato senza conoscere i dati.",
            ),
            exercises = listOf(
                Exercise("Un sensore Manchester ha mezzi bit da 250 µs. Quanti bit al secondo trasmette?", "Un bit dura 500 µs: 2000 bit/s, con 4000 simboli al secondo.", 2000.0, "bit/s"),
                Exercise("Ricevi i chip 01 10 10 01 con la convenzione IEEE. Quali bit sono? Scrivili di seguito.", "01 = 1, 10 = 0, 10 = 0, 01 = 1: 1001. Con la convenzione opposta sarebbe 0110: quando un protocollo ignoto dà dati assurdi, vale la pena provare a invertire.", 1001.0, "", 0.0),
            ),
        ),
    ),
)

internal val PROTOCOLS = Chapter(
    "Protocolli veri",
    listOf(
        Lesson(
            "advertising", "Leggere un beacon BLE", "Il tuo Flipper, byte per byte", 18, Needs.FLIPPER,
            intuition = listOf(
                "Un beacon BLE grida a tutti lo stesso breve messaggio, a intervalli regolari, su tre canali dedicati. Nessuno risponde: chi vuole ascolta.",
                "Il messaggio è una fila di scatole. Ogni scatola comincia con la sua lunghezza e il suo tipo, così un ricevitore può saltare quelle che non conosce. Dentro una di queste, BTHome mette le misure con la stessa idea: un codice e poi il valore.",
            ),
            formulas = listOf(
                Formula("[lunghezza][tipo][dati…]", "Struttura di advertising. La lunghezza conta il tipo e i dati, non sé stessa."),
                Formula("v = b₀ + 256·b₁", "Little-endian: prima il byte meno significativo."),
                Formula("0C BC 0E → 0x0EBC = 3772 → 3,772 V", "Codice 0x0C, tensione, passi da 0,001 V."),
            ),
            visualHint = "È un pacchetto vero dell'app BLE Beacon, catturato da un Flipper Zero. Tocca i byte per leggere i campi, poi confrontalo col precedente.",
            visual = { AdvertisingVisual() },
            experiment = listOf(
                "Sul Flipper apri BLE Beacon e scegli BTHome V2. Nello Scanner di RadioLab scegli il filtro Flipper BLE Beacon.",
                "Tocca il dispositivo, leggi la telemetria e confrontala con quella sullo schermo del Flipper.",
                "Collega e scollega il cavo di ricarica: osserva quali byte cambiano fra un pacchetto e l'altro.",
                "Passa a BTHome V1, Eddystone e ATC1441: la stessa grandezza viaggia in modi diversi.",
            ),
            labName = "Apri lo Scanner BLE",
            openLab = { it.ble.tool = BleTool.SCANNER; it.go(Place.BLE) },
            observations = listOf(
                "Tensione e temperatura cambiano poco alla volta; la corrente è riportata senza segno, quindi non distingue carica e scarica.",
                "Le temperature sono due con lo stesso codice 0x02: conta l'ordine. La prima è della batteria, la seconda del circuito di carica.",
                "L'umidità di alcuni formati non è misurata: il Flipper non ha quel sensore. RadioLab la segna come simulata.",
            ),
            exercises = listOf(
                Exercise("Nel pacchetto compaiono i byte 02 0C 08. Che temperatura è?", "Codice 0x02, poi 0x080C = 2060, in centesimi di grado: 20,60 °C.", 20.60, "°C", 0.001),
                Exercise("E i byte 02 9C FF?", "0xFF9C con segno: 65436 − 65536 = −100, cioè −1,00 °C.", -1.0, "°C"),
                Exercise("Un annuncio tradizionale può contenere 31 byte. Tolti 3 byte di flag e 4 di intestazione dei dati di servizio, quanti ne restano a BTHome?", "31 − 3 − 4 = 24, compreso il byte che indica la versione.", 24.0, "byte", 0.0),
            ),
        ),
        Lesson(
            "distance", "RSSI e distanza", "Una regressione in salotto", 20, Needs.FLIPPER,
            intuition = listOf(
                "Allontanandosi il segnale si diluisce. All'aperto e senza riflessioni la potenza cala col quadrato della distanza. In casa pareti, mobili e corpi fanno di peggio e aggiungono fluttuazioni che non dipendono da quanto sei lontano.",
                "In scala logaritmica la legge diventa una retta: la pendenza si stima con i minimi quadrati. E la dispersione attorno alla retta ti dice quanto poco vale una singola lettura per stimare la distanza.",
            ),
            formulas = listOf(
                Formula("RSSI(d) = P₀ − 10·n·log₁₀(d) + ε", "P₀ è il livello a 1 m, n l'esponente, ε ~ N(0, σ²)."),
                Formula("n̂ = −pendenza / 10", "Dalla regressione di RSSI su log₁₀(d)."),
                Formula("d̂ = 10^((P₀ − RSSI)/(10n))", "Invertire la formula moltiplica l'errore: 6 dB di σ con n = 2 sono un fattore 2."),
            ),
            visualHint = "Aumenta le fluttuazioni e guarda l'intervallo di previsione. Poi togli la scala logaritmica.",
            visual = { DistanceVisual() },
            experiment = listOf(
                "Avvia un beacon sul Flipper e appoggialo su una sedia, lontano dal metallo.",
                "Nel laboratorio scegli Misurati dal telefono e seleziona il Flipper.",
                "Misura col metro 0,5, 1, 2, 4 e 8 metri e raccogli 20 campioni per punto, girando un po' il telefono.",
                "Leggi l'esponente stimato e il suo intervallo. Ripeti mettendoti fra i due dispositivi.",
            ),
            labName = "Apri RSSI e distanza",
            openLab = { it.stats.tool = StatsTool.DISTANCE; it.stats.measuredSource = true; it.go(Place.STATS) },
            observations = listOf(
                "In casa l'esponente sta di solito fra 1,6 e 3,5; in un corridoio può scendere sotto 2, perché le pareti guidano l'onda.",
                "I campioni nello stesso punto sono simili fra loro ma possono stare tutti sopra o sotto la retta: non sono indipendenti.",
                "Il tuo corpo in mezzo costa facilmente 10 dB o più a 2,4 GHz.",
            ),
            exercises = listOf(
                Exercise("P₀ = −59 dBm, n = 2, ricevi −75 dBm. Che distanza stimi?", "10^((−59 + 75)/20) = 10^0,8 = 6,3 m.", 10.0.pow(0.8), "m"),
                Exercise("Stessi valori ma n = 3. E adesso?", "10^(16/30) = 3,4 m. Sbagliare l'esponente dimezza la distanza: va stimato nel tuo ambiente.", 10.0.pow(16 / 30.0), "m"),
                Exercise("Perché mediare 1000 campioni presi senza muoversi non basta?", "La media riduce il rumore di misura, non lo scarto dovuto alle riflessioni in quel punto, uguale per tutti i campioni. Bisogna cambiare posizione: sono effetti casuali di gruppo."),
            ),
        ),
        Lesson(
            "gatt", "Collegarsi: GATT", "Servizi, caratteristiche, notifiche", 16, Needs.TWO_PHONES,
            intuition = listOf(
                "Dopo l'annuncio due dispositivi possono collegarsi. La periferica espone una specie di armadio: i servizi sono i cassetti, le caratteristiche gli oggetti etichettati. Il central apre, legge, scrive, oppure chiede di essere avvisato quando qualcosa cambia.",
                "Le etichette sono UUID: quelle brevi da 16 bit sono standard, quelle da 128 bit se le inventa chiunque.",
            ),
            formulas = listOf(
                Formula("0000xxxx-0000-1000-8000-00805F9B34FB", "Un UUID breve xxxx sta al posto delle x."),
                Formula("Scrivere 01 00 sul descrittore 0x2902", "È così che il central si iscrive alle notifiche."),
                Formula("dati per notifica = MTU − 3", "Tre byte se ne vanno per operazione e indirizzo dell'attributo."),
            ),
            visualHint = "Cambia il valore nel sensore e guarda i byte che il central leggerebbe.",
            visual = { GattVisual() },
            experiment = listOf(
                "Su questo telefono apri Periferica virtuale, scegli Stazione ambientale e avvia.",
                "Da un secondo telefono con RadioLab, o con nRF Connect, cerca il dispositivo e collegati.",
                "Leggi la temperatura, poi attiva le notifiche e qui accendi la serie simulata.",
                "Prova LED RGB: scrivi FF 00 00 dal secondo telefono e guarda il colore su questo.",
            ),
            labName = "Apri la Periferica virtuale",
            openLab = { it.ble.tool = BleTool.PERIPHERAL; it.ble.beaconMode = false; it.go(Place.BLE) },
            observations = listOf(
                "Nel registro vedi ogni lettura, scrittura e iscrizione con l'ora al millisecondo.",
                "Senza iscrizione i nuovi valori non partono: il central deve chiederli.",
                "Il Flipper Zero non può fare la parte del central: serve un altro telefono o un computer.",
            ),
            exercises = listOf(
                Exercise("Leggi 66 08 dalla caratteristica Temperatura (sint16, centesimi). Quanti gradi sono?", "0x0866 = 2150, cioè 21,50 °C.", 21.5, "°C", 0.001),
                Exercise("Con l'MTU predefinita di 23 byte, quanti byte di dati porta una notifica?", "23 − 3 = 20 byte. Per questo tanti dispositivi spezzano i messaggi in blocchi da 20.", 20.0, "byte", 0.0),
                Exercise("Meglio leggere ogni secondo o usare le notifiche?", "Le notifiche: il central può dormire e la periferica trasmette solo quando c'è qualcosa di nuovo. Le letture periodiche sprecano energia e scoprono i cambiamenti in ritardo."),
            ),
        ),
        Lesson(
            "raw", "Dal RAW ai bit", "Un sensore a 433 MHz visto dalle durate", 18, Needs.FLIPPER,
            intuition = listOf(
                "Il Flipper in Read RAW non registra l'onda: annota per quanti microsecondi la portante c'è e per quanti non c'è. Sembra poco, ma in OOK è tutto quello che serve.",
                "Le durate non sono casuali: si raccolgono attorno a pochi valori, multipli di un'unità di tempo. Trovarli è un problema di clustering, e da lì la codifica si legge quasi da sola.",
            ),
            formulas = listOf(
                Formula("d_i = k_i·T + ε_i", "Ogni durata è un multiplo intero dell'unità T, più jitter."),
                Formula("r[τ] = Σ (x[t] − x̄)(x[t+τ] − x̄) / Σ (x[t] − x̄)²", "Autocorrelazione: un picco lontano rivela la ripetizione del messaggio."),
                Formula("RAW_Data: 400 -800 800 -400 …", "Positivo: portante presente. Negativo: assente. In microsecondi."),
            ),
            visualHint = "Scegli un protocollo e guarda dove si raccolgono le durate. Poi aumenta il jitter finché i gruppi si confondono.",
            visual = { PulsesVisual() },
            experiment = listOf(
                "Registra col Flipper un tuo sensore meteo a 433,92 MHz con modulazione AM650, come spiegato nella guida del laboratorio.",
                "Condividi il file .sub con RadioLab e seleziona una raffica.",
                "Leggi i gruppi di durate e l'unità di tempo stimata. Che codifica può essere?",
                "Registra di nuovo quando la temperatura è cambiata e cerca quali durate sono diverse.",
            ),
            labName = "Apri l'analisi degli impulsi",
            openLab = { it.subGhz.tool = SubTool.ANALYSIS; it.go(Place.SUB_GHZ) },
            observations = listOf(
                "Con la PWM cambiano sia impulsi sia pause; con la distanza fra impulsi gli impulsi sono tutti uguali e variano solo le pause; con Manchester esistono due sole durate, T e 2T.",
                "L'autocorrelazione ha un picco alla distanza fra due ripetizioni dello stesso messaggio.",
                "Prima del messaggio ci sono impulsi casuali: è il ricevitore che amplifica il rumore quando nessuno trasmette.",
            ),
            exercises = listOf(
                Exercise("I gruppi sono centrati a 402, 798 e 3205 µs. Qual è l'unità di tempo più probabile?", "I rapporti sono circa 1, 2 e 8: l'unità è 400 µs.", 400.0, "µs"),
                Exercise("Un campo di 12 bit vale 1214, con passo 0,1 °C e offset −100 °C. Che temperatura è?", "1214·0,1 − 100 = 21,4 °C.", 21.4, "°C", 0.001),
                Exercise("Il messaggio è ripetuto tre volte e due copie su tre coincidono. Come decidi?", "Prima guarda il controllo (CRC o somma): se una copia è valida usala. Altrimenti si può votare bit per bit, ma tre errori nello stesso punto passano inosservati."),
            ),
        ),
        Lesson(
            "mystery", "Prova finale: il segnale ignoto", "Dagli impulsi al valore fisico", 25, Needs.PHONE,
            intuition = listOf(
                "Hai tutti i pezzi. Qui trovi un segnale di uno dei tre protocolli inventati per RadioLab, con valori nascosti. Devi risalire dagli impulsi al numero che il sensore voleva comunicare.",
                "Il metodo è sempre lo stesso: misura le durate, trova l'unità di tempo, riconosci la codifica, trova l'inizio del messaggio, estrai i bit, verifica il controllo, applica scala e offset.",
            ),
            formulas = listOf(
                Formula("impulsi → T → codifica → bit → campi → valori", "La catena inversa di quella del trasmettitore."),
                Formula("valore = grezzo·scala + offset", "L'ultimo passo, scritto nella documentazione del protocollo."),
                Formula("P(controllo giusto per caso) ≈ 2⁻⁸", "Un controllo di 8 bit lascia passare circa un errore su 256."),
            ),
            visualHint = "Ingrandisci il segnale con due dita e misura con i cursori. Gli aiuti ci sono, ma prova prima senza.",
            visual = { MysteryVisual() },
            experiment = listOf(
                "Decodifica almeno un segnale senza aiuti.",
                "Nel Trasmettitore virtuale imposta tu i valori e aumenta jitter e disturbi finché il controllo fallisce.",
                "Applica lo stesso metodo a una registrazione vera di un tuo sensore.",
            ),
            labName = "Apri il Trasmettitore virtuale",
            openLab = { it.subGhz.tool = SubTool.PROTOCOLS; it.go(Place.SUB_GHZ) },
            observations = listOf(
                "RL-1 si riconosce dall'impulso iniziale lungo 3200 µs, RL-2 dalle sole durate 250 e 500 µs, RL-3 dagli impulsi tutti uguali da 500 µs.",
                "Il controllo fallisce prima che il segnale sembri rovinato a occhio: basta un bit.",
                "Su un protocollo vero la documentazione non c'è: al suo posto si confrontano molte registrazioni con il valore letto sul display.",
            ),
            exercises = listOf(
                Exercise("Un controllo di 8 bit è valido per caso con probabilità 1/256. Su 10 000 pacchetti rovinati, quanti passano?", "10 000/256 ≈ 39. Per questo i protocolli seri usano 16 o 32 bit.", 10_000 / 256.0, "", 0.06),
                Exercise("Come scopriresti quale campo è la temperatura in un protocollo sconosciuto?", "Registra lo stesso sensore a temperature diverse, allinea i pacchetti e cerca i bit che cambiano insieme al valore. Una regressione del campo sul valore del display dà scala e offset."),
                Exercise("Molti telecomandi usano un codice che cambia a ogni pressione. Perché questo metodo non basta?", "Il campo che cambia è cifrato con una chiave segreta: riconosci struttura e durate, ma non puoi prevedere il codice successivo. È una protezione voluta, contro chi registra e ripete."),
            ),
        ),
    ),
)

object Lessons {
    val chapters: List<Chapter> = listOf(WAVES, MODULATIONS, RECEIVER, PROTOCOLS)
    val all: List<Lesson> = chapters.flatMap { it.lessons }
    fun find(id: String): Lesson? = all.firstOrNull { it.id == id }
}
