package app.radiolab.ui.course

import app.radiolab.core.stats.Normal
import app.radiolab.ui.Place
import app.radiolab.ui.signals.LinkView
import app.radiolab.ui.signals.SignalTool
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

private const val C = 299_792_458.0

internal val WAVES = Chapter(
    "Onde, numeri e spettri",
    listOf(
        Lesson(
            "carrier", "La portante", "Ampiezza, frequenza, fase", 10, Needs.PHONE,
            intuition = listOf(
                "Una radio trasmette un'oscillazione regolare: la portante. Da sola non dice nulla, è un foglio bianco. L'informazione nasce quando il trasmettitore cambia una delle sue tre manopole: quanto è forte (ampiezza), quanto oscilla in fretta (frequenza), a che punto del ciclo si trova (fase).",
                "Tutte le modulazioni che studierai, dal telecomando del garage al Bluetooth, muovono una o più di queste manopole.",
            ),
            formulas = listOf(
                Formula("s(t) = A·cos(2πft + φ)", "A è l'ampiezza, f la frequenza in hertz, φ la fase in radianti."),
                Formula("λ = c / f", "Lunghezza d'onda: quanto spazio occupa un ciclo. c = 299 792 458 m/s."),
                Formula("P = A² / 2", "Potenza media su un carico unitario: dipende dal quadrato dell'ampiezza."),
            ),
            visualHint = "Muovi i cursori e osserva quale aspetto dell'onda cambia. Tocca il grafico per mettere un cursore, usa due dita per ingrandire.",
            visual = { CarrierVisual() },
            experiment = listOf(
                "Nel laboratorio imposta 5 Hz e misura il periodo con i cursori A e B: tocca una cresta, attiva B, tocca la cresta successiva.",
                "Raddoppia l'ampiezza e guarda di quanti dB sale il picco nello spettro.",
                "Cambia solo la fase e controlla se lo spettro si muove.",
            ),
            labName = "Apri il laboratorio Portante",
            openLab = { it.signals.tool = SignalTool.CARRIER; it.go(Place.SIGNALS) },
            observations = listOf(
                "La distanza fra due creste è 1/f, cioè 0,2 s a 5 Hz.",
                "Raddoppiando l'ampiezza il picco sale di 6 dB, perché la potenza diventa quattro volte tanto.",
                "La fase sposta l'onda nel tempo, ma il modulo dello spettro resta uguale: chi guarda solo l'intensità non può vedere la fase.",
            ),
            exercises = listOf(
                Exercise("Quanto è lunga l'onda di un sensore a 433,92 MHz?", "λ = c/f = 299 792 458 / 433 920 000 ≈ 0,691 m, cioè 69,1 cm. Un'antenna a quarto d'onda è lunga circa 17 cm: per questo i telecomandi, molto più piccoli, irradiano poco.", C / 433.92e6 * 100, "cm"),
                Exercise("Un simbolo dura 400 µs. Quanti cicli di portante a 433,92 MHz contiene?", "433 920 000 × 0,0004 = 173 568 cicli. Nei grafici ne disegniamo quattro: altrimenti vedresti una macchia uniforme.", 433.92e6 * 400e-6, "cicli"),
                Exercise("L'ampiezza triplica. Di quante volte cresce la potenza?", "La potenza va col quadrato: 3² = 9 volte, circa 9,5 dB.", 9.0, "volte"),
            ),
        ),
        Lesson(
            "decibel", "Decibel e rumore", "Come si misura quanto un segnale è forte", 12, Needs.PHONE,
            intuition = listOf(
                "Fra il segnale che esce da un trasmettitore e quello che arriva a un ricevitore ci sono spesso dieci ordini di grandezza. Con i logaritmi le moltiplicazioni diventano somme e i numeri tornano maneggevoli: 3 dB sono il doppio della potenza, 10 dB dieci volte.",
                "Il rumore c'è sempre: gli elettroni si agitano per il solo fatto di essere caldi. Conta quindi il rapporto fra segnale e rumore, non il livello assoluto.",
            ),
            formulas = listOf(
                Formula("dB = 10·log₁₀(P₂/P₁)", "Un rapporto fra potenze. Fra ampiezze il fattore è 20."),
                Formula("P[dBm] = 10·log₁₀(P / 1 mW)", "Livello assoluto riferito a un milliwatt: 0 dBm = 1 mW."),
                Formula("N = −174 + 10·log₁₀(B) + NF", "Rumore di fondo in dBm con banda B in hertz a temperatura ambiente; NF è la cifra di rumore del ricevitore."),
                Formula("SNR = P − N", "In dB il rapporto diventa una differenza."),
            ),
            visualHint = "Abbassa l'SNR finché non riconosci più l'onda nel tempo. Poi guarda lo spettro: lì si vede ancora.",
            visual = { NoiseVisual() },
            experiment = listOf(
                "Nel laboratorio attiva il rumore e porta l'SNR a −10 dB.",
                "Cerca la portante nel grafico del tempo, poi in quello dello spettro.",
                "Cambia il seme casuale e verifica quali dettagli restano e quali no.",
            ),
            labName = "Apri Portante con rumore",
            openLab = { it.signals.carrierNoise = true; it.signals.carrierSnr = -10.0; it.signals.tool = SignalTool.CARRIER; it.go(Place.SIGNALS) },
            observations = listOf(
                "A −10 dB l'onda è invisibile nel tempo ma il picco nello spettro emerge ancora: la FFT somma in fase il segnale e in modo casuale il rumore.",
                "Cambiando seme il picco resta alla stessa frequenza, mentre il fondo si rimescola.",
            ),
            exercises = listOf(
                Exercise("Ricevi −90 dBm. Quanti milliwatt sono?", "10^(−90/10) = 10⁻⁹ mW, un picowatt. Un telefono riceve senza sforzo segnali così.", 1e-9, "mW"),
                Exercise("Un ricevitore ha banda 200 kHz e cifra di rumore 10 dB. Qual è il suo rumore di fondo?", "−174 + 10·log₁₀(200 000) + 10 = −174 + 53 + 10 ≈ −111 dBm. Un segnale a −101 dBm avrebbe quindi 10 dB di SNR.", -174 + 10 * log10(200e3) + 10, "dBm", 0.005),
                Exercise("Un segnale di 10 dBm perde 60 dB lungo il percorso e un'antenna ne recupera 3. Che livello arriva?", "Si sommano: 10 − 60 + 3 = −47 dBm. È il bilancio di collegamento.", -47.0, "dBm", 0.005),
            ),
        ),
        Lesson(
            "sampling", "Campionamento e aliasing", "Dal continuo ai numeri", 10, Needs.PHONE,
            intuition = listOf(
                "Un computer non vede l'onda: vede fotografie scattate a intervalli regolari. Se le fotografie sono troppo rade, un'onda veloce sembra lenta, come le ruote delle carrozze che nei film girano all'indietro.",
                "Non è un errore di misura che si possa correggere dopo: i due segnali producono esattamente gli stessi numeri.",
            ),
            formulas = listOf(
                Formula("x[n] = s(n / fs)", "I campioni, presi ogni 1/fs secondi."),
                Formula("f < fs / 2", "Condizione di Nyquist per un segnale reale."),
                Formula("fa = |f − fs·arrotonda(f/fs)|", "Frequenza apparente quando la condizione non è rispettata."),
            ),
            visualHint = "Alza la frequenza del tono oltre metà di quella di campionamento: i punti rosa stanno su entrambe le curve.",
            visual = { SamplingVisual() },
            experiment = listOf(
                "Tieni fs a 20 Hz e sposta il tono da 3 a 17 Hz: confronta le frequenze apparenti.",
                "Porta il tono esattamente a 20 Hz.",
                "Trova un'altra frequenza che, campionata a 20 Hz, sembri 3 Hz.",
            ),
            labName = "Apri il laboratorio Campionamento",
            openLab = { it.signals.tool = SignalTool.SAMPLING; it.go(Place.SIGNALS) },
            observations = listOf(
                "3 Hz e 17 Hz danno la stessa frequenza apparente: 17 si ripiega attorno a 10 Hz.",
                "A 20 Hz tutti i campioni sono uguali: il tono sembra una costante.",
                "Funzionano 17, 23, 37, 43 Hz: tutte quelle della forma 20k ± 3.",
            ),
            exercises = listOf(
                Exercise("Un tono a 1000 Hz è campionato a 700 Hz. Che frequenza appare?", "1000/700 = 1,43, arrotondato a 1. |1000 − 700| = 300 Hz.", 300.0, "Hz"),
                Exercise("Vuoi catturare un segnale fino a 20 kHz. Qual è la minima frequenza di campionamento teorica?", "Il doppio della frequenza massima: 40 kHz. I CD usano 44,1 kHz per lasciare spazio al filtro anti-aliasing.", 40.0, "kHz"),
                Exercise("Perché il filtro anti-aliasing va messo prima del convertitore e non dopo?", "Dopo il campionamento le frequenze alte si sono già sovrapposte a quelle basse e sono indistinguibili. Solo un filtro analogico, prima, può toglierle."),
            ),
        ),
        Lesson(
            "fft", "Lo spettro con la FFT", "Risoluzione, finestre, tempo e frequenza", 14, Needs.PHONE,
            intuition = listOf(
                "La trasformata di Fourier confronta il segnale con tante sinusoidi e dice quanto somiglia a ciascuna. In termini statistici è una regressione su una base ortogonale: ogni coefficiente è la proiezione dei dati su una frequenza.",
                "Per distinguere due frequenze vicine bisogna osservare abbastanza a lungo perché si sfasino di un ciclo. Chi guarda poco vede sfocato.",
            ),
            formulas = listOf(
                Formula("X[k] = Σ x[n]·e^(−j2πkn/N)", "Trasformata discreta. La FFT la calcola in N·log N operazioni invece di N²."),
                Formula("Δf ≈ fs / N = 1 / T", "Risoluzione: dipende solo dalla durata osservata T."),
                Formula("w[n] = ½ − ½·cos(2πn/N)", "Finestra di Hann: attenua i bordi e abbassa i lobi laterali, allargando un po' il picco."),
            ),
            visualHint = "Due toni, il primo a 100 Hz. Avvicinali finché si fondono, poi allunga l'osservazione. Prova anche un secondo tono molto debole.",
            visual = { SpectrumVisual() },
            experiment = listOf(
                "Metti i toni a 6 Hz di distanza e trova quanti campioni servono per separarli.",
                "Porta il secondo tono a −45 dB e distanza 25 Hz con 512 campioni, poi confronta finestra rettangolare e Hann.",
                "Nel laboratorio Dal bit all'onda guarda lo spettrogramma di una FSK: è una FFT ripetuta su finestre brevi.",
            ),
            labName = "Apri uno spettrogramma",
            openLab = {
                it.signals.link = it.signals.link.copy(modulation = app.radiolab.core.dsp.Modulation.FSK, fskIndex = 4.0, esN0Db = 22.0)
                it.signals.view = LinkView.SPECTROGRAM; it.signals.tool = SignalTool.LINK; it.go(Place.SIGNALS)
            },
            observations = listOf(
                "Servono circa 256–512 campioni: 1/T deve scendere sotto la distanza fra i toni. Con Hann ne servono un po' di più.",
                "Con la finestra rettangolare il tono debole sparisce sotto i lobi laterali del forte. Con Hann riappare.",
                "Nello spettrogramma o vedi bene quando cambia la frequenza o vedi bene quale frequenza è: mai entrambe le cose.",
            ),
            exercises = listOf(
                Exercise("Campioni a 1 MHz e vuoi distinguere due portanti a 500 Hz l'una dall'altra. Quanti millisecondi devi osservare, almeno?", "T ≈ 1/Δf = 1/500 s = 2 ms, cioè 2000 campioni.", 2.0, "ms"),
                Exercise("Aggiungi zeri in coda al segnale prima della FFT. La risoluzione migliora?", "No. Gli zeri infittiscono i punti calcolati sulla stessa curva, ma l'informazione viene solo dalla durata osservata."),
            ),
        ),
        Lesson(
            "iq", "I e Q: la banda base", "Perché le radio usano numeri complessi", 14, Needs.PHONE,
            intuition = listOf(
                "Seguire 433 milioni di oscillazioni al secondo è inutile: l'informazione cambia molto più lentamente. La radio si mette a girare insieme alla portante, come chi osserva una giostra salendo su una giostra gemella. Da lì vede solo le differenze.",
                "Per descrivere quel che resta servono due numeri: quanto il segnale è in passo con l'oscillatore locale (I) e quanto è sfasato di un quarto di giro (Q). Insieme formano un numero complesso.",
            ),
            formulas = listOf(
                Formula("z(t) = I + jQ = A(t)·e^(jφ(t))", "Banda base complessa: modulo e angolo sono ampiezza e fase."),
                Formula("s(t) = Re[ z(t)·e^(j2πfc·t) ]", "Dalla banda base al segnale a radiofrequenza."),
                Formula("Δf = (1/2π)·dφ/dt", "La frequenza istantanea è la velocità di rotazione."),
            ),
            visualHint = "Cambia lo scarto di frequenza e guarda il punto girare. Con scarto zero resta fermo: è una portante pura vista dalla giostra giusta.",
            visual = { PhasorVisual() },
            experiment = listOf(
                "Metti Δf = 0 e muovi solo la fase: annota i valori di I e Q a 0°, 90° e 180°.",
                "Metti Δf = 1 Hz e poi −1 Hz: confronta quale fra I e Q arriva prima.",
                "Nel laboratorio Dal bit all'onda, con BPSK, aggiungi un errore di frequenza e guarda la costellazione.",
            ),
            labName = "Apri la costellazione",
            openLab = {
                it.signals.link = it.signals.link.copy(modulation = app.radiolab.core.dsp.Modulation.BPSK, frequencyOffset = 0.02, esN0Db = 20.0)
                it.signals.view = LinkView.CONSTELLATION; it.signals.tool = SignalTool.LINK; it.go(Place.SIGNALS)
            },
            observations = listOf(
                "A 0° il punto è (A, 0), a 90° è (0, A), a 180° è (−A, 0).",
                "Con Δf positivo I raggiunge il massimo un quarto di ciclo prima di Q. Con Δf negativo succede il contrario: con il solo I le due situazioni sarebbero identiche.",
                "Un errore di frequenza trasforma i due punti in archi: la costellazione ruota di simbolo in simbolo.",
            ),
            exercises = listOf(
                Exercise("Un campione vale I = 3, Q = 4. Qual è l'ampiezza?", "√(3² + 4²) = 5.", 5.0),
                Exercise("E qual è la sua fase in gradi?", "atan2(4, 3) = 53,1°.", kotlin.math.atan2(4.0, 3.0) * 180 / PI, "gradi", 0.01),
                Exercise("Fra due campioni distanti 1 µs la fase avanza di 36°. Qual è lo scarto di frequenza in kHz?", "36° sono un decimo di giro in un microsecondo: 0,1 / 10⁻⁶ = 100 000 Hz, cioè 100 kHz.", 100.0, "kHz"),
            ),
        ),
    ),
)

