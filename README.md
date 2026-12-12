# Bolt Native

**I giochi PS2 che ami, nativi su AYN Thor.** Un'app sola, in stile menu PS2: scegli il disco, Bolt lo
riconosce, installa il motore giusto e lo fa girare come un'app Android vera, non emulata, con il
companion sul secondo schermo.

Ispirato a [Peanuts Native](https://github.com/igawa6/peanuts-native) (Switch → Android), ma per la
PlayStation 2. Il nome viene dai bulloni di Ratchet & Clank.

> Nessun gioco incluso. Livelli, texture, audio e codice di gioco arrivano dai **tuoi** dischi.

## Come funziona

La PS2 non si "riscrive" come la Switch (CPU MIPS, VU, GS: un'architettura aliena), quindi Bolt non è un
ricompilatore generico. È un **hub a motori**: per ogni saga usa il miglior port nativo esistente,
lo compila per ARM64, lo ottimizza per il Thor e lo avvolge in un'unica app.

| Saga | Motore | Tipo |
|---|---|---|
| Jak and Daxter | [OpenGOAL](https://github.com/open-goal/jak-project) (+ renderer GLES di [Ottsel](https://github.com/chrissotraidis/ottsel), fix ARM64 dal [port Switch](https://github.com/fildicio/jak-project-switch)) | decompilazione |
| Ratchet & Clank | [OpenRAC](https://github.com/OpenRAC/OpenRAC) | decompilazione, build Android ufficiale |
| Sly Cooper | SafeHouse | decompilazione (in attesa di pin del repo) |
| Crash Twinsanity | [TwinPocket](https://github.com/GU12LHERME/TwinPocket) | decompilazione |
| Tutto il resto | ARMSX2 (app esterna) con profilo per gioco | emulazione |

Lo stato di ogni gioco, e cosa fa Bolt per migliorare i port deboli, è in [docs/MOTORI.md](docs/MOTORI.md).

## Cosa aggiunge Bolt

- **Importazione dischi**: `.iso`, `.bin/.cue`, `.cso`, `.chd`. Riconoscimento dal seriale (SYSTEM.CNF) e dal CRC dell'eseguibile, conversione in ISO quando un motore la richiede.
- **Driver GPU**: import di pacchetti AdrenoTools o `.so` Turnip, test in un processo usa e getta, driver per gioco, **ritorno automatico all'ultimo driver funzionante** se un avvio crasha. → [docs/DRIVER.md](docs/DRIVER.md)
- **Batteria e temperatura**: governor termico con isteresi (headroom Android + soglia in °C che scegli tu), hint ADPF, refresh rate allineato agli fps, installazioni pesanti solo in carica. → [docs/PRESTAZIONI.md](docs/PRESTAZIONI.md)
- **Companion sul secondo schermo**: celle energetiche, orb, scout fly (Jak), bulloni e bulloni d'oro (Ratchet), stato termico. → [docs/COMPANION.md](docs/COMPANION.md)
- **Stile PS2**: torri di cristallo, nebbia blu, icone a cubo, atmosfera sonora generata in tempo reale. Tutto originale, nessun asset Sony.

## Build

Serve GitHub Actions (consigliato) oppure Linux con Android SDK, NDK r27, JDK 17, Rust, Node/Corepack, Ninja.

```sh
python3 scripts/fetch_engines.py      # sorgenti dei motori ai commit fissati
scripts/build_engines.sh              # motori per Android -> engines-out/
./gradlew :app:assembleRelease        # APK
```

Su GitHub: push su `main` → tab **Actions** → artifact `bolt-native-apk`. Il riepilogo del job dice quali
motori sono entrati nell'APK. Per installare gli aggiornamenti sopra la versione vecchia senza perdere
dati, aggiungi una chiave di firma nei secrets (`BOLT_KEYSTORE_B64`, `BOLT_KEYSTORE_PASSWORD`,
`BOLT_KEY_ALIAS`, `BOLT_KEY_PASSWORD`).

Test locali:

```sh
tests/host/run.sh                     # lettore dischi + telemetria (C/C++)
./gradlew :app:testDebugUnitTest      # logica Kotlin
```

## Struttura

```
app/src/main/cpp/        libboltcore: dischi, driver, ADPF, telemetria (C/C++)
app/src/main/java/       app Kotlin/Compose: libreria, installazione, lancio, companion
app/src/main/assets/catalog/  games.json (catalogo) ed engines.json (motori)
engines/                 pin, patch e script di build per ogni motore
scripts/                 fetch e build dei motori
tests/host/              test nativi su PC
docs/                    architettura, motori, driver, prestazioni, companion
```

## Licenza

GPL-3.0-or-later (vedi [LICENSE](LICENSE)). I file sotto `app/src/main/cpp/include/bolt/` e la mod
`engines/openrac/mods/bolt-companion` sono MIT, così motori con licenze diverse possono includerli.
Ogni motore mantiene la propria licenza: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

Progetto amatoriale non affiliato a Sony, Naughty Dog, Insomniac, Sucker Punch o AYN.
