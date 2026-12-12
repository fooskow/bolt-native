# Companion sul secondo schermo

Sul Thor lo schermo inferiore è un display di presentazione: mentre giochi, Bolt ci mostra i
collezionabili in tempo reale e lo stato termico.

## Come arrivano i dati

```
motore (processo :game)                      companion (stesso processo)
  hook Bolt / mod OpenRAC                      CompanionPresentation
  bolt::shim::telemetry_*  ──►  files/companion/<gioco>.bin  ──►  Telemetry.read() 4 volte al secondo
```

- **Formato**: blocco fisso di 904 byte (`include/bolt/telemetry.h`), little-endian, al massimo 24 contatori `{chiave, valore, totale}` più zona e stato.
- **Coerenza**: seqlock. Lo scrittore rende la sequenza dispari mentre scrive, il lettore scarta le letture a metà. Nessun lock condiviso tra C e Kotlin.
- **Costo**: lo scrittore si limita da solo a ~10 Hz; il lettore usa un `MappedByteBuffer`. Trascurabile.
- **Fuori da Bolt**: lo shim (`engine_shim.h`) trova `libboltcore.so` con `dlopen(RTLD_NOLOAD)`. Se non c'è, ogni chiamata è un no-op: i motori patchati funzionano identici altrove.

## Chiavi per gioco

| Gioco | Sorgente | Chiavi |
|---|---|---|
| Jak 1 | `update_discord_rpc` (chiamata a ogni frame dal gioco) | `power_cells` (/101), `precursor_orbs` (/2000), `scout_flies` (/112), `deaths` |
| Ratchet 1 | mod `bolt-companion`: `api->bolts(0)`, hook `rac1.gold_bolt.count_collected` | `bolts`, `gold_bolts` (/40) |
| Ratchet 2–3 | mod `bolt-companion` | `bolts` |
| Jak 2–3 | da aggiungere (`kmachine_extras`) | come Jak 1 |
| Sly 1–2 | da aggiungere (mappatura memoria) | `clue_bottles`, `coins` |

Aggiungere un gioco significa scrivere un hook che chiama `telemetry_set(chiave, valore, totale)` e una
riga in `CompanionLayouts.kt`.
