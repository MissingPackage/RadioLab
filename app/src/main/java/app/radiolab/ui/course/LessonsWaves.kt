package app.radiolab.ui.course

import app.radiolab.core.stats.Normal
import app.radiolab.core.tr
import app.radiolab.ui.Place
import app.radiolab.ui.signals.LinkView
import app.radiolab.ui.signals.SignalTool
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

private const val C = 299_792_458.0

internal val WAVES get() = Chapter(
    tr("Onde, numeri e spettri", "Waves, numbers and spectra"),
    listOf(
        Lesson(
            "carrier", tr("La portante", "The carrier"), tr("Ampiezza, frequenza, fase", "Amplitude, frequency, phase"), 10, Needs.PHONE,
            intuition = listOf(
                tr("Una radio trasmette un'oscillazione regolare: la portante. Da sola non dice nulla, è un foglio bianco. L'informazione nasce quando il trasmettitore cambia una delle sue tre manopole: quanto è forte (ampiezza), quanto oscilla in fretta (frequenza), a che punto del ciclo si trova (fase).", "A radio transmits a regular oscillation: the carrier. By itself it says nothing, it is a blank page. Information is born when the transmitter changes one of its three knobs: how strong it is (amplitude), how fast it oscillates (frequency), where in the cycle it is (phase)."),
                tr("Tutte le modulazioni che studierai, dal telecomando del garage al Bluetooth, muovono una o più di queste manopole.", "All the modulations you will study, from the garage remote to Bluetooth, turn one or more of these knobs."),
            ),
            formulas = listOf(
                Formula("s(t) = A·cos(2πft + φ)", tr("A è l'ampiezza, f la frequenza in hertz, φ la fase in radianti.", "A is the amplitude, f the frequency in hertz, φ the phase in radians.")),
                Formula("λ = c / f", tr("Lunghezza d'onda: quanto spazio occupa un ciclo. c = 299 792 458 m/s.", "Wavelength: how much space one cycle takes. c = 299,792,458 m/s.")),
                Formula("P = A² / 2", tr("Potenza media su un carico unitario: dipende dal quadrato dell'ampiezza.", "Average power on a unit load: it depends on the square of the amplitude.")),
            ),
            visualHint = tr("Muovi i cursori e osserva quale aspetto dell'onda cambia. Tocca il grafico per mettere un cursore, usa due dita per ingrandire.", "Move the sliders and watch which aspect of the wave changes. Tap the chart to place a cursor, use two fingers to zoom."),
            visual = { CarrierVisual() },
            experiment = listOf(
                tr("Nel laboratorio imposta 5 Hz e misura il periodo con i cursori A e B: tocca una cresta, attiva B, tocca la cresta successiva.", "In the lab set 5 Hz and measure the period with cursors A and B: tap a crest, activate B, tap the next crest."),
                tr("Raddoppia l'ampiezza e guarda di quanti dB sale il picco nello spettro.", "Double the amplitude and see by how many dB the peak in the spectrum rises."),
                tr("Cambia solo la fase e controlla se lo spettro si muove.", "Change only the phase and check whether the spectrum moves."),
            ),
            labName = tr("Apri il laboratorio Portante", "Open the Carrier lab"),
            openLab = { it.signals.tool = SignalTool.CARRIER; it.go(Place.SIGNALS) },
            observations = listOf(
                tr("La distanza fra due creste è 1/f, cioè 0,2 s a 5 Hz.", "The distance between two crests is 1/f, that is 0.2 s at 5 Hz."),
                tr("Raddoppiando l'ampiezza il picco sale di 6 dB, perché la potenza diventa quattro volte tanto.", "Doubling the amplitude raises the peak by 6 dB, because the power becomes four times larger."),
                tr("La fase sposta l'onda nel tempo, ma il modulo dello spettro resta uguale: chi guarda solo l'intensità non può vedere la fase.", "The phase shifts the wave in time, but the magnitude of the spectrum stays the same: whoever looks only at intensity cannot see the phase."),
            ),
            exercises = listOf(
                Exercise(tr("Quanto è lunga l'onda di un sensore a 433,92 MHz?", "How long is the wave of a 433.92 MHz sensor?"), tr("λ = c/f = 299 792 458 / 433 920 000 ≈ 0,691 m, cioè 69,1 cm. Un'antenna a quarto d'onda è lunga circa 17 cm: per questo i telecomandi, molto più piccoli, irradiano poco.", "λ = c/f = 299,792,458 / 433,920,000 ≈ 0.691 m, that is 69.1 cm. A quarter-wave antenna is about 17 cm long: this is why remote controls, much smaller, radiate little."), C / 433.92e6 * 100, "cm"),
                Exercise(tr("Un simbolo dura 400 µs. Quanti cicli di portante a 433,92 MHz contiene?", "A symbol lasts 400 µs. How many carrier cycles at 433.92 MHz does it contain?"), tr("433 920 000 × 0,0004 = 173 568 cicli. Nei grafici ne disegniamo quattro: altrimenti vedresti una macchia uniforme.", "433,920,000 × 0.0004 = 173,568 cycles. In the charts we draw four: otherwise you would see a uniform blob."), 433.92e6 * 400e-6, tr("cicli", "cycles")),
                Exercise(tr("L'ampiezza triplica. Di quante volte cresce la potenza?", "The amplitude triples. By how many times does the power grow?"), tr("La potenza va col quadrato: 3² = 9 volte, circa 9,5 dB.", "Power goes with the square: 3² = 9 times, about 9.5 dB."), 9.0, tr("volte", "times")),
            ),
        ),
        Lesson(
            "decibel", tr("Decibel e rumore", "Decibels and noise"), tr("Come si misura quanto un segnale è forte", "How to measure how strong a signal is"), 12, Needs.PHONE,
            intuition = listOf(
                tr("Fra il segnale che esce da un trasmettitore e quello che arriva a un ricevitore ci sono spesso dieci ordini di grandezza. Con i logaritmi le moltiplicazioni diventano somme e i numeri tornano maneggevoli: 3 dB sono il doppio della potenza, 10 dB dieci volte.", "Between the signal leaving a transmitter and the one reaching a receiver there are often ten orders of magnitude. With logarithms multiplications become sums and the numbers become manageable again: 3 dB is twice the power, 10 dB ten times."),
                tr("Il rumore c'è sempre: gli elettroni si agitano per il solo fatto di essere caldi. Conta quindi il rapporto fra segnale e rumore, non il livello assoluto.", "Noise is always there: electrons move about simply because they are warm. What counts is therefore the ratio between signal and noise, not the absolute level."),
            ),
            formulas = listOf(
                Formula("dB = 10·log₁₀(P₂/P₁)", tr("Un rapporto fra potenze. Fra ampiezze il fattore è 20.", "A ratio between powers. Between amplitudes the factor is 20.")),
                Formula("P[dBm] = 10·log₁₀(P / 1 mW)", tr("Livello assoluto riferito a un milliwatt: 0 dBm = 1 mW.", "Absolute level relative to one milliwatt: 0 dBm = 1 mW.")),
                Formula("N = −174 + 10·log₁₀(B) + NF", tr("Rumore di fondo in dBm con banda B in hertz a temperatura ambiente; NF è la cifra di rumore del ricevitore.", "Noise floor in dBm with bandwidth B in hertz at room temperature; NF is the noise figure of the receiver.")),
                Formula("SNR = P − N", tr("In dB il rapporto diventa una differenza.", "In dB the ratio becomes a difference.")),
            ),
            visualHint = tr("Abbassa l'SNR finché non riconosci più l'onda nel tempo. Poi guarda lo spettro: lì si vede ancora.", "Lower the SNR until you no longer recognise the wave in time. Then look at the spectrum: it can still be seen there."),
            visual = { NoiseVisual() },
            experiment = listOf(
                tr("Nel laboratorio attiva il rumore e porta l'SNR a −10 dB.", "In the lab turn on the noise and bring the SNR to −10 dB."),
                tr("Cerca la portante nel grafico del tempo, poi in quello dello spettro.", "Look for the carrier in the time chart, then in the spectrum chart."),
                tr("Cambia il seme casuale e verifica quali dettagli restano e quali no.", "Change the random seed and check which details stay and which do not."),
            ),
            labName = tr("Apri Portante con rumore", "Open Carrier with noise"),
            openLab = { it.signals.carrierNoise = true; it.signals.carrierSnr = -10.0; it.signals.tool = SignalTool.CARRIER; it.go(Place.SIGNALS) },
            observations = listOf(
                tr("A −10 dB l'onda è invisibile nel tempo ma il picco nello spettro emerge ancora: la FFT somma in fase il segnale e in modo casuale il rumore.", "At −10 dB the wave is invisible in time but the peak in the spectrum still emerges: the FFT adds the signal in phase and the noise at random."),
                tr("Cambiando seme il picco resta alla stessa frequenza, mentre il fondo si rimescola.", "Changing the seed the peak stays at the same frequency, while the floor reshuffles."),
            ),
            exercises = listOf(
                Exercise(tr("Ricevi −90 dBm. Quanti milliwatt sono?", "You receive −90 dBm. How many milliwatts is that?"), tr("10^(−90/10) = 10⁻⁹ mW, un picowatt. Un telefono riceve senza sforzo segnali così.", "10^(−90/10) = 10⁻⁹ mW, one picowatt. A phone receives signals like this with ease."), 1e-9, "mW"),
                Exercise(tr("Un ricevitore ha banda 200 kHz e cifra di rumore 10 dB. Qual è il suo rumore di fondo?", "A receiver has a 200 kHz bandwidth and a 10 dB noise figure. What is its noise floor?"), tr("−174 + 10·log₁₀(200 000) + 10 = −174 + 53 + 10 ≈ −111 dBm. Un segnale a −101 dBm avrebbe quindi 10 dB di SNR.", "−174 + 10·log₁₀(200,000) + 10 = −174 + 53 + 10 ≈ −111 dBm. A signal at −101 dBm would therefore have 10 dB of SNR."), -174 + 10 * log10(200e3) + 10, "dBm", 0.005),
                Exercise(tr("Un segnale di 10 dBm perde 60 dB lungo il percorso e un'antenna ne recupera 3. Che livello arriva?", "A 10 dBm signal loses 60 dB along the path and an antenna recovers 3. What level arrives?"), tr("Si sommano: 10 − 60 + 3 = −47 dBm. È il bilancio di collegamento.", "They add up: 10 − 60 + 3 = −47 dBm. This is the link budget."), -47.0, "dBm", 0.005),
            ),
        ),
        Lesson(
            "sampling", tr("Campionamento e aliasing", "Sampling and aliasing"), tr("Dal continuo ai numeri", "From continuous to numbers"), 10, Needs.PHONE,
            intuition = listOf(
                tr("Un computer non vede l'onda: vede fotografie scattate a intervalli regolari. Se le fotografie sono troppo rade, un'onda veloce sembra lenta, come le ruote delle carrozze che nei film girano all'indietro.", "A computer does not see the wave: it sees photographs taken at regular intervals. If the photographs are too sparse, a fast wave looks slow, like carriage wheels that turn backwards in films."),
                tr("Non è un errore di misura che si possa correggere dopo: i due segnali producono esattamente gli stessi numeri.", "It is not a measurement error that can be corrected later: the two signals produce exactly the same numbers."),
            ),
            formulas = listOf(
                Formula("x[n] = s(n / fs)", tr("I campioni, presi ogni 1/fs secondi.", "The samples, taken every 1/fs seconds.")),
                Formula("f < fs / 2", tr("Condizione di Nyquist per un segnale reale.", "Nyquist condition for a real signal.")),
                Formula(tr("fa = |f − fs·arrotonda(f/fs)|", "fa = |f − fs·round(f/fs)|"), tr("Frequenza apparente quando la condizione non è rispettata.", "Apparent frequency when the condition is not met.")),
            ),
            visualHint = tr("Alza la frequenza del tono oltre metà di quella di campionamento: i punti rosa stanno su entrambe le curve.", "Raise the tone frequency above half the sampling rate: the pink points lie on both curves."),
            visual = { SamplingVisual() },
            experiment = listOf(
                tr("Tieni fs a 20 Hz e sposta il tono da 3 a 17 Hz: confronta le frequenze apparenti.", "Keep fs at 20 Hz and move the tone from 3 to 17 Hz: compare the apparent frequencies."),
                tr("Porta il tono esattamente a 20 Hz.", "Bring the tone to exactly 20 Hz."),
                tr("Trova un'altra frequenza che, campionata a 20 Hz, sembri 3 Hz.", "Find another frequency that, sampled at 20 Hz, looks like 3 Hz."),
            ),
            labName = tr("Apri il laboratorio Campionamento", "Open the Sampling lab"),
            openLab = { it.signals.tool = SignalTool.SAMPLING; it.go(Place.SIGNALS) },
            observations = listOf(
                tr("3 Hz e 17 Hz danno la stessa frequenza apparente: 17 si ripiega attorno a 10 Hz.", "3 Hz and 17 Hz give the same apparent frequency: 17 folds around 10 Hz."),
                tr("A 20 Hz tutti i campioni sono uguali: il tono sembra una costante.", "At 20 Hz all samples are equal: the tone looks like a constant."),
                tr("Funzionano 17, 23, 37, 43 Hz: tutte quelle della forma 20k ± 3.", "17, 23, 37 and 43 Hz all work: every frequency of the form 20k ± 3."),
            ),
            exercises = listOf(
                Exercise(tr("Un tono a 1000 Hz è campionato a 700 Hz. Che frequenza appare?", "A 1000 Hz tone is sampled at 700 Hz. What frequency appears?"), tr("1000/700 = 1,43, arrotondato a 1. |1000 − 700| = 300 Hz.", "1000/700 = 1.43, rounded to 1. |1000 − 700| = 300 Hz."), 300.0, "Hz"),
                Exercise(tr("Vuoi catturare un segnale fino a 20 kHz. Qual è la minima frequenza di campionamento teorica?", "You want to capture a signal up to 20 kHz. What is the minimum theoretical sampling rate?"), tr("Il doppio della frequenza massima: 40 kHz. I CD usano 44,1 kHz per lasciare spazio al filtro anti-aliasing.", "Twice the highest frequency: 40 kHz. CDs use 44.1 kHz to leave room for the anti-aliasing filter."), 40.0, "kHz"),
                Exercise(tr("Perché il filtro anti-aliasing va messo prima del convertitore e non dopo?", "Why must the anti-aliasing filter come before the converter and not after?"), tr("Dopo il campionamento le frequenze alte si sono già sovrapposte a quelle basse e sono indistinguibili. Solo un filtro analogico, prima, può toglierle.", "After sampling, the high frequencies have already overlapped the low ones and cannot be told apart. Only an analogue filter, before, can remove them.")),
            ),
        ),
        Lesson(
            "fft", tr("Lo spettro con la FFT", "The spectrum with the FFT"), tr("Risoluzione, finestre, tempo e frequenza", "Resolution, windows, time and frequency"), 14, Needs.PHONE,
            intuition = listOf(
                tr("La trasformata di Fourier confronta il segnale con tante sinusoidi e dice quanto somiglia a ciascuna. In termini statistici è una regressione su una base ortogonale: ogni coefficiente è la proiezione dei dati su una frequenza.", "The Fourier transform compares the signal with many sinusoids and says how much it resembles each one. In statistical terms it is a regression on an orthogonal basis: every coefficient is the projection of the data onto a frequency."),
                tr("Per distinguere due frequenze vicine bisogna osservare abbastanza a lungo perché si sfasino di un ciclo. Chi guarda poco vede sfocato.", "To tell two nearby frequencies apart you must observe long enough for them to drift by one cycle. Whoever looks briefly sees a blur."),
            ),
            formulas = listOf(
                Formula("X[k] = Σ x[n]·e^(−j2πkn/N)", tr("Trasformata discreta. La FFT la calcola in N·log N operazioni invece di N².", "Discrete transform. The FFT computes it in N·log N operations instead of N².")),
                Formula("Δf ≈ fs / N = 1 / T", tr("Risoluzione: dipende solo dalla durata osservata T.", "Resolution: it depends only on the observed duration T.")),
                Formula("w[n] = ½ − ½·cos(2πn/N)", tr("Finestra di Hann: attenua i bordi e abbassa i lobi laterali, allargando un po' il picco.", "Hann window: it tapers the edges and lowers the side lobes, widening the peak a little.")),
            ),
            visualHint = tr("Due toni, il primo a 100 Hz. Avvicinali finché si fondono, poi allunga l'osservazione. Prova anche un secondo tono molto debole.", "Two tones, the first at 100 Hz. Bring them closer until they merge, then lengthen the observation. Also try a very weak second tone."),
            visual = { SpectrumVisual() },
            experiment = listOf(
                tr("Metti i toni a 6 Hz di distanza e trova quanti campioni servono per separarli.", "Put the tones 6 Hz apart and find how many samples are needed to separate them."),
                tr("Porta il secondo tono a −45 dB e distanza 25 Hz con 512 campioni, poi confronta finestra rettangolare e Hann.", "Bring the second tone to −45 dB and 25 Hz away with 512 samples, then compare the rectangular and Hann windows."),
                tr("Nel laboratorio Dal bit all'onda guarda lo spettrogramma di una FSK: è una FFT ripetuta su finestre brevi.", "In the From bit to wave lab look at the spectrogram of an FSK: it is an FFT repeated over short windows."),
            ),
            labName = tr("Apri uno spettrogramma", "Open a spectrogram"),
            openLab = {
                it.signals.link = it.signals.link.copy(modulation = app.radiolab.core.dsp.Modulation.FSK, fskIndex = 4.0, esN0Db = 22.0)
                it.signals.view = LinkView.SPECTROGRAM; it.signals.tool = SignalTool.LINK; it.go(Place.SIGNALS)
            },
            observations = listOf(
                tr("Servono circa 256–512 campioni: 1/T deve scendere sotto la distanza fra i toni. Con Hann ne servono un po' di più.", "About 256–512 samples are needed: 1/T must drop below the distance between the tones. Hann needs a few more."),
                tr("Con la finestra rettangolare il tono debole sparisce sotto i lobi laterali del forte. Con Hann riappare.", "With the rectangular window the weak tone disappears under the side lobes of the strong one. With Hann it reappears."),
                tr("Nello spettrogramma o vedi bene quando cambia la frequenza o vedi bene quale frequenza è: mai entrambe le cose.", "In the spectrogram you see well either when the frequency changes or which frequency it is: never both."),
            ),
            exercises = listOf(
                Exercise(tr("Campioni a 1 MHz e vuoi distinguere due portanti a 500 Hz l'una dall'altra. Quanti millisecondi devi osservare, almeno?", "You sample at 1 MHz and want to distinguish two carriers 500 Hz apart. How many milliseconds must you observe, at least?"), tr("T ≈ 1/Δf = 1/500 s = 2 ms, cioè 2000 campioni.", "T ≈ 1/Δf = 1/500 s = 2 ms, that is 2000 samples."), 2.0, "ms"),
                Exercise(tr("Aggiungi zeri in coda al segnale prima della FFT. La risoluzione migliora?", "You append zeros to the signal before the FFT. Does the resolution improve?"), tr("No. Gli zeri infittiscono i punti calcolati sulla stessa curva, ma l'informazione viene solo dalla durata osservata.", "No. The zeros add more computed points on the same curve, but the information comes only from the observed duration.")),
            ),
        ),
        Lesson(
            "iq", tr("I e Q: la banda base", "I and Q: baseband"), tr("Perché le radio usano numeri complessi", "Why radios use complex numbers"), 14, Needs.PHONE,
            intuition = listOf(
                tr("Seguire 433 milioni di oscillazioni al secondo è inutile: l'informazione cambia molto più lentamente. La radio si mette a girare insieme alla portante, come chi osserva una giostra salendo su una giostra gemella. Da lì vede solo le differenze.", "Following 433 million oscillations per second is pointless: the information changes much more slowly. The radio starts turning together with the carrier, like someone watching a carousel from a twin carousel. From there it sees only the differences."),
                tr("Per descrivere quel che resta servono due numeri: quanto il segnale è in passo con l'oscillatore locale (I) e quanto è sfasato di un quarto di giro (Q). Insieme formano un numero complesso.", "Two numbers are needed to describe what remains: how much the signal is in step with the local oscillator (I) and how much it is a quarter turn out of step (Q). Together they form a complex number."),
            ),
            formulas = listOf(
                Formula("z(t) = I + jQ = A(t)·e^(jφ(t))", tr("Banda base complessa: modulo e angolo sono ampiezza e fase.", "Complex baseband: magnitude and angle are amplitude and phase.")),
                Formula("s(t) = Re[ z(t)·e^(j2πfc·t) ]", tr("Dalla banda base al segnale a radiofrequenza.", "From baseband to the radio-frequency signal.")),
                Formula("Δf = (1/2π)·dφ/dt", tr("La frequenza istantanea è la velocità di rotazione.", "The instantaneous frequency is the speed of rotation.")),
            ),
            visualHint = tr("Cambia lo scarto di frequenza e guarda il punto girare. Con scarto zero resta fermo: è una portante pura vista dalla giostra giusta.", "Change the frequency offset and watch the point turn. With zero offset it stays still: it is a pure carrier seen from the right carousel."),
            visual = { PhasorVisual() },
            experiment = listOf(
                tr("Metti Δf = 0 e muovi solo la fase: annota i valori di I e Q a 0°, 90° e 180°.", "Set Δf = 0 and move only the phase: note the values of I and Q at 0°, 90° and 180°."),
                tr("Metti Δf = 1 Hz e poi −1 Hz: confronta quale fra I e Q arriva prima.", "Set Δf = 1 Hz and then −1 Hz: compare which of I and Q arrives first."),
                tr("Nel laboratorio Dal bit all'onda, con BPSK, aggiungi un errore di frequenza e guarda la costellazione.", "In the From bit to wave lab, with BPSK, add a frequency error and look at the constellation."),
            ),
            labName = tr("Apri la costellazione", "Open the constellation"),
            openLab = {
                it.signals.link = it.signals.link.copy(modulation = app.radiolab.core.dsp.Modulation.BPSK, frequencyOffset = 0.02, esN0Db = 20.0)
                it.signals.view = LinkView.CONSTELLATION; it.signals.tool = SignalTool.LINK; it.go(Place.SIGNALS)
            },
            observations = listOf(
                tr("A 0° il punto è (A, 0), a 90° è (0, A), a 180° è (−A, 0).", "At 0° the point is (A, 0), at 90° it is (0, A), at 180° it is (−A, 0)."),
                tr("Con Δf positivo I raggiunge il massimo un quarto di ciclo prima di Q. Con Δf negativo succede il contrario: con il solo I le due situazioni sarebbero identiche.", "With positive Δf, I reaches its maximum a quarter of a cycle before Q. With negative Δf the opposite happens: with I alone the two situations would be identical."),
                tr("Un errore di frequenza trasforma i due punti in archi: la costellazione ruota di simbolo in simbolo.", "A frequency error turns the two points into arcs: the constellation rotates from symbol to symbol."),
            ),
            exercises = listOf(
                Exercise(tr("Un campione vale I = 3, Q = 4. Qual è l'ampiezza?", "A sample has I = 3, Q = 4. What is the amplitude?"), "√(3² + 4²) = 5.", 5.0),
                Exercise(tr("E qual è la sua fase in gradi?", "And what is its phase in degrees?"), tr("atan2(4, 3) = 53,1°.", "atan2(4, 3) = 53.1°."), kotlin.math.atan2(4.0, 3.0) * 180 / PI, tr("gradi", "degrees"), 0.01),
                Exercise(tr("Fra due campioni distanti 1 µs la fase avanza di 36°. Qual è lo scarto di frequenza in kHz?", "Between two samples 1 µs apart the phase advances by 36°. What is the frequency offset in kHz?"), tr("36° sono un decimo di giro in un microsecondo: 0,1 / 10⁻⁶ = 100 000 Hz, cioè 100 kHz.", "36° is a tenth of a turn in one microsecond: 0.1 / 10⁻⁶ = 100,000 Hz, that is 100 kHz."), 100.0, "kHz"),
            ),
        ),
    ),
)

