package app.radiolab.ui.course

import app.radiolab.core.PerLanguage
import app.radiolab.core.dsp.LineCode
import app.radiolab.core.dsp.Modulation
import app.radiolab.core.tr
import app.radiolab.ui.Place
import app.radiolab.ui.ble.BleTool
import app.radiolab.ui.signals.LinkView
import app.radiolab.ui.signals.SignalTool
import app.radiolab.ui.stats.StatsTool
import app.radiolab.ui.subghz.SubTool
import kotlin.math.pow

internal val MODULATIONS get() = Chapter(
    tr("Dai bit all'onda", "From bits to the wave"),
    listOf(
        Lesson(
            "ook", tr("OOK e ASK", "OOK and ASK"), tr("Accendere, spegnere, attenuare", "Switching on, off, attenuating"), 10, Needs.PHONE,
            intuition = listOf(
                tr("Il modo più semplice di trasmettere un bit è accendere la portante per dire 1 e spegnerla per dire 0, come una torcia. È la OOK, usata da quasi tutti i sensori economici a 433 MHz.", "The simplest way to transmit a bit is to switch the carrier on to say 1 and off to say 0, like a torch. This is OOK, used by almost all inexpensive sensors at 433 MHz."),
                tr("La ASK generalizza: invece di spegnere, abbassa. Il trasmettitore più semplice del mondo ha un rovescio: il ricevitore deve indovinare la soglia fra acceso e spento, e la soglia cambia con la distanza.", "ASK generalises: instead of switching off, it lowers. The simplest transmitter in the world has a downside: the receiver must guess the threshold between on and off, and the threshold changes with distance."),
            ),
            formulas = listOf(
                Formula("s(t) = a_k·cos(2πfc·t),  a_k ∈ {0, 1}", tr("OOK. Nella ASK il livello basso è maggiore di zero.", "OOK. In ASK the low level is greater than zero.")),
                Formula("|z(t)| ≷ ½", tr("Ricevitore a inviluppo: confronta il modulo con la soglia, senza bisogno della fase.", "Envelope receiver: it compares the magnitude with the threshold, with no need for the phase.")),
                Formula("Eb = ½·A²·T", tr("Energia media per bit in banda base: metà del tempo non si trasmette nulla.", "Average energy per bit at baseband: half of the time nothing is transmitted.")),
            ),
            visualHint = tr("Segui la stessa sequenza dall'onda trasmessa al segnale filtrato. Poi alza il livello basso in ASK.", "Follow the same sequence from the transmitted wave to the filtered signal. Then raise the low level in ASK."),
            visual = { OokVisual() },
            experiment = listOf(
                tr("Nel laboratorio scrivi una tua sequenza di bit e guardala in ogni vista della catena.", "In the lab write a bit sequence of your own and look at it in every view of the chain."),
                tr("Passa da OOK ad ASK con livello basso 0,8 e abbassa Es/N0 a 8 dB.", "Switch from OOK to ASK with a low level of 0.8 and lower Es/N0 to 8 dB."),
                tr("Se hai il Flipper, apri Sub-GHz, Read RAW: con un tuo sensore meteo vedrai proprio acceso e spento.", "If you have the Flipper, open Sub-GHz, Read RAW: with your own weather sensor you will see exactly on and off."),
            ),
            labName = tr("Apri Dal bit all'onda in OOK", "Open From bit to wave in OOK"),
            openLab = {
                it.signals.link = it.signals.link.copy(modulation = Modulation.OOK, lineCode = LineCode.NRZ)
                it.signals.view = LinkView.TRANSMITTED; it.signals.tool = SignalTool.LINK; it.go(Place.SIGNALS)
            },
            observations = listOf(
                tr("Durante gli zeri il ricevitore vede solo rumore: un ricevitore vero alza il guadagno e produce impulsi casuali.", "During the zeros the receiver sees only noise: a real receiver raises the gain and produces random pulses."),
                tr("Con livelli vicini, 0,8 e 1, gli errori si moltiplicano: conta la distanza fra i livelli, non la potenza totale.", "With levels close together, 0.8 and 1, errors multiply: what counts is the distance between levels, not the total power."),
            ),
            exercises = listOf(
                Exercise(tr("In ASK il livello alto vale 1 e quello basso 0,35. Dove metti la soglia?", "In ASK the high level is 1 and the low one 0.35. Where do you put the threshold?"), tr("A metà strada: (1 + 0,35)/2 = 0,675, se i due bit sono ugualmente probabili e il rumore è lo stesso.", "Halfway: (1 + 0.35)/2 = 0.675, if the two bits are equally likely and the noise is the same."), 0.675),
                Exercise(tr("Perché in OOK la soglia giusta dipende dalla distanza?", "Why does the right threshold in OOK depend on distance?"), tr("Il livello alto ricevuto cala allontanandosi, quello basso resta zero. La metà fra i due si sposta e il ricevitore deve stimarla, di solito dal preambolo.", "The received high level drops as you move away, the low one stays at zero. The midpoint between the two moves and the receiver has to estimate it, usually from the preamble.")),
            ),
        ),
        Lesson(
            "fsk", "FSK", tr("Un tono per lo zero, uno per l'uno", "One tone for zero, one for one"), 12, Needs.PHONE,
            intuition = listOf(
                tr("Invece di accendere e spegnere si fischiano due note diverse. L'ampiezza resta costante, quindi non serve una soglia che insegua la distanza e l'amplificatore può lavorare sempre al massimo.", "Instead of switching on and off, two different notes are whistled. The amplitude stays constant, so no threshold has to chase the distance and the amplifier can always work at full power."),
                tr("Il Bluetooth Low Energy usa una FSK con transizioni ammorbidite (GFSK), un milione di simboli al secondo e uno scarto di circa ±250 kHz.", "Bluetooth Low Energy uses an FSK with softened transitions (GFSK), one million symbols per second and a deviation of about ±250 kHz."),
            ),
            formulas = listOf(
                Formula("s(t) = cos(2π(fc ± Δf)t + φ)", tr("Il segno dello scarto è il bit.", "The sign of the deviation is the bit.")),
                Formula("h = 2Δf / Rs", tr("Indice di modulazione, con Rs velocità di simbolo. Per il BLE h ≈ 0,5.", "Modulation index, with Rs the symbol rate. For BLE h ≈ 0.5.")),
                Formula("B ≈ 2(Δf + Rs/2)", tr("Regola di Carson per la banda occupata.", "Carson's rule for the occupied bandwidth.")),
            ),
            visualHint = tr("Passa allo spettrogramma e aumenta l'indice: i due toni si separano.", "Switch to the spectrogram and raise the index: the two tones separate."),
            visual = { FskVisual() },
            experiment = listOf(
                tr("Con h = 1 e poi h = 4 confronta lo spettro e lo spettrogramma.", "With h = 1 and then h = 4 compare the spectrum and the spectrogram."),
                tr("Abbassa Es/N0 e conta gli errori a parità di rumore fra FSK e OOK.", "Lower Es/N0 and count the errors of FSK and OOK at the same noise level."),
                tr("Sul Flipper, Sub-GHz, Read RAW: in Config trovi FM238 e FM476, due preset FSK con scarti diversi.", "On the Flipper, Sub-GHz, Read RAW: under Config you find FM238 and FM476, two FSK presets with different deviations."),
            ),
            labName = tr("Apri Dal bit all'onda in FSK", "Open From bit to wave in FSK"),
            openLab = {
                it.signals.link = it.signals.link.copy(modulation = Modulation.FSK, fskIndex = 2.0)
                it.signals.view = LinkView.SPECTROGRAM; it.signals.tool = SignalTool.LINK; it.go(Place.SIGNALS)
            },
            observations = listOf(
                tr("Nello spettro compaiono due gobbe simmetriche a ±h/2 volte la velocità di simbolo.", "Two symmetric humps appear in the spectrum at ±h/2 times the symbol rate."),
                tr("L'onda ha sempre la stessa altezza: l'informazione è solo nel ritmo.", "The wave always has the same height: the information is only in the rhythm."),
                tr("Uno scarto più ampio è più facile da vedere ma occupa più banda.", "A wider deviation is easier to see but takes more bandwidth."),
            ),
            exercises = listOf(
                Exercise(tr("Un sensore usa Δf = 47,6 kHz e 9,6 kBd. Quanto vale l'indice h?", "A sensor uses Δf = 47.6 kHz and 9.6 kBd. What is the index h?"), tr("2·47,6/9,6 = 9,9: toni molto lontani, ricezione facile, banda sprecata.", "2·47.6/9.6 = 9.9: tones very far apart, easy reception, wasted bandwidth."), 2 * 47.6 / 9.6),
                Exercise(tr("E quanta banda occupa, secondo Carson, in kHz?", "And how much bandwidth does it occupy, according to Carson, in kHz?"), tr("2·(47,6 + 4,8) = 104,8 kHz.", "2·(47.6 + 4.8) = 104.8 kHz."), 104.8, "kHz"),
            ),
        ),
        Lesson(
            "psk", tr("BPSK e QPSK", "BPSK and QPSK"), tr("L'informazione nella fase", "Information in the phase"), 14, Needs.PHONE,
            intuition = listOf(
                tr("Qui la portante non si spegne e non cambia nota: salta avanti di mezzo giro (BPSK) o di quarti di giro (QPSK). Sul piano IQ i simboli sono punti ben separati, e la distanza fra i punti decide quanto rumore si sopporta.", "Here the carrier neither switches off nor changes note: it jumps ahead by half a turn (BPSK) or by quarters of a turn (QPSK). On the IQ plane the symbols are well separated points, and the distance between the points decides how much noise can be tolerated."),
                tr("Il prezzo: il ricevitore deve conoscere la fase di partenza. Senza un riferimento, 0 e 1 si scambiano.", "The price: the receiver must know the starting phase. Without a reference, 0 and 1 get swapped."),
            ),
            formulas = listOf(
                Formula("BPSK:  a_k = ±1", tr("Due punti, distanza 2.", "Two points, distance 2.")),
                Formula("QPSK:  a_k = (±1 ± j)/√2", tr("Quattro punti: due bit per simbolo nella stessa banda.", "Four points: two bits per symbol in the same bandwidth.")),
                Formula("Es = 2·Eb", tr("In QPSK l'energia di simbolo si divide fra due bit: per bit la BER è la stessa della BPSK.", "In QPSK the symbol energy is split between two bits: per bit, the BER is the same as BPSK.")),
            ),
            visualHint = tr("Ruota la fase di 45° in QPSK, poi accendi la correzione dal preambolo.", "Rotate the phase by 45° in QPSK, then turn on the correction from the preamble."),
            visual = { PskVisual() },
            experiment = listOf(
                tr("In BPSK ruota la fase di 180° e confronta i bit trasmessi e ricevuti.", "In BPSK rotate the phase by 180° and compare the transmitted and received bits."),
                tr("In QPSK trova la rotazione a cui iniziano gli errori.", "In QPSK find the rotation at which errors begin."),
                tr("Accendi la correzione di fase e ripeti.", "Turn on the phase correction and repeat."),
            ),
            labName = tr("Apri la costellazione QPSK", "Open the QPSK constellation"),
            openLab = {
                it.signals.link = it.signals.link.copy(modulation = Modulation.QPSK, lineCode = LineCode.NRZ)
                it.signals.view = LinkView.CONSTELLATION; it.signals.tool = SignalTool.LINK; it.go(Place.SIGNALS)
            },
            observations = listOf(
                tr("A 180° tutti i bit BPSK sono invertiti: i dati sono intatti ma capovolti.", "At 180° all BPSK bits are inverted: the data is intact but upside down."),
                tr("In QPSK a 45° i punti cadono esattamente sulle soglie e metà delle decisioni diventa casuale.", "In QPSK at 45° the points fall exactly on the thresholds and half of the decisions become random."),
                tr("La correzione stima la rotazione da simboli noti e la annulla, qualunque sia.", "The correction estimates the rotation from known symbols and cancels it, whatever it is."),
            ),
            exercises = listOf(
                Exercise(tr("Un canale porta 1 milione di simboli al secondo in QPSK. Quanti Mbit/s sono?", "A channel carries 1 million symbols per second in QPSK. How many Mbit/s is that?"), tr("Due bit per simbolo: 2 Mbit/s.", "Two bits per symbol: 2 Mbit/s."), 2.0, "Mbit/s"),
                Exercise(tr("Qual è la distanza minima fra due punti QPSK con energia di simbolo 1?", "What is the minimum distance between two QPSK points with symbol energy 1?"), tr("I punti sono (±0,707, ±0,707): i vicini distano 2·0,707 = 1,414, contro 2 della BPSK.", "The points are (±0.707, ±0.707): neighbours are 2·0.707 = 1.414 apart, against 2 for BPSK."), 2.0.pow(0.5)),
                Exercise(tr("Con la mappa di Gray simboli vicini differiscono di un solo bit. Perché conviene?", "With Gray mapping, neighbouring symbols differ in a single bit. Why is this convenient?"), tr("L'errore più probabile è scambiare un punto col suo vicino. Così costa un bit sbagliato invece di due.", "The most likely error is to mistake a point for its neighbour. This way it costs one wrong bit instead of two.")),
            ),
        ),
        Lesson(
            "linecode", tr("Codifiche di linea", "Line codes"), tr("NRZ, Manchester, larghezza d'impulso", "NRZ, Manchester, pulse width"), 10, Needs.PHONE,
            intuition = listOf(
                tr("Se trasmetti cento zeri di fila in OOK, l'aria tace e il ricevitore perde il conto. La soluzione è mettere un po' di orologio dentro ai dati: ogni bit contiene sempre almeno una transizione.", "If you transmit a hundred zeros in a row in OOK, the air is silent and the receiver loses count. The solution is to put a bit of clock inside the data: every bit always contains at least one transition."),
                tr("Il costo è la banda: per lo stesso numero di bit servono più simboli.", "The cost is bandwidth: the same number of bits needs more symbols."),
            ),
            formulas = listOf(
                Formula("Manchester:  0 → 10,  1 → 01", tr("Convenzione IEEE 802.3. Quella di G. E. Thomas è opposta.", "IEEE 802.3 convention. That of G. E. Thomas is the opposite.")),
                Formula("PWM:  0 → 100,  1 → 110", tr("Impulso corto o lungo, sempre preceduto da un fronte di salita.", "Short or long pulse, always preceded by a rising edge.")),
                Formula(tr("Rs = Rb · chip per bit", "Rs = Rb · chips per bit"), tr("Velocità di simbolo: doppia per Manchester, tripla per questa PWM.", "Symbol rate: double for Manchester, triple for this PWM.")),
            ),
            visualHint = tr("La sequenza contiene quattro zeri di fila. Conta le transizioni con ciascuna codifica.", "The sequence contains four zeros in a row. Count the transitions with each code."),
            visual = { LineCodeVisual() },
            experiment = listOf(
                tr("Con NRZ e poi Manchester, trova il tratto più lungo senza transizioni.", "With NRZ and then Manchester, find the longest stretch without transitions."),
                tr("Abbassa il segnale fino ad avere errori e guarda le violazioni di codice.", "Lower the signal until you get errors and look at the code violations."),
                tr("Nel laboratorio Sub-GHz confronta i protocolli RL-1 (PWM) e RL-2 (Manchester).", "In the Sub-GHz lab compare the protocols RL-1 (PWM) and RL-2 (Manchester)."),
            ),
            labName = tr("Apri i chip nel laboratorio", "Open the chips in the lab"),
            openLab = {
                it.signals.link = it.signals.link.copy(modulation = Modulation.OOK, lineCode = LineCode.MANCHESTER)
                it.signals.view = LinkView.CHIPS; it.signals.tool = SignalTool.LINK; it.go(Place.SIGNALS)
            },
            observations = listOf(
                tr("Con Manchester non passano mai più di due chip senza una transizione.", "With Manchester no more than two chips ever pass without a transition."),
                tr("Le coppie 00 e 11 in Manchester sono impossibili: quando compaiono, il ricevitore sa di aver sbagliato senza conoscere i dati.", "The pairs 00 and 11 are impossible in Manchester: when they appear, the receiver knows it made a mistake without knowing the data."),
            ),
            exercises = listOf(
                Exercise(tr("Un sensore Manchester ha mezzi bit da 250 µs. Quanti bit al secondo trasmette?", "A Manchester sensor has half bits of 250 µs. How many bits per second does it transmit?"), tr("Un bit dura 500 µs: 2000 bit/s, con 4000 simboli al secondo.", "One bit lasts 500 µs: 2000 bit/s, with 4000 symbols per second."), 2000.0, "bit/s"),
                Exercise(tr("Ricevi i chip 01 10 10 01 con la convenzione IEEE. Quali bit sono? Scrivili di seguito.", "You receive the chips 01 10 10 01 with the IEEE convention. Which bits are they? Write them one after the other."), tr("01 = 1, 10 = 0, 10 = 0, 01 = 1: 1001. Con la convenzione opposta sarebbe 0110: quando un protocollo ignoto dà dati assurdi, vale la pena provare a invertire.", "01 = 1, 10 = 0, 10 = 0, 01 = 1: 1001. With the opposite convention it would be 0110: when an unknown protocol gives absurd data, it is worth trying to invert it."), 1001.0, "", 0.0),
            ),
        ),
    ),
)

