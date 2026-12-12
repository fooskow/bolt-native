# Changelog

Il testo di una sezione `## <versione>` o di `## Prossima versione` diventa il changelog mostrato
nell'app quando esce l'aggiornamento. Se la sezione è vuota, il changelog si genera dai messaggi di
commit (scripts/release_notes.py). Dopo una release, svuota "Prossima versione".

## Prossima versione

### Motori
- Ratchet & Clank: download dei componenti più robusto (mirror e cache), niente più build saltate per errori 429
- Jak and Daxter: il motore OpenGOAL ora usa un contesto OpenGL ES 3.2 nativo di Android invece del percorso iOS/Metal di Ottsel
- Jak and Daxter: shader convertiti in GLSL ES e verificati durante la build

## 0.1.8

### Novità
- Prima versione di Bolt Native: libreria in stile PS2 con Jak and Daxter, Ratchet & Clank, Sly Cooper e i giochi consigliati
- Importazione dischi ISO, BIN/CUE, CSO e CHD con riconoscimento automatico del gioco
- Gestione driver GPU (Turnip / AdrenoTools) con test isolato e ritorno automatico al driver funzionante
- Governor termico con soglia di comfort in °C, profili Eco / Bilanciato / Prestazioni
- Companion sul secondo schermo del Thor: celle, orb e scout fly (Jak), bulloni e bulloni d'oro (Ratchet)
- Aggiornamenti dall'app: controllo all'avvio, changelog, download verificato e installazione
