# Changelog

Il testo di una sezione `## <versione>` o di `## Prossima versione` diventa il changelog mostrato
nell'app quando esce l'aggiornamento. Se la sezione è vuota, il changelog si genera dai messaggi di
commit (scripts/release_notes.py). Dopo una release, svuota "Prossima versione".

## Prossima versione

### Novità
- Sly 3: Honour Among Thieves europeo (SCES-53409) ora si installa e si gioca, con le lingue del disco europeo (italiano compreso). SafeHouse conosceva solo il disco USA: Bolt aggiunge la mappa degli indirizzi dell'eseguibile USA in quello PAL (codice, tabelle, chiavi dei file, mondi), verificata su tutte le tabelle che il port legge (classi, parti, BIF, chiavi di mondi e filmati, tabelle di salto), il comando di script in più dei mondi europei (0x78) e la lista lingue del disco europeo. Se il disco era già nella cartella, riapri la libreria: ora compare tra i giochi

### Correzioni
- Il changelog mostrato dall'app all'aggiornamento ripeteva le note di vecchie versioni: ora mostra quelle della versione nuova

## Fino alla 0.1.20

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
