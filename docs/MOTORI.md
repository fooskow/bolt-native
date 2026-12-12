# Motori e stato dei giochi

Aggiornato al 12 dicembre 2026. Tier: **A** pronto · **A−** quasi pronto · **B** problemi noti ·
**C** nessun motore nativo (ARMSX2). Il catalogo che l'app usa è `app/src/main/assets/catalog/games.json`.

## Cosa è verificato e cosa no

Onestà prima di tutto: questa è la mappa di cosa è stato **provato davvero** durante lo sviluppo e cosa
richiede ancora il Thor in mano.

| Pezzo | Verifica |
|---|---|
| Lettore dischi (ISO, BIN/CUE, CSO; conversione → ISO byte per byte) | test host `tests/host/run.sh` ✅ |
| CHD (libchdr) | compila contro l'API reale; manca un test con un `.chd` vero |
| Telemetria companion C ↔ Kotlin | stesso file letto dai due lati in test ✅ |
| Logica app (catalogo, motori, azioni OpenRAC, driver, governor) | 13 test JUnit ✅, incluso l'`actions.json` reale di OpenRAC |
| Codice Kotlin non-UI (Activity motore, companion, governor, installer...) | compila contro `android.jar` API 35 + glue SDL 3.4.18 ✅ |
| UI Compose, SetupWorker, DriverProbeService | compilati solo in CI (servono librerie AndroidX) |
| Hook OpenGOAL (telemetria Jak 1, ADPF) | compilano dentro la build ufficiale di OpenGOAL, sia ramo principale sia base Ottsel ✅ |
| Fix emitter ARM64 di OpenGOAL | **124/124 test ARM64 ufficiali** di OpenGOAL superati con le fix applicate (nessuna regressione) ✅ |
| Mod companion OpenRAC | compila contro l'SDK reale, manifest validato dal checker ufficiale ✅ |
| Build Android dei motori (`engines/*/build_android.sh`) | da far girare in CI; OpenGOAL Android è sperimentale |
| Comportamento sul Thor (fps, temperature, driver) | **da misurare sul dispositivo** |

## Jak and Daxter — OpenGOAL

| Gioco | Tier | Stato |
|---|---|---|
| Jak and Daxter | A | completo upstream; backend ARM64 nel ramo principale |
| Jak II | B | beta upstream; su ARM64 servono le fix del port Switch |
| Jak 3 | B | beta upstream |
| Jak X | C | decompilazione avviata in OpenGOAL (kernel e config `jakx`), non giocabile |

**Come lo costruisce Bolt** (`engines/opengoal/`):

1. Base: OpenGOAL al commit di Ottsel + la patch di Ottsel (renderer OpenGL ES 3, lavoro ARM64).
2. `apply_bolt_hooks.py`, un patcher ad ancore, idempotente e "tutto o niente", verificato sia sul ramo principale sia sull'albero di Ottsel:
   - **telemetria companion** in `update_discord_rpc`, che il gioco chiama a ogni frame con celle, orb, scout fly, morti e livello;
   - **hint ADPF** sul thread di render, misurati fino allo swap (l'attesa del vsync non conta come lavoro);
   - **due fix di correttezza ARM64 nel compilatore GOAL**, scoperte e documentate dal port Switch e presenti sia nel ramo principale sia nella base di Ottsel:
     1. un'istruzione reale codificata `0x00000000` veniva emessa come 0 byte, spostando di −4 tutti gli offset successivi della funzione;
     2. il costruttore di `std::variant` poteva costruire istruzioni ARM64 come x86.
3. SDL sostituita con quella condivisa di Bolt (3.4.18).
4. `android.cmake`: `gk` come libreria condivisa con `SDL_main`, estrattore come eseguibile PIE, renderer `OTTSEL_GLES`.
5. Il codice GOAL viene compilato **sul Thor** dall'estrattore (`--instruction-set arm64`), in coda solo sotto carica (circa 25 minuti stimati).

**Potenziamento di Jak II e Jak 3 — piano di lavoro** (dal port Switch, misurato su Tegra X1, molto più debole del Thor):

| Fix Switch | Cosa fa | Azione Bolt |
|---|---|---|
| FIX 74/74b/74c | texture compresse BCn, eye renderer, upload `glTexStorage2D` | portare con fallback RGBA se l'estensione BCn manca sul driver GLES |
| FIX 76–76e | prefetch delle aree, irrobustito | portare; serve la tabella delle zone per jak2 e jak3 |
| FIX 78 | `format 0` GOAL per frame o per particella = log con `fflush` per riga (fino a 130 ms a frame) | silenziare il log per frame: guadagno netto anche su Android |
| Regola | mai creare `std::thread` a runtime; pinning dei core neutro | rispettata: Bolt tiene il pinning spento di default |
| F73c | FSR 540→720 | valutare come opzione del profilo Eco |

**Blocchi noti da risolvere sul dispositivo**: cablaggio di input e SDL nel runtime di OpenGOAL su Android, percorsi `--proj-path` e `--config-path`, audio (cubeb → AAudio).

## Ratchet & Clank — OpenRAC

| Gioco | Tier | Stato |
|---|---|---|
| Ratchet & Clank | A | giocabile, build Android ufficiale |
| Going Commando | A | giocabile da tre dischi; parte asm compilata sul device al setup |
| Up Your Arsenal | B | decompilazione in corso; i passaggi Android esistono già in `actions.json` |
| Deadlocked | C | decompilazione in corso |
| Size Matters (PS2) | C | decompilazione avviata |
| Secret Agent Clank (PS2) | C | nei piani di OpenRAC |

Bolt usa lo script ufficiale `tools/build_android.py --no-apk` e legge i passaggi di setup e avvio dal
`launcher/actions.json` di OpenRAC, quindi segue upstream senza copiarlo. Aggiunge la **mod companion**
(`engines/openrac/mods/bolt-companion`), che legge bulloni, bulloni d'oro e pianeta attraverso l'API
ufficiale delle mod. Il renderer Vulkan di OpenRAC usa il driver Turnip scelto in Bolt.

## Sly Cooper — SafeHouse

| Gioco | Tier | Stato |
|---|---|---|
| Sly 1 | A− | beta; gira già su Switch (AArch64) |
| Sly 2 | A− | giocabile fino alla fine su PC e Switch |
| Sly 3 | C | previsto da SafeHouse |

Da fare: fissare in `engines/engines.lock.json` l'URL del repository di SafeHouse e scrivere
`engines/safehouse/build_android.sh` partendo dal target Switch. Il companion (bottiglie indizio) richiede
la mappatura della memoria.

## Scelti per te

Crash Twinsanity (A, TwinPocket); ICO (A, ico-pc); Shadow of the Colossus e God Hand (C: i port Android
esistono, ma vanno integrati come motori esterni); Kingdom Hearts 1 e 2, Crash Nitro Kart, Crash Tag Team
Racing, Ape Escape 2 e 3, Klonoa 2, Rayman 3 (C, ARMSX2).

## Checklist sul Thor (per ogni motore, prima di promuovere un tier)

1. Setup completo da disco reale; log senza errori.
2. 30 minuti di gioco: fps medi e 1% low, temperatura della batteria (companion), nessun avvio delle ventole.
3. Driver: sistema contro Turnip; test di crash-fallback (driver rotto → avvio successivo con quello buono).
4. Companion: i valori cambiano raccogliendo oggetti.
5. Uscita e rientro, salvataggi, aggiornamento dell'APK sopra la versione precedente senza perdere dati.
