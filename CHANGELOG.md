# Changelog

Il testo di una sezione `## <versione>` o di `## Prossima versione

### Correzioni
- Jak and Daxter, Jak II e Jak 3 si chiudevano mezzo secondo dopo l'avvio: OpenGOAL esce se la CPU non ha AVX (un'estensione dei processori x86), un controllo che sul Thor (ARM64) fallisce sempre. Su Android ARM64 ora viene saltato, come già fanno le versioni Switch e Apple Silicon: lì il SIMD passa da sse2neon e il codice GOAL è compilato per ARM64
- OpenGOAL scrive tutto ciò che stampa all'avvio in log/gk-console.txt, che il rapporto crash include: niente più uscite senza spiegazione

### Novità
- Sly 2 e Sly 3: scelta del renderer (Automatico, Vulkan, OpenGL ES) nella pagina del gioco
- Sly: scelta del driver GPU per il Vulkan (driver di sistema o un Turnip importato in Bolt), condiviso con SafeHouse
- «Rapporto crash» per Sly: include l'output del gioco (renderer, driver, shader, errori)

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
