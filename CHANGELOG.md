# Changelog

Il testo di una sezione `## <versione>` o di `## Prossima versione

### Correzioni
- Jak and Daxter: il porting si fermava con "codice 109" perché l'estrattore di Jak 1 non accettava l'opzione per compilare il GOAL in ARM64; ora la accetta e compila direttamente per il Thor
- Sly 2 e Sly 3 ora vengono riconosciuti nella cartella dei dischi: Sly 2 da USA, Europa (v1.00 e v2.01), Giappone e Corea; Sly 3 dal disco USA
- Sly 3 europeo: Bolt lo riconosce e dice chiaramente che SafeHouse per ora installa solo il disco USA, invece di ignorarlo in silenzio

### Novità
- «Spegni schermi», come in Peanuts Native: entrambi gli schermi del Thor diventano neri mentre il porting continua; doppio tocco o un tasto per riaccenderli, e si riaccendono da soli a fine porting (anche dalla libreria)
- Il porting continua anche spegnendo il Thor col tasto di accensione: Bolt tiene sveglia la CPU fino alla fine, anche per le installazioni di Sly con SafeHouse, e può chiedere di non essere sospeso dall'ottimizzazione batteria
- «Rapporto crash» nella pagina del gioco: come si è chiuso il gioco secondo Android (crash nativo con backtrace, memoria, blocco), il log del motore e il logcat di Bolt in un testo copiato negli appunti e pronto da inviare

## Prossima versione

### Novità
- Porting che non restava più "in coda" all'infinito: ogni gioco ha la sua coda, l'installazione non aspetta più il caricatore se non lo chiedi, e la pagina dice perché un porting aspetta, con «Avvia subito» e le ultime righe del motore in tempo reale
- Opzioni del gioco (frame rate, profilo) dinamiche: valgono a ogni avvio, anche dopo il porting, scritte nelle impostazioni di ogni motore
- Cartella dei dischi: scegli la cartella con i dump e nella griglia compaiono solo i giochi presenti che Bolt può portare, tutti insieme e senza schede (come in Peanuts Native)
- Copertine dei giochi nella libreria e nella pagina del gioco
- Collegamenti ai singoli giochi: "Crea collegamento" li mette sulla home o nel frontend con la copertina, e il link boltnative://play/<gioco> li avvia da Cocoon, ES-DE e simili
- Jak II e Jak 3 su un secondo motore OpenGOAL (port Switch + OpenGL ES), sperimentali
- Barra di avanzamento del porting: passo in corso e percentuale totale, anche nella libreria
- Sly: l'installazione con SafeHouse ora gira dietro Bolt, che torna sulla pagina del gioco e mostra fase e percentuale
- Sly Cooper 1, 2 e 3 integrati in Bolt con SafeHouse: importi il disco, Bolt lo installa e lo avvia, tutto dentro l'app (Sly 3 è ancora incompleto lato SafeHouse)
- Crash Twinsanity integrato con TwinPocket, il port nativo Android ARM64
- Schede oneste per ogni gioco: cosa è giocabile oggi, cosa è sperimentale e cosa arriverà
- Tolti dalla libreria i giochi che potevano girare solo in emulazione: Bolt contiene solo port nativi
- Build molto più veloci: motori compilati in parallelo e ricompilati solo quando cambiano

### Motori
- Ratchet & Clank: download dei componenti più robusto (mirror e cache), niente più build saltate per errori 429
- Jak and Daxter: il motore OpenGOAL ora usa un contesto OpenGL ES 3.2 nativo di Android invece del percorso iOS/Metal di Ottsel
- Jak and Daxter: shader convertiti in GLSL ES e verificati durante la build
- Jak and Daxter 1: prima build Android completa (runtime ARM64 di Ottsel). Jak II e Jak 3 arrivano con il lavoro ARM64 del port Switch

## 0.1.8

### Novità
- Prima versione di Bolt Native: libreria in stile PS2 con Jak and Daxter, Ratchet & Clank, Sly Cooper e i giochi consigliati
- Importazione dischi ISO, BIN/CUE, CSO e CHD con riconoscimento automatico del gioco
- Gestione driver GPU (Turnip / AdrenoTools) con test isolato e ritorno automatico al driver funzionante
- Governor termico con soglia di comfort in °C, profili Eco / Bilanciato / Prestazioni
- Companion sul secondo schermo del Thor: celle, orb e scout fly (Jak), bulloni e bulloni d'oro (Ratchet)
- Aggiornamenti dall'app: controllo all'avvio, changelog, download verificato e installazione
