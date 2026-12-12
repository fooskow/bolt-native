# Batteria, temperatura, prestazioni

Obiettivo sul Thor: **niente ventole, mani fresche, batteria lunga**, a fps stabili.

## I meccanismi

| Meccanismo | Dove | Effetto |
|---|---|---|
| Hint ADPF (Performance Hint) | `perf/runtime.cpp`, hook nei motori | Android impara quanto lavora davvero il gioco a ogni frame e sceglie le frequenze più basse che bastano. È la leva più grossa su batteria e calore. OpenRAC usa già il suo ADPF; per OpenGOAL lo aggiunge Bolt. |
| Governor termico | `perf/ThermalPolicy.kt`, `ThermalGovernor.kt` | ogni 2 s legge headroom termico, stato di sistema e temperatura della batteria; con l'isteresi abbassa prima la risoluzione (85%, 75%, 50%) e poi gli fps (30). Interviene **prima** del throttling di sistema, che è quello che causa gli scatti. |
| Soglia di comfort | Impostazioni (45–70°C, default 55) | sopra la soglia: livello 1; sopra soglia+6: livello 2. Scende solo dopo 6 campioni calmi e almeno 2°C sotto la soglia. |
| Refresh rate | `EngineActivity.matchRefreshRate` | lo schermo va al multiplo più basso degli fps: un pannello a 120 Hz lasciato a 120 Hz con un gioco a 60 fps consuma per niente. |
| Sustained performance mode | Eco e Bilanciato | frequenze stabili invece di picchi e crolli. |
| Build solo in carica | WorkManager | compilazione GOAL e probe di luce partono solo con il Thor collegato. |
| Pinning dei core | disattivato | sul port Switch è risultato neutro; ADPF e scheduler di Android fanno meglio. |

## I profili

| Profilo | Fps | Quando reagisce il governor |
|---|---|---|
| **Eco** | massimo 30 | da subito |
| **Bilanciato** | quelli scelti (30/60) | da "tiepido" |
| **Prestazioni** | quelli scelti | un livello dopo, mai oltre "critico" |

## Cosa misurare sul Thor

Fps medi e 1% low, temperatura della batteria dopo 30 minuti (la vedi sul companion), stato delle
ventole, percentuale di batteria consumata in un'ora. Vanno annotati nel catalogo prima di promuovere
un gioco di tier.
