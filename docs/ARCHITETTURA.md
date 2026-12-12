# Architettura

```
┌──────────────── processo principale (launcher) ────────────────┐
│ Compose UI stile PS2 ─ Library (library.json) ─ DriverManager   │
│ DiscImporter ──► libboltcore: identify / convertToIso           │
│ SetupWorker (WorkManager, foreground, solo in carica se pesante)│
│   └─ EngineInstaller ─ ProcessRunner (lib:*.so come programmi)  │
│ LaunchPlanner ─ CrashGuard ──► Intent                           │
└────────────────────────────────┬────────────────────────────────┘
                                 ▼
┌──────────────── processo :game (uno per volta) ─────────────────┐
│ EngineActivity (SDLActivity, SDL 3.4.18 condivisa)               │
│  carica: c++_shared → SDL3 → boltcore → motore (SDL_main)        │
│  ThermalGovernor ─► bolt_runtime_publish_policy ─► motore (ADPF) │
│  CompanionPresentation ◄── files/companion/<gioco>.bin ◄── hook  │
└──────────────────────────────────────────────────────────────────┘
┌──────── processo :probe (usa e getta) ────────┐
│ DriverProbeService ─ libadrenotools ─ Vulkan  │
└───────────────────────────────────────────────┘
```

## Decisioni principali

1. **Hub a motori, non un ricompilatore generico.** Per i giochi richiesti esistono decompilazioni mature (OpenGOAL, OpenRAC, SafeHouse). Danno prestazioni e consumi migliori di qualunque ricompilazione generica PS2. Il catalogo collega i seriali dei dischi ai motori (`games.json`, `engines.json`).
2. **Contratto di avvio unico**: libreria + argomenti + ambiente, lo stesso del `GameActivity` di OpenRAC. Ogni motore è un'app SDL, quindi una sola Activity li ospita tutti.
3. **Una sola SDL (3.4.18) condivisa**: glue Java e `libSDL3.so` devono coincidere. La 3.4 serve a OpenGOAL, e la compatibilità binaria di SDL3 fa girare le librerie OpenRAC compilate sulla 3.2.
4. **Un motore per processo**: SDL e i motori hanno stato globale, e un driver caricato non si scarica. Per questo `:game` è separato e `singleTask`.
5. **Segui upstream, non copiarlo**: i passaggi di OpenRAC si leggono dal suo `actions.json`; le modifiche a OpenGOAL sono un patcher ad ancore idempotente, verificato su due basi diverse.
6. **Shim senza dipendenze di link**: i motori chiamano Bolt con `dlopen(RTLD_NOLOAD)` + `dlsym`. Fuori da Bolt le chiamate sono no-op, e i CMake dei motori restano intatti.
7. **Nessun dato di gioco nell'APK**: tutto viene dal disco dell'utente, e il codice dei motori è open source.