internal val RECEIVER = Chapter(
    "Il ricevitore",
    listOf(
        Lesson(
            "matched", "Il filtro adattato", "Usare tutta l'energia del simbolo", 14, Needs.PHONE,
            intuition = listOf(
                "Se guardi un solo istante, il rumore di quell'istante decide per te. Se fai la media su tutta la durata del simbolo, il segnale si somma sempre dalla stessa parte e il rumore si compensa in parte da solo.",
                "Il filtro adattato è la versione ottimale di questa media: pesa ogni campione secondo la forma attesa dell'impulso. Uno statistico lo riconosce subito: è una correlazione con il modello, cioè la statistica sufficiente per decidere.",
            ),
            formulas = listOf(
                Formula("h[n] = p*[N − n]", "La risposta è l'impulso atteso, ribaltato nel tempo e coniugato."),
                Formula("y = Σ r[n]·p*[n]", "All'istante giusto l'uscita è la correlazione col modello."),
                Formula("SNR max = Es / N0", "Con rumore bianco nessun filtro lineare può fare meglio: segue dalla disuguaglianza di Cauchy–Schwarz."),
            ),
            visualHint = "Spegni il filtro e conta gli errori, poi riaccendilo a parità di rumore.",
            visual = { MatchedVisual() },
            experiment = listOf(
                "Imposta Es/N0 = 6 dB. Con il filtro spento premi più volte Altro rumore e annota gli errori.",
                "Riaccendi il filtro e ripeti con gli stessi semi.",
                "Nel laboratorio Filtri prova passa-basso e passa-banda su tre toni immersi nel rumore.",
            ),
            labName = "Apri il laboratorio Filtri",
            openLab = { it.signals.tool = SignalTool.FILTERS; it.go(Place.SIGNALS) },
            observations = listOf(
                "Senza filtro circa un bit su tre o quattro è sbagliato, quasi come tirare a sorte.",
                "Con il filtro gli errori scompaiono quasi del tutto: con 32 campioni per simbolo il guadagno è di 15 dB.",
                "L'uscita del filtro sale fino alla fine del simbolo: il momento migliore per decidere è quando tutta l'energia è arrivata.",
            ),
            exercises = listOf(
                Exercise("Con 32 campioni per simbolo, quanti dB guadagna il filtro adattato rispetto a un campione solo?", "La varianza della media di 32 campioni indipendenti è 32 volte più piccola: 10·log₁₀(32) = 15,1 dB.", 10 * log10(32.0), "dB"),
                Exercise("Per quale impulso il filtro adattato coincide con una media mobile?", "Per l'impulso rettangolare: tutti i campioni attesi sono uguali e quindi pesano uguale."),
            ),
        ),
        Lesson(
            "sync", "Sincronismo e diagramma a occhio", "Quando leggere il simbolo", 12, Needs.PHONE,
            intuition = listOf(
                "Il ricevitore non sa quando inizia un simbolo: i due orologi sono indipendenti. Se legge troppo presto o troppo tardi, dentro la misura finisce un pezzo del simbolo vicino.",
                "Sovrapponendo tanti simboli uno sull'altro si ottiene un occhio. Aperto: c'è margine. Chiuso: non c'è istante in cui leggere bene.",
            ),
            formulas = listOf(
                Formula("τ̂ = argmax Σ |y(kT + τ)|²", "Si sceglie il ritardo che rende massima l'energia dei campioni."),
                Formula("y(τ) = a₀·(1−|τ|) + a₁·|τ|", "Con impulsi rettangolari, un errore τ mescola il simbolo vicino in proporzione."),
            ),
            visualHint = "Il sincronismo è spento e c'è un errore del 30 %. Guarda l'occhio, poi accendi il sincronismo.",
            visual = { SyncVisual() },
            experiment = listOf(
                "Muovi l'errore di tempo da −0,45 a 0,45 e guarda quando compaiono gli errori.",
                "Accendi il sincronismo e apri la vista Sincronismo: confronta il ritardo vero e quello scelto.",
                "Nel laboratorio usa una sequenza di soli 1 e osserva la metrica.",
            ),
            labName = "Apri il diagramma a occhio",
            openLab = {
                it.signals.link = it.signals.link.copy(modulation = app.radiolab.core.dsp.Modulation.BPSK, timingOffset = 0.3, symbolSync = false)
                it.signals.view = LinkView.EYE; it.signals.tool = SignalTool.LINK; it.go(Place.SIGNALS)
            },
            observations = listOf(
                "L'occhio si chiude al crescere dell'errore: attorno a mezzo simbolo i due livelli si annullano.",
                "La metrica ha un massimo netto proprio sul ritardo vero.",
                "Con soli 1 la metrica è quasi piatta: senza transizioni non c'è informazione sul tempo. Ecco perché i protocolli cominciano con un preambolo alternato.",
            ),
            exercises = listOf(
                Exercise("Con impulsi rettangolari e un errore del 25 %, quanto vale l'ampiezza letta se il simbolo vicino è opposto (ideale = 1)?", "1·0,75 − 1·0,25 = 0,5: metà del margine è perso.", 0.5),
                Exercise("Due orologi differiscono di 100 parti per milione. Dopo quanti simboli lo scarto arriva al 10 % di un simbolo?", "0,1 / 0,0001 = 1000 simboli. Pacchetti brevi possono sincronizzarsi solo all'inizio, quelli lunghi devono correggere strada facendo.", 1000.0, "simboli"),
            ),
        ),
        Lesson(
            "ber", "Quanti errori: BER e SNR", "Teoria, simulazione e intervalli", 15, Needs.PHONE,
            intuition = listOf(
                "Con rumore gaussiano un errore è inevitabile: ogni tanto il rumore supera la distanza dalla soglia. La domanda utile è quanto spesso.",
                "La curva è ripidissima: pochi dB in più e gli errori calano di mille volte. Per questo una radio sembra funzionare perfettamente e, qualche metro dopo, non funziona più.",
            ),
            formulas = listOf(
                Formula("BPSK, QPSK:  Pb = Q(√(2·Eb/N0))", "Q(x) è la probabilità che una normale standard superi x."),
                Formula("OOK coerente:  Pb = Q(√(Eb/N0))", "A parità di energia media servono 3 dB in più."),
                Formula("FSK non coerente:  Pb = ½·e^(−Eb/2N0)", "Non serve conoscere la fase, e lo si paga."),
                Formula("n ≈ 100 / Pb", "Bit da simulare per una stima entro il 10 % circa."),
            ),
            visualHint = "Premi Simula: i punti sono il conteggio degli errori, le linee la teoria, le bande l'intervallo di confidenza al 95 %.",
            visual = { BerVisual() },
            experiment = listOf(
                "Simula con 10⁴ bit per punto e guarda dove i punti diventano incerti.",
                "Ripeti con 10⁵ e confronta la larghezza delle bande.",
                "Nel laboratorio salva l'esperimento in archivio, poi rifallo con lo stesso seme.",
            ),
            labName = "Apri il laboratorio BER",
            openLab = { it.signals.tool = SignalTool.BER; it.go(Place.SIGNALS) },
            observations = listOf(
                "I punti seguono la teoria finché gli errori contati sono almeno qualche decina.",
                "Con dieci volte più bit la banda si restringe di √10, circa 3 volte.",
                "Lo stesso seme dà esattamente gli stessi errori: l'esperimento è riproducibile.",
            ),
            exercises = listOf(
                Exercise("Qual è la BER teorica della BPSK a Eb/N0 = 6 dB?", "6 dB = 3,98. Q(√7,96) = Q(2,82) ≈ 0,0024: circa un errore ogni 420 bit.", Normal.q(sqrt(2 * 10.0.pow(0.6))), "", 0.05),
                Exercise("Quanti bit servono per stimare una BER di 10⁻⁵ con circa 100 errori?", "100 / 10⁻⁵ = 10⁷ bit.", 1e7, "bit"),
                Exercise("Hai osservato zero errori su 1000 bit. Che cosa puoi dire della BER, al 95 %?", "Regola del tre: con zero eventi il limite superiore è circa 3/n = 0,003. Zero errori non significa BER zero.", 0.003, "", 0.25),
            ),
        ),
        Lesson(
            "detection", "C'è un segnale o no?", "Soglie, falsi allarmi, curve ROC", 14, Needs.PHONE,
            intuition = listOf(
                "Prima di decodificare bisogna accorgersi che qualcuno sta trasmettendo. Una soglia bassa trova tutto, compresi segnali che non esistono. Una soglia alta tace anche quando non dovrebbe.",
                "È un test d'ipotesi: il falso allarme è l'errore di prima specie, la rivelazione è la potenza. Il cursore squelch di una radio è esattamente questa soglia.",
            ),
            formulas = listOf(
                Formula("H₀: x̄ ~ N(0, σ²/n)   H₁: x̄ ~ N(μ, σ²/n)", "Media di n campioni, senza e con il segnale."),
                Formula("η = (σ/√n)·Q⁻¹(α)", "Soglia che dà un falso allarme α."),
                Formula("Pd = Q(Q⁻¹(α) − μ√n/σ)", "Potenza del test. Al variare di α disegna la curva ROC."),
                Formula("AUC = Φ(d′/√2),  d′ = μ√n/σ", "Area sotto la curva: probabilità che un caso con segnale superi uno senza."),
            ),
            visualHint = "Sposta la soglia: il punto rosa scorre lungo la curva. Aumenta i campioni mediati: è la curva stessa a migliorare.",
            visual = { DetectionVisual() },
            experiment = listOf(
                "Scegli α = 0,01 nel laboratorio e leggi la probabilità di rivelazione.",
                "Porta i campioni mediati da 4 a 16 e ripeti.",
                "Cerca il minimo numero di campioni che dà Pd > 0,9 con α = 0,01 e μ = 0,5.",
            ),
            labName = "Apri il laboratorio ROC",
            openLab = { it.stats.tool = app.radiolab.ui.stats.StatsTool.DETECTION; it.go(Place.STATS) },
            observations = listOf(
                "Con α = 0,01, μ = σ = 1 e n = 4 la rivelazione si ferma attorno al 37 %.",
                "Con n = 16 supera il 95 %: la separazione d′ è raddoppiata.",
                "Muovere la soglia sposta sulla curva, non la cambia: solo più energia o meno rumore la migliorano.",
            ),
            exercises = listOf(
                Exercise("Con σ = 1 e n = 4, quale soglia dà un falso allarme dell'1 %?", "η = Q⁻¹(0,01)·σ/√n = 2,326/2 = 1,163.", Normal.quantile(0.99) / 2, "", 0.01),
                Exercise("Con μ = 0,5 e σ = 1, quanti campioni servono per α = 0,01 e Pd = 0,9?", "n = ((2,326 + 1,282)/0,5)² ≈ 52,1, quindi 53. È la stessa formula della numerosità campionaria.", 53.0, "campioni", 0.021),
                Exercise("Uno scanner fa un milione di decisioni al secondo con α = 0,01. È un problema?", "Sì: produrrebbe 10 000 falsi allarmi al secondo. Con tante prove servono soglie molto più severe, come nelle correzioni per confronti multipli."),
            ),
        ),
    ),
)