internal val RECEIVER get() = Chapter(
    tr("Il ricevitore", "The receiver"),
    listOf(
        Lesson(
            "matched", tr("Il filtro adattato", "The matched filter"), tr("Usare tutta l'energia del simbolo", "Using all the energy of the symbol"), 14, Needs.PHONE,
            intuition = listOf(
                tr("Se guardi un solo istante, il rumore di quell'istante decide per te. Se fai la media su tutta la durata del simbolo, il segnale si somma sempre dalla stessa parte e il rumore si compensa in parte da solo.", "If you look at a single instant, the noise of that instant decides for you. If you average over the whole duration of the symbol, the signal always adds up on the same side and the noise partly cancels itself."),
                tr("Il filtro adattato è la versione ottimale di questa media: pesa ogni campione secondo la forma attesa dell'impulso. Uno statistico lo riconosce subito: è una correlazione con il modello, cioè la statistica sufficiente per decidere.", "The matched filter is the optimal version of this average: it weighs every sample according to the expected shape of the pulse. A statistician recognises it at once: it is a correlation with the model, that is, the sufficient statistic for the decision."),
            ),
            formulas = listOf(
                Formula("h[n] = p*[N − n]", tr("La risposta è l'impulso atteso, ribaltato nel tempo e coniugato.", "The response is the expected pulse, reversed in time and conjugated.")),
                Formula("y = Σ r[n]·p*[n]", tr("All'istante giusto l'uscita è la correlazione col modello.", "At the right instant the output is the correlation with the model.")),
                Formula("SNR max = Es / N0", tr("Con rumore bianco nessun filtro lineare può fare meglio: segue dalla disuguaglianza di Cauchy–Schwarz.", "With white noise no linear filter can do better: it follows from the Cauchy–Schwarz inequality.")),
            ),
            visualHint = tr("Spegni il filtro e conta gli errori, poi riaccendilo a parità di rumore.", "Turn off the filter and count the errors, then turn it back on at the same noise level."),
            visual = { MatchedVisual() },
            experiment = listOf(
                tr("Imposta Es/N0 = 6 dB. Con il filtro spento premi più volte Altro rumore e annota gli errori.", "Set Es/N0 = 6 dB. With the filter off press Different noise several times and note the errors."),
                tr("Riaccendi il filtro e ripeti con gli stessi semi.", "Turn the filter back on and repeat with the same seeds."),
                tr("Nel laboratorio Filtri prova passa-basso e passa-banda su tre toni immersi nel rumore.", "In the Filters lab try low-pass and band-pass on three tones buried in noise."),
            ),
            labName = tr("Apri il laboratorio Filtri", "Open the Filters lab"),
            openLab = { it.signals.tool = SignalTool.FILTERS; it.go(Place.SIGNALS) },
            observations = listOf(
                tr("Senza filtro circa un bit su tre o quattro è sbagliato, quasi come tirare a sorte.", "Without the filter about one bit in three or four is wrong, almost like tossing a coin."),
                tr("Con il filtro gli errori scompaiono quasi del tutto: con 32 campioni per simbolo il guadagno è di 15 dB.", "With the filter the errors almost completely disappear: with 32 samples per symbol the gain is 15 dB."),
                tr("L'uscita del filtro sale fino alla fine del simbolo: il momento migliore per decidere è quando tutta l'energia è arrivata.", "The filter output rises until the end of the symbol: the best moment to decide is when all the energy has arrived."),
            ),
            exercises = listOf(
                Exercise(tr("Con 32 campioni per simbolo, quanti dB guadagna il filtro adattato rispetto a un campione solo?", "With 32 samples per symbol, how many dB does the matched filter gain over a single sample?"), tr("La varianza della media di 32 campioni indipendenti è 32 volte più piccola: 10·log₁₀(32) = 15,1 dB.", "The variance of the mean of 32 independent samples is 32 times smaller: 10·log₁₀(32) = 15.1 dB."), 10 * log10(32.0), "dB"),
                Exercise(tr("Per quale impulso il filtro adattato coincide con una media mobile?", "For which pulse does the matched filter coincide with a moving average?"), tr("Per l'impulso rettangolare: tutti i campioni attesi sono uguali e quindi pesano uguale.", "For the rectangular pulse: all expected samples are equal and therefore weigh the same.")),
            ),
        ),
        Lesson(
            "sync", tr("Sincronismo e diagramma a occhio", "Timing and the eye diagram"), tr("Quando leggere il simbolo", "When to read the symbol"), 12, Needs.PHONE,
            intuition = listOf(
                tr("Il ricevitore non sa quando inizia un simbolo: i due orologi sono indipendenti. Se legge troppo presto o troppo tardi, dentro la misura finisce un pezzo del simbolo vicino.", "The receiver does not know when a symbol starts: the two clocks are independent. If it reads too early or too late, a piece of the neighbouring symbol ends up in the measurement."),
                tr("Sovrapponendo tanti simboli uno sull'altro si ottiene un occhio. Aperto: c'è margine. Chiuso: non c'è istante in cui leggere bene.", "Overlaying many symbols on one another gives an eye. Open: there is margin. Closed: there is no good instant to read."),
            ),
            formulas = listOf(
                Formula("τ̂ = argmax Σ |y(kT + τ)|²", tr("Si sceglie il ritardo che rende massima l'energia dei campioni.", "The delay that maximises the energy of the samples is chosen.")),
                Formula("y(τ) = a₀·(1−|τ|) + a₁·|τ|", tr("Con impulsi rettangolari, un errore τ mescola il simbolo vicino in proporzione.", "With rectangular pulses, an error τ mixes in the neighbouring symbol in proportion.")),
            ),
            visualHint = tr("Il sincronismo è spento e c'è un errore del 30 %. Guarda l'occhio, poi accendi il sincronismo.", "Timing recovery is off and there is a 30% error. Look at the eye, then turn timing recovery on."),
            visual = { SyncVisual() },
            experiment = listOf(
                tr("Muovi l'errore di tempo da −0,45 a 0,45 e guarda quando compaiono gli errori.", "Move the timing error from −0.45 to 0.45 and see when errors appear."),
                tr("Accendi il sincronismo e apri la vista Sincronismo: confronta il ritardo vero e quello scelto.", "Turn timing recovery on and open the Timing view: compare the true delay and the chosen one."),
                tr("Nel laboratorio usa una sequenza di soli 1 e osserva la metrica.", "In the lab use a sequence of all 1s and observe the metric."),
            ),
            labName = tr("Apri il diagramma a occhio", "Open the eye diagram"),
            openLab = {
                it.signals.link = it.signals.link.copy(modulation = app.radiolab.core.dsp.Modulation.BPSK, timingOffset = 0.3, symbolSync = false)
                it.signals.view = LinkView.EYE; it.signals.tool = SignalTool.LINK; it.go(Place.SIGNALS)
            },
            observations = listOf(
                tr("L'occhio si chiude al crescere dell'errore: attorno a mezzo simbolo i due livelli si annullano.", "The eye closes as the error grows: around half a symbol the two levels cancel out."),
                tr("La metrica ha un massimo netto proprio sul ritardo vero.", "The metric has a sharp maximum exactly at the true delay."),
                tr("Con soli 1 la metrica è quasi piatta: senza transizioni non c'è informazione sul tempo. Ecco perché i protocolli cominciano con un preambolo alternato.", "With only 1s the metric is almost flat: without transitions there is no timing information. This is why protocols start with an alternating preamble."),
            ),
            exercises = listOf(
                Exercise(tr("Con impulsi rettangolari e un errore del 25 %, quanto vale l'ampiezza letta se il simbolo vicino è opposto (ideale = 1)?", "With rectangular pulses and a 25% error, what amplitude is read if the neighbouring symbol is the opposite one (ideal = 1)?"), tr("1·0,75 − 1·0,25 = 0,5: metà del margine è perso.", "1·0.75 − 1·0.25 = 0.5: half of the margin is lost."), 0.5),
                Exercise(tr("Due orologi differiscono di 100 parti per milione. Dopo quanti simboli lo scarto arriva al 10 % di un simbolo?", "Two clocks differ by 100 parts per million. After how many symbols does the drift reach 10% of a symbol?"), tr("0,1 / 0,0001 = 1000 simboli. Pacchetti brevi possono sincronizzarsi solo all'inizio, quelli lunghi devono correggere strada facendo.", "0.1 / 0.0001 = 1000 symbols. Short packets can synchronise only at the start, long ones must correct along the way."), 1000.0, tr("simboli", "symbols")),
            ),
        ),
        Lesson(
            "ber", tr("Quanti errori: BER e SNR", "How many errors: BER and SNR"), tr("Teoria, simulazione e intervalli", "Theory, simulation and intervals"), 15, Needs.PHONE,
            intuition = listOf(
                tr("Con rumore gaussiano un errore è inevitabile: ogni tanto il rumore supera la distanza dalla soglia. La domanda utile è quanto spesso.", "With Gaussian noise errors are unavoidable: every now and then the noise exceeds the distance from the threshold. The useful question is how often."),
                tr("La curva è ripidissima: pochi dB in più e gli errori calano di mille volte. Per questo una radio sembra funzionare perfettamente e, qualche metro dopo, non funziona più.", "The curve is very steep: a few more dB and errors drop a thousandfold. This is why a radio seems to work perfectly and, a few metres further, does not work any more."),
            ),
            formulas = listOf(
                Formula("BPSK, QPSK:  Pb = Q(√(2·Eb/N0))", tr("Q(x) è la probabilità che una normale standard superi x.", "Q(x) is the probability that a standard normal exceeds x.")),
                Formula(tr("OOK coerente:  Pb = Q(√(Eb/N0))", "Coherent OOK:  Pb = Q(√(Eb/N0))"), tr("A parità di energia media servono 3 dB in più.", "At equal average energy it needs 3 dB more.")),
                Formula(tr("FSK non coerente:  Pb = ½·e^(−Eb/2N0)", "Non-coherent FSK:  Pb = ½·e^(−Eb/2N0)"), tr("Non serve conoscere la fase, e lo si paga.", "There is no need to know the phase, and that has a price.")),
                Formula("n ≈ 100 / Pb", tr("Bit da simulare per una stima entro il 10 % circa.", "Bits to simulate for an estimate within about 10%.")),
            ),
            visualHint = tr("Premi Simula: i punti sono il conteggio degli errori, le linee la teoria, le bande l'intervallo di confidenza al 95 %.", "Press Simulate: the points are the error counts, the lines the theory, the bands the 95% confidence interval."),
            visual = { BerVisual() },
            experiment = listOf(
                tr("Simula con 10⁴ bit per punto e guarda dove i punti diventano incerti.", "Simulate with 10⁴ bits per point and see where the points become uncertain."),
                tr("Ripeti con 10⁵ e confronta la larghezza delle bande.", "Repeat with 10⁵ and compare the width of the bands."),
                tr("Nel laboratorio salva l'esperimento in archivio, poi rifallo con lo stesso seme.", "In the lab save the experiment to the archive, then run it again with the same seed."),
            ),
            labName = tr("Apri il laboratorio BER", "Open the BER lab"),
            openLab = { it.signals.tool = SignalTool.BER; it.go(Place.SIGNALS) },
            observations = listOf(
                tr("I punti seguono la teoria finché gli errori contati sono almeno qualche decina.", "The points follow the theory as long as at least a few tens of errors are counted."),
                tr("Con dieci volte più bit la banda si restringe di √10, circa 3 volte.", "With ten times more bits the band shrinks by √10, about 3 times."),
                tr("Lo stesso seme dà esattamente gli stessi errori: l'esperimento è riproducibile.", "The same seed gives exactly the same errors: the experiment is reproducible."),
            ),
            exercises = listOf(
                Exercise(tr("Qual è la BER teorica della BPSK a Eb/N0 = 6 dB?", "What is the theoretical BER of BPSK at Eb/N0 = 6 dB?"), tr("6 dB = 3,98. Q(√7,96) = Q(2,82) ≈ 0,0024: circa un errore ogni 420 bit.", "6 dB = 3.98. Q(√7.96) = Q(2.82) ≈ 0.0024: about one error every 420 bits."), Normal.q(sqrt(2 * 10.0.pow(0.6))), "", 0.05),
                Exercise(tr("Quanti bit servono per stimare una BER di 10⁻⁵ con circa 100 errori?", "How many bits are needed to estimate a BER of 10⁻⁵ with about 100 errors?"), tr("100 / 10⁻⁵ = 10⁷ bit.", "100 / 10⁻⁵ = 10⁷ bits."), 1e7, tr("bit", "bits")),
                Exercise(tr("Hai osservato zero errori su 1000 bit. Che cosa puoi dire della BER, al 95 %?", "You observed zero errors in 1000 bits. What can you say about the BER, at 95%?"), tr("Regola del tre: con zero eventi il limite superiore è circa 3/n = 0,003. Zero errori non significa BER zero.", "Rule of three: with zero events the upper limit is about 3/n = 0.003. Zero errors does not mean zero BER."), 0.003, "", 0.25),
            ),
        ),
        Lesson(
            "detection", tr("C'è un segnale o no?", "Is there a signal or not?"), tr("Soglie, falsi allarmi, curve ROC", "Thresholds, false alarms, ROC curves"), 14, Needs.PHONE,
            intuition = listOf(
                tr("Prima di decodificare bisogna accorgersi che qualcuno sta trasmettendo. Una soglia bassa trova tutto, compresi segnali che non esistono. Una soglia alta tace anche quando non dovrebbe.", "Before decoding you must notice that someone is transmitting. A low threshold finds everything, including signals that do not exist. A high threshold stays silent even when it should not."),
                tr("È un test d'ipotesi: il falso allarme è l'errore di prima specie, la rivelazione è la potenza. Il cursore squelch di una radio è esattamente questa soglia.", "It is a hypothesis test: the false alarm is the type I error, detection is the power. The squelch knob of a radio is exactly this threshold."),
            ),
            formulas = listOf(
                Formula("H₀: x̄ ~ N(0, σ²/n)   H₁: x̄ ~ N(μ, σ²/n)", tr("Media di n campioni, senza e con il segnale.", "Mean of n samples, without and with the signal.")),
                Formula("η = (σ/√n)·Q⁻¹(α)", tr("Soglia che dà un falso allarme α.", "Threshold that gives a false alarm rate α.")),
                Formula("Pd = Q(Q⁻¹(α) − μ√n/σ)", tr("Potenza del test. Al variare di α disegna la curva ROC.", "Power of the test. As α varies it draws the ROC curve.")),
                Formula("AUC = Φ(d′/√2),  d′ = μ√n/σ", tr("Area sotto la curva: probabilità che un caso con segnale superi uno senza.", "Area under the curve: probability that a case with a signal exceeds one without.")),
            ),
            visualHint = tr("Sposta la soglia: il punto rosa scorre lungo la curva. Aumenta i campioni mediati: è la curva stessa a migliorare.", "Move the threshold: the pink point slides along the curve. Increase the averaged samples: the curve itself improves."),
            visual = { DetectionVisual() },
            experiment = listOf(
                tr("Scegli α = 0,01 nel laboratorio e leggi la probabilità di rivelazione.", "Choose α = 0.01 in the lab and read the detection probability."),
                tr("Porta i campioni mediati da 4 a 16 e ripeti.", "Raise the averaged samples from 4 to 16 and repeat."),
                tr("Cerca il minimo numero di campioni che dà Pd > 0,9 con α = 0,01 e μ = 0,5.", "Find the smallest number of samples that gives Pd > 0.9 with α = 0.01 and μ = 0.5."),
            ),
            labName = tr("Apri il laboratorio ROC", "Open the ROC lab"),
            openLab = { it.stats.tool = app.radiolab.ui.stats.StatsTool.DETECTION; it.go(Place.STATS) },
            observations = listOf(
                tr("Con α = 0,01, μ = σ = 1 e n = 4 la rivelazione si ferma attorno al 37 %.", "With α = 0.01, μ = σ = 1 and n = 4 detection stops at around 37%."),
                tr("Con n = 16 supera il 95 %: la separazione d′ è raddoppiata.", "With n = 16 it exceeds 95%: the separation d′ has doubled."),
                tr("Muovere la soglia sposta sulla curva, non la cambia: solo più energia o meno rumore la migliorano.", "Moving the threshold moves along the curve, it does not change it: only more energy or less noise improve it."),
            ),
            exercises = listOf(
                Exercise(tr("Con σ = 1 e n = 4, quale soglia dà un falso allarme dell'1 %?", "With σ = 1 and n = 4, which threshold gives a 1% false alarm rate?"), "η = Q⁻¹(0,01)·σ/√n = 2,326/2 = 1,163.", Normal.quantile(0.99) / 2, "", 0.01),
                Exercise(tr("Con μ = 0,5 e σ = 1, quanti campioni servono per α = 0,01 e Pd = 0,9?", "With μ = 0.5 and σ = 1, how many samples are needed for α = 0.01 and Pd = 0.9?"), tr("n = ((2,326 + 1,282)/0,5)² ≈ 52,1, quindi 53. È la stessa formula della numerosità campionaria.", "n = ((2.326 + 1.282)/0.5)² ≈ 52.1, hence 53. It is the same formula as for sample size."), 53.0, tr("campioni", "samples"), 0.021),
                Exercise(tr("Uno scanner fa un milione di decisioni al secondo con α = 0,01. È un problema?", "A scanner makes one million decisions per second with α = 0.01. Is that a problem?"), tr("Sì: produrrebbe 10 000 falsi allarmi al secondo. Con tante prove servono soglie molto più severe, come nelle correzioni per confronti multipli.", "Yes: it would produce 10,000 false alarms per second. With so many tests much stricter thresholds are needed, as in corrections for multiple comparisons.")),
            ),
        ),
    ),
)
