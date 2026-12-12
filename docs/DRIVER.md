# Driver GPU

## Cosa sono e quando servono

Un driver GPU è il "traduttore" tra il gioco e la scheda grafica. Il Thor ha una GPU Adreno 740 e un
driver Qualcomm di sistema. **Turnip** è un driver open source alternativo (Mesa) che spesso va meglio
con i giochi portati da PC.

Su Android un'app non può cambiare il driver di sistema, ma con **libadrenotools** può caricarne una
copia privata per i propri giochi, senza root. Bolt fa esattamente questo, come gli emulatori e OpenRAC.

Attenzione: i driver esterni agiscono solo sul **Vulkan**.

| Motore | Renderer | Driver esterno |
|---|---|---|
| OpenRAC (Ratchet) | Vulkan (grafica Enhanced) o GLES | ✅ |
| OpenGOAL (Jak) | OpenGL ES | ❌, driver di sistema |
| SafeHouse, TwinPocket, ico-pc | OpenGL ES | ❌ |

## Importare un driver

Driver GPU → **Importa driver**. Bolt accetta:

- i pacchetti **AdrenoTools** (`.zip` con `meta.json` e la libreria), ad esempio le release di StevenMXZ/Adreno-Tools-Drivers;
- una libreria **Turnip** singola (`.so`): Bolt le crea il `meta.json`.

I driver finiscono nella memoria privata dell'app (`files/drivers/<id>/`), mai nella memoria condivisa:
`dlopen` rifiuta le librerie che altre app potrebbero modificare. Il contenuto dello zip viene appiattito
e i nomi validati, per bloccare i percorsi malevoli.

## Testare

**Test** carica il driver in un processo separato (`:probe`), crea un'istanza Vulkan e riporta
dispositivo, versione Vulkan e versione del driver. Se il driver crasha, crolla solo il processo di
test: l'app no. Dopo ogni test il processo termina, perché un driver caricato non si può scaricare.

## Scegliere

- **Predefinito**: il driver usato da tutti i giochi Vulkan.
- **Per gioco**: nella pagina del gioco, Predefinito / Sistema / uno dei driver importati.

## Ritorno automatico al driver buono

Prima di ogni avvio Bolt scrive un marcatore. Se il gioco gira per 20 secondi, il marcatore viene
rimosso e quel driver diventa "l'ultimo buono" per quel gioco. Se all'avvio successivo il marcatore è
ancora lì, l'avvio precedente è crollato: Bolt usa l'ultimo driver buono e te lo dice con un messaggio.