internal val PROTOCOLS get() = Chapter(
    tr("Protocolli veri", "Real protocols"),
    listOf(
        Lesson(
            "advertising", tr("Leggere un beacon BLE", "Reading a BLE beacon"), tr("Il tuo Flipper, byte per byte", "Your Flipper, byte by byte"), 18, Needs.FLIPPER,
            intuition = listOf(
                tr("Un beacon BLE grida a tutti lo stesso breve messaggio, a intervalli regolari, su tre canali dedicati. Nessuno risponde: chi vuole ascolta.", "A BLE beacon shouts the same short message to everyone, at regular intervals, on three dedicated channels. Nobody answers: whoever wants to, listens."),
                tr("Il messaggio è una fila di scatole. Ogni scatola comincia con la sua lunghezza e il suo tipo, così un ricevitore può saltare quelle che non conosce. Dentro una di queste, BTHome mette le misure con la stessa idea: un codice e poi il valore.", "The message is a row of boxes. Every box starts with its length and its type, so a receiver can skip the ones it does not know. Inside one of them BTHome puts the measurements with the same idea: a code and then the value."),
            ),
            formulas = listOf(
                Formula(tr("[lunghezza][tipo][dati…]", "[length][type][data…]"), tr("Struttura di advertising. La lunghezza conta il tipo e i dati, non sé stessa.", "Advertising structure. The length counts the type and the data, not itself.")),
                Formula("v = b₀ + 256·b₁", tr("Little-endian: prima il byte meno significativo.", "Little-endian: least significant byte first.")),
                Formula(tr("0C BC 0E → 0x0EBC = 3772 → 3,772 V", "0C BC 0E → 0x0EBC = 3772 → 3.772 V"), tr("Codice 0x0C, tensione, passi da 0,001 V.", "Code 0x0C, voltage, steps of 0.001 V.")),
            ),
            visualHint = tr("È un pacchetto vero dell'app BLE Beacon, catturato da un Flipper Zero. Tocca i byte per leggere i campi, poi confrontalo col precedente.", "This is a real packet from the BLE Beacon app, captured from a Flipper Zero. Tap the bytes to read the fields, then compare it with the previous one."),
            visual = { AdvertisingVisual() },
            experiment = listOf(
                tr("Sul Flipper apri BLE Beacon e scegli BTHome V2. Nello Scanner di RadioLab scegli il filtro Flipper BLE Beacon.", "On the Flipper open BLE Beacon and choose BTHome V2. In RadioLab's Scanner choose the Flipper BLE Beacon filter."),
                tr("Tocca il dispositivo, leggi la telemetria e confrontala con quella sullo schermo del Flipper.", "Tap the device, read the telemetry and compare it with what the Flipper screen shows."),
                tr("Collega e scollega il cavo di ricarica: osserva quali byte cambiano fra un pacchetto e l'altro.", "Plug and unplug the charging cable: watch which bytes change from one packet to the next."),
                tr("Passa a BTHome V1, Eddystone e ATC1441: la stessa grandezza viaggia in modi diversi.", "Switch to BTHome V1, Eddystone and ATC1441: the same quantity travels in different ways."),
            ),
            labName = tr("Apri lo Scanner BLE", "Open the BLE Scanner"),
            openLab = { it.ble.tool = BleTool.SCANNER; it.go(Place.BLE) },
            observations = listOf(
                tr("Tensione e temperatura cambiano poco alla volta; la corrente è riportata senza segno, quindi non distingue carica e scarica.", "Voltage and temperature change little by little; current is reported without a sign, so it does not tell charging from discharging."),
                tr("Le temperature sono due con lo stesso codice 0x02: conta l'ordine. La prima è della batteria, la seconda del circuito di carica.", "There are two temperatures with the same code 0x02: order matters. The first is the battery's, the second the charging circuit's."),
                tr("L'umidità di alcuni formati non è misurata: il Flipper non ha quel sensore. RadioLab la segna come simulata.", "The humidity of some formats is not measured: the Flipper has no such sensor. RadioLab marks it as simulated."),
            ),
            exercises = listOf(
                Exercise(tr("Nel pacchetto compaiono i byte 02 0C 08. Che temperatura è?", "The packet contains the bytes 02 0C 08. What temperature is it?"), tr("Codice 0x02, poi 0x080C = 2060, in centesimi di grado: 20,60 °C.", "Code 0x02, then 0x080C = 2060, in hundredths of a degree: 20.60 °C."), 20.60, "°C", 0.001),
                Exercise(tr("E i byte 02 9C FF?", "And the bytes 02 9C FF?"), tr("0xFF9C con segno: 65436 − 65536 = −100, cioè −1,00 °C.", "0xFF9C signed: 65436 − 65536 = −100, that is −1.00 °C."), -1.0, "°C"),
                Exercise(tr("Un annuncio tradizionale può contenere 31 byte. Tolti 3 byte di flag e 4 di intestazione dei dati di servizio, quanti ne restano a BTHome?", "A traditional advertisement can hold 31 bytes. After removing 3 bytes of flags and 4 of service data header, how many are left for BTHome?"), tr("31 − 3 − 4 = 24, compreso il byte che indica la versione.", "31 − 3 − 4 = 24, including the byte that states the version."), 24.0, tr("byte", "bytes"), 0.0),
            ),
        ),
        Lesson(
            "distance", tr("RSSI e distanza", "RSSI and distance"), tr("Una regressione in salotto", "A regression in the living room"), 20, Needs.FLIPPER,
            intuition = listOf(
                tr("Allontanandosi il segnale si diluisce. All'aperto e senza riflessioni la potenza cala col quadrato della distanza. In casa pareti, mobili e corpi fanno di peggio e aggiungono fluttuazioni che non dipendono da quanto sei lontano.", "Moving away, the signal gets diluted. Outdoors and without reflections the power drops with the square of the distance. Indoors, walls, furniture and bodies do worse and add fluctuations that do not depend on how far you are."),
                tr("In scala logaritmica la legge diventa una retta: la pendenza si stima con i minimi quadrati. E la dispersione attorno alla retta ti dice quanto poco vale una singola lettura per stimare la distanza.", "On a logarithmic scale the law becomes a straight line: the slope is estimated with least squares. And the scatter around the line tells you how little a single reading is worth for estimating distance."),
            ),
            formulas = listOf(
                Formula("RSSI(d) = P₀ − 10·n·log₁₀(d) + ε", tr("P₀ è il livello a 1 m, n l'esponente, ε ~ N(0, σ²).", "P₀ is the level at 1 m, n the exponent, ε ~ N(0, σ²).")),
                Formula(tr("n̂ = −pendenza / 10", "n̂ = −slope / 10"), tr("Dalla regressione di RSSI su log₁₀(d).", "From the regression of RSSI on log₁₀(d).")),
                Formula("d̂ = 10^((P₀ − RSSI)/(10n))", tr("Invertire la formula moltiplica l'errore: 6 dB di σ con n = 2 sono un fattore 2.", "Inverting the formula multiplies the error: 6 dB of σ with n = 2 is a factor of 2.")),
            ),
            visualHint = tr("Aumenta le fluttuazioni e guarda l'intervallo di previsione. Poi togli la scala logaritmica.", "Increase the fluctuations and look at the prediction interval. Then turn off the logarithmic scale."),
            visual = { DistanceVisual() },
            experiment = listOf(
                tr("Avvia un beacon sul Flipper e appoggialo su una sedia, lontano dal metallo.", "Start a beacon on the Flipper and rest it on a chair, away from metal."),
                tr("Nel laboratorio scegli Misurati dal telefono e seleziona il Flipper.", "In the lab choose Measured by the phone and select the Flipper."),
                tr("Misura col metro 0,5, 1, 2, 4 e 8 metri e raccogli 20 campioni per punto, girando un po' il telefono.", "Measure 0.5, 1, 2, 4 and 8 metres with a tape and collect 20 samples per point, turning the phone a little."),
                tr("Leggi l'esponente stimato e il suo intervallo. Ripeti mettendoti fra i due dispositivi.", "Read the estimated exponent and its interval. Repeat while standing between the two devices."),
            ),
            labName = tr("Apri RSSI e distanza", "Open RSSI and distance"),
            openLab = { it.stats.tool = StatsTool.DISTANCE; it.stats.measuredSource = true; it.go(Place.STATS) },
            observations = listOf(
                tr("In casa l'esponente sta di solito fra 1,6 e 3,5; in un corridoio può scendere sotto 2, perché le pareti guidano l'onda.", "Indoors the exponent is usually between 1.6 and 3.5; in a corridor it can drop below 2, because the walls guide the wave."),
                tr("I campioni nello stesso punto sono simili fra loro ma possono stare tutti sopra o sotto la retta: non sono indipendenti.", "Samples taken at the same point are similar to each other but may all lie above or below the line: they are not independent."),
                tr("Il tuo corpo in mezzo costa facilmente 10 dB o più a 2,4 GHz.", "Your body in between easily costs 10 dB or more at 2.4 GHz."),
            ),
            exercises = listOf(
                Exercise(tr("P₀ = −59 dBm, n = 2, ricevi −75 dBm. Che distanza stimi?", "P₀ = −59 dBm, n = 2, you receive −75 dBm. What distance do you estimate?"), "10^((−59 + 75)/20) = 10^0,8 = 6,3 m.", 10.0.pow(0.8), "m"),
                Exercise(tr("Stessi valori ma n = 3. E adesso?", "Same values but n = 3. And now?"), tr("10^(16/30) = 3,4 m. Sbagliare l'esponente dimezza la distanza: va stimato nel tuo ambiente.", "10^(16/30) = 3.4 m. Getting the exponent wrong halves the distance: it must be estimated in your own environment."), 10.0.pow(16 / 30.0), "m"),
                Exercise(tr("Perché mediare 1000 campioni presi senza muoversi non basta?", "Why is averaging 1000 samples taken without moving not enough?"), tr("La media riduce il rumore di misura, non lo scarto dovuto alle riflessioni in quel punto, uguale per tutti i campioni. Bisogna cambiare posizione: sono effetti casuali di gruppo.", "The average reduces the measurement noise, not the offset due to reflections at that point, which is the same for all samples. You have to change position: these are random group effects.")),
            ),
        ),
        Lesson(
            "gatt", tr("Collegarsi: GATT", "Connecting: GATT"), tr("Servizi, caratteristiche, notifiche", "Services, characteristics, notifications"), 16, Needs.TWO_PHONES,
            intuition = listOf(
                tr("Dopo l'annuncio due dispositivi possono collegarsi. La periferica espone una specie di armadio: i servizi sono i cassetti, le caratteristiche gli oggetti etichettati. Il central apre, legge, scrive, oppure chiede di essere avvisato quando qualcosa cambia.", "After the advertisement two devices can connect. The peripheral exposes a kind of cabinet: services are the drawers, characteristics the labelled objects. The central opens, reads, writes, or asks to be told when something changes."),
                tr("Le etichette sono UUID: quelle brevi da 16 bit sono standard, quelle da 128 bit se le inventa chiunque.", "The labels are UUIDs: the short 16-bit ones are standard, the 128-bit ones can be made up by anyone."),
            ),
            formulas = listOf(
                Formula("0000xxxx-0000-1000-8000-00805F9B34FB", tr("Un UUID breve xxxx sta al posto delle x.", "A short UUID xxxx takes the place of the x's.")),
                Formula(tr("Scrivere 01 00 sul descrittore 0x2902", "Writing 01 00 to descriptor 0x2902"), tr("È così che il central si iscrive alle notifiche.", "This is how the central subscribes to notifications.")),
                Formula(tr("dati per notifica = MTU − 3", "data per notification = MTU − 3"), tr("Tre byte se ne vanno per operazione e indirizzo dell'attributo.", "Three bytes go to the operation and the attribute address.")),
            ),
            visualHint = tr("Cambia il valore nel sensore e guarda i byte che il central leggerebbe.", "Change the value in the sensor and look at the bytes the central would read."),
            visual = { GattVisual() },
            experiment = listOf(
                tr("Su questo telefono apri Periferica virtuale, scegli Stazione ambientale e avvia.", "On this phone open Virtual peripheral, choose Environmental station and start it."),
                tr("Da un secondo telefono con RadioLab, o con nRF Connect, cerca il dispositivo e collegati.", "From a second phone with RadioLab, or with nRF Connect, find the device and connect."),
                tr("Leggi la temperatura, poi attiva le notifiche e qui accendi la serie simulata.", "Read the temperature, then enable notifications and turn on the simulated series here."),
                tr("Prova LED RGB: scrivi FF 00 00 dal secondo telefono e guarda il colore su questo.", "Try RGB LED: write FF 00 00 from the second phone and look at the colour on this one."),
            ),
            labName = tr("Apri la Periferica virtuale", "Open the Virtual peripheral"),
            openLab = { it.ble.tool = BleTool.PERIPHERAL; it.ble.beaconMode = false; it.go(Place.BLE) },
            observations = listOf(
                tr("Nel registro vedi ogni lettura, scrittura e iscrizione con l'ora al millisecondo.", "In the log you see every read, write and subscription with the time to the millisecond."),
                tr("Senza iscrizione i nuovi valori non partono: il central deve chiederli.", "Without a subscription new values are not sent: the central must ask for them."),
                tr("Il Flipper Zero non può fare la parte del central: serve un altro telefono o un computer.", "The Flipper Zero cannot play the central: another phone or a computer is needed."),
            ),
            exercises = listOf(
                Exercise(tr("Leggi 66 08 dalla caratteristica Temperatura (sint16, centesimi). Quanti gradi sono?", "You read 66 08 from the Temperature characteristic (sint16, hundredths). How many degrees is that?"), tr("0x0866 = 2150, cioè 21,50 °C.", "0x0866 = 2150, that is 21.50 °C."), 21.5, "°C", 0.001),
                Exercise(tr("Con l'MTU predefinita di 23 byte, quanti byte di dati porta una notifica?", "With the default MTU of 23 bytes, how many bytes of data does a notification carry?"), tr("23 − 3 = 20 byte. Per questo tanti dispositivi spezzano i messaggi in blocchi da 20.", "23 − 3 = 20 bytes. This is why so many devices split messages into blocks of 20."), 20.0, tr("byte", "bytes"), 0.0),
                Exercise(tr("Meglio leggere ogni secondo o usare le notifiche?", "Is it better to read every second or to use notifications?"), tr("Le notifiche: il central può dormire e la periferica trasmette solo quando c'è qualcosa di nuovo. Le letture periodiche sprecano energia e scoprono i cambiamenti in ritardo.", "Notifications: the central can sleep and the peripheral transmits only when there is something new. Periodic reads waste energy and discover changes late.")),
            ),
        ),
        Lesson(
            "raw", tr("Dal RAW ai bit", "From RAW to bits"), tr("Un sensore a 433 MHz visto dalle durate", "A 433 MHz sensor seen through its durations"), 18, Needs.FLIPPER,
            intuition = listOf(
                tr("Il Flipper in Read RAW non registra l'onda: annota per quanti microsecondi la portante c'è e per quanti non c'è. Sembra poco, ma in OOK è tutto quello che serve.", "In Read RAW the Flipper does not record the wave: it notes for how many microseconds the carrier is there and for how many it is not. It seems little, but in OOK it is all you need."),
                tr("Le durate non sono casuali: si raccolgono attorno a pochi valori, multipli di un'unità di tempo. Trovarli è un problema di clustering, e da lì la codifica si legge quasi da sola.", "The durations are not random: they gather around a few values, multiples of a time unit. Finding them is a clustering problem, and from there the code almost reads itself."),
            ),
            formulas = listOf(
                Formula("d_i = k_i·T + ε_i", tr("Ogni durata è un multiplo intero dell'unità T, più jitter.", "Every duration is an integer multiple of the unit T, plus jitter.")),
                Formula("r[τ] = Σ (x[t] − x̄)(x[t+τ] − x̄) / Σ (x[t] − x̄)²", tr("Autocorrelazione: un picco lontano rivela la ripetizione del messaggio.", "Autocorrelation: a distant peak reveals the repetition of the message.")),
                Formula("RAW_Data: 400 -800 800 -400 …", tr("Positivo: portante presente. Negativo: assente. In microsecondi.", "Positive: carrier present. Negative: absent. In microseconds.")),
            ),
            visualHint = tr("Scegli un protocollo e guarda dove si raccolgono le durate. Poi aumenta il jitter finché i gruppi si confondono.", "Choose a protocol and look at where the durations gather. Then increase the jitter until the groups blur together."),
            visual = { PulsesVisual() },
            experiment = listOf(
                tr("Registra col Flipper un tuo sensore meteo a 433,92 MHz con modulazione AM650, come spiegato nella guida del laboratorio.", "With the Flipper record your own 433.92 MHz weather sensor with AM650 modulation, as explained in the lab guide."),
                tr("Condividi il file .sub con RadioLab e seleziona una raffica.", "Share the .sub file with RadioLab and select a burst."),
                tr("Leggi i gruppi di durate e l'unità di tempo stimata. Che codifica può essere?", "Read the duration groups and the estimated time unit. Which code could it be?"),
                tr("Registra di nuovo quando la temperatura è cambiata e cerca quali durate sono diverse.", "Record again when the temperature has changed and look for the durations that differ."),
            ),
            labName = tr("Apri l'analisi degli impulsi", "Open the pulse analysis"),
            openLab = { it.subGhz.tool = SubTool.ANALYSIS; it.go(Place.SUB_GHZ) },
            observations = listOf(
                tr("Con la PWM cambiano sia impulsi sia pause; con la distanza fra impulsi gli impulsi sono tutti uguali e variano solo le pause; con Manchester esistono due sole durate, T e 2T.", "With PWM both pulses and gaps change; with pulse distance the pulses are all equal and only the gaps vary; with Manchester there are only two durations, T and 2T."),
                tr("L'autocorrelazione ha un picco alla distanza fra due ripetizioni dello stesso messaggio.", "The autocorrelation has a peak at the distance between two repetitions of the same message."),
                tr("Prima del messaggio ci sono impulsi casuali: è il ricevitore che amplifica il rumore quando nessuno trasmette.", "Before the message there are random pulses: it is the receiver amplifying noise when nobody transmits."),
            ),
            exercises = listOf(
                Exercise(tr("I gruppi sono centrati a 402, 798 e 3205 µs. Qual è l'unità di tempo più probabile?", "The groups are centred at 402, 798 and 3205 µs. What is the most likely time unit?"), tr("I rapporti sono circa 1, 2 e 8: l'unità è 400 µs.", "The ratios are about 1, 2 and 8: the unit is 400 µs."), 400.0, "µs"),
                Exercise(tr("Un campo di 12 bit vale 1214, con passo 0,1 °C e offset −100 °C. Che temperatura è?", "A 12-bit field is 1214, with a step of 0.1 °C and an offset of −100 °C. What temperature is it?"), "1214·0,1 − 100 = 21,4 °C.", 21.4, "°C", 0.001),
                Exercise(tr("Il messaggio è ripetuto tre volte e due copie su tre coincidono. Come decidi?", "The message is repeated three times and two copies out of three agree. How do you decide?"), tr("Prima guarda il controllo (CRC o somma): se una copia è valida usala. Altrimenti si può votare bit per bit, ma tre errori nello stesso punto passano inosservati.", "First look at the check (CRC or sum): if one copy is valid, use it. Otherwise you can vote bit by bit, but three errors at the same point go unnoticed.")),
            ),
        ),
        Lesson(
            "mystery", tr("Prova finale: il segnale ignoto", "Final test: the unknown signal"), tr("Dagli impulsi al valore fisico", "From pulses to the physical value"), 25, Needs.PHONE,
            intuition = listOf(
                tr("Hai tutti i pezzi. Qui trovi un segnale di uno dei tre protocolli inventati per RadioLab, con valori nascosti. Devi risalire dagli impulsi al numero che il sensore voleva comunicare.", "You have all the pieces. Here you find a signal from one of the three protocols invented for RadioLab, with hidden values. You have to work back from the pulses to the number the sensor wanted to communicate."),
                tr("Il metodo è sempre lo stesso: misura le durate, trova l'unità di tempo, riconosci la codifica, trova l'inizio del messaggio, estrai i bit, verifica il controllo, applica scala e offset.", "The method is always the same: measure the durations, find the time unit, recognise the code, find the start of the message, extract the bits, verify the check, apply scale and offset."),
            ),
            formulas = listOf(
                Formula(tr("impulsi → T → codifica → bit → campi → valori", "pulses → T → code → bits → fields → values"), tr("La catena inversa di quella del trasmettitore.", "The transmitter's chain in reverse.")),
                Formula(tr("valore = grezzo·scala + offset", "value = raw·scale + offset"), tr("L'ultimo passo, scritto nella documentazione del protocollo.", "The last step, written in the protocol documentation.")),
                Formula(tr("P(controllo giusto per caso) ≈ 2⁻⁸", "P(check right by chance) ≈ 2⁻⁸"), tr("Un controllo di 8 bit lascia passare circa un errore su 256.", "An 8-bit check lets through about one error in 256.")),
            ),
            visualHint = tr("Ingrandisci il segnale con due dita e misura con i cursori. Gli aiuti ci sono, ma prova prima senza.", "Zoom into the signal with two fingers and measure with the cursors. Hints are there, but try without them first."),
            visual = { MysteryVisual() },
            experiment = listOf(
                tr("Decodifica almeno un segnale senza aiuti.", "Decode at least one signal without hints."),
                tr("Nel Trasmettitore virtuale imposta tu i valori e aumenta jitter e disturbi finché il controllo fallisce.", "In the Virtual transmitter set the values yourself and increase jitter and glitches until the check fails."),
                tr("Applica lo stesso metodo a una registrazione vera di un tuo sensore.", "Apply the same method to a real recording of one of your sensors."),
            ),
            labName = tr("Apri il Trasmettitore virtuale", "Open the Virtual transmitter"),
            openLab = { it.subGhz.tool = SubTool.PROTOCOLS; it.go(Place.SUB_GHZ) },
            observations = listOf(
                tr("RL-1 si riconosce dall'impulso iniziale lungo 3200 µs, RL-2 dalle sole durate 250 e 500 µs, RL-3 dagli impulsi tutti uguali da 500 µs.", "RL-1 is recognised by the long 3200 µs initial pulse, RL-2 by having only 250 and 500 µs durations, RL-3 by pulses that are all 500 µs."),
                tr("Il controllo fallisce prima che il segnale sembri rovinato a occhio: basta un bit.", "The check fails before the signal looks damaged to the eye: one bit is enough."),
                tr("Su un protocollo vero la documentazione non c'è: al suo posto si confrontano molte registrazioni con il valore letto sul display.", "For a real protocol the documentation does not exist: instead you compare many recordings with the value read on the display."),
            ),
            exercises = listOf(
                Exercise(tr("Un controllo di 8 bit è valido per caso con probabilità 1/256. Su 10 000 pacchetti rovinati, quanti passano?", "An 8-bit check is valid by chance with probability 1/256. Out of 10,000 damaged packets, how many get through?"), tr("10 000/256 ≈ 39. Per questo i protocolli seri usano 16 o 32 bit.", "10,000/256 ≈ 39. This is why serious protocols use 16 or 32 bits."), 10_000 / 256.0, "", 0.06),
                Exercise(tr("Come scopriresti quale campo è la temperatura in un protocollo sconosciuto?", "How would you find out which field is the temperature in an unknown protocol?"), tr("Registra lo stesso sensore a temperature diverse, allinea i pacchetti e cerca i bit che cambiano insieme al valore. Una regressione del campo sul valore del display dà scala e offset.", "Record the same sensor at different temperatures, align the packets and look for the bits that change together with the value. A regression of the field on the displayed value gives scale and offset.")),
                Exercise(tr("Molti telecomandi usano un codice che cambia a ogni pressione. Perché questo metodo non basta?", "Many remote controls use a code that changes at every press. Why is this method not enough?"), tr("Il campo che cambia è cifrato con una chiave segreta: riconosci struttura e durate, ma non puoi prevedere il codice successivo. È una protezione voluta, contro chi registra e ripete.", "The changing field is encrypted with a secret key: you recognise structure and durations, but you cannot predict the next code. It is a deliberate protection against those who record and replay.")),
            ),
        ),
    ),
)

object Lessons {
    val chapters: List<Chapter> by PerLanguage { listOf(WAVES, MODULATIONS, RECEIVER, PROTOCOLS) }
    val all: List<Lesson> by PerLanguage { chapters.flatMap { it.lessons } }
    fun find(id: String): Lesson? = all.firstOrNull { it.id == id }
}
