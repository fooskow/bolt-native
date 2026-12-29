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
| SafeHouse (Sly 2 e 3) | Vulkan o OpenGL ES | Solo con Vulkan |
| SafeHouse (Sly 1), TwinPocket, ico-pc | OpenGL ES | ❌ |

## Importare un driver

Driver GPU → **Importa driver (.zip o .so)**. Bolt accetta:

- i pacchetti **AdrenoTools** (`.zip` con `meta.json` e la libreria), ad esempio le release di StevenMXZ/Adreno-Tools-Drivers;
- una libreria **Turnip** singola (`.so`): Bolt le crea il `meta.json`.

Se hai già uno ZIP compatibile, selezionalo senza estrarlo. Se l’hai salvato con
[Driver Driver](https://github.com/chosen-man/driver-driver/blob/main/docs/start/it.md) in Download, apri `Driver Driver` e poi la cartella dello sviluppatore.

I driver finiscono nella memoria privata dell'app (`files/drivers/<id>/`), mai nella memoria condivisa:
`dlopen` rifiuta le librerie che altre app potrebbero modificare. Il contenuto dello zip viene appiattito
e i nomi validati, per bloccare i percorsi malevoli.

## Testare

**Test** carica il driver in un processo separato (`:probe`), crea un'istanza Vulkan e riporta
dispositivo, versione Vulkan e versione del driver. Se il driver crasha, crolla solo il processo di
test: l'app no. Dopo ogni test il processo termina, perché un driver caricato non si può scaricare.

## Scegliere

- Nella schermata **Driver GPU**, **Predefinito** imposta il driver che Bolt usa per i giochi Vulkan senza una scelta specifica.
- Per provarlo su un solo gioco, selezionalo nella pagina del gioco, sotto **Driver GPU**. Scegli **Sistema** per usare il driver del dispositivo oppure **Predefinito** per tornare alla scelta generale di Bolt.

## Ritorno automatico al driver buono

Prima di ogni avvio Bolt scrive un marcatore. Se il gioco gira per 20 secondi, il marcatore viene
rimosso e quel driver diventa "l'ultimo buono" per quel gioco. Se all'avvio successivo il marcatore è
ancora lì, l'avvio precedente è crollato: Bolt usa l'ultimo driver buono e te lo dice con un messaggio.
