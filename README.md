# Buds Control

App Android (Kotlin + Jetpack Compose, Material 3 con colori dinamici in stile Google Pixel) per controllare
cuffie **OnePlus / OPPO / realme** come fa HeyMelody. Pensata per le **OnePlus Nord Buds 3**.

## Come aprirla

1. Apri la cartella in **Android Studio** (Ladybug o più recente). Al primo sync scarica Gradle 8.9 e le dipendenze.
2. Collega il telefono (o usa un emulatore per la sola modalità demo) ed esegui `app`.
3. Abbina prima le cuffie dalle impostazioni Bluetooth del telefono, poi scegline una nell'app.
4. Senza cuffie a portata, "Prova la modalità demo" mostra l'interfaccia con dati finti.

Se AGP/Kotlin/Compose BOM nei file Gradle risultano vecchi, Android Studio propone l'aggiornamento.

## Cosa fa

- Connessione RFCOMM (Bluetooth Classic) al servizio vendor `0000079A-D102-11E1-9B23-00025B00A5A5`
- Batteria sinistro / destro / case, con ricarica e stato di indossamento
- Controllo del rumore: Off / Riduzione / Trasparenza
- Equalizzatore (preset integrati), interruttori (pausa automatica, modalità gioco, doppia connessione)
  mostrati solo se le cuffie rispondono a quell'id
- "Trova le cuffie", firmware e ID prodotto
- **Log del protocollo** con pulsante Copia: ogni frame TX/RX in esadecimale

## Struttura

```
protocol/     Codifica/decodifica frame, parser, tabelle ANC. Kotlin puro, senza Android.
bluetooth/    RfcommLink: socket RFCOMM con ordine di connessione e watchdog.
controller/   BudsController (interfaccia) + OppoBudsController (reale) + FakeBudsController (demo).
ui/           Compose: tema Pixel, componenti, schermata principale, log.
```

L'interfaccia parla solo con `BudsController`, quindi il livello Bluetooth è sostituibile.

## Cosa è verificato e cosa no

Il protocollo segue `OPPO-PROTOCOL.md` del progetto open source QuickBuds
(https://github.com/spizganed/QuickBuds), che è stato studiato su altri modelli.

**Verificato qui:**
- `protocol/` è stato compilato ed eseguito contro gli esempi e le catture del documento
  (frame, LEB128, frame spezzati, batteria, indossamento, ANC, bitmap): tutti passano.
  Gli stessi controlli sono in `app/src/test/.../ProtocolTest.kt`.
- `bluetooth/` e `controller/` compilano contro `android.jar` (API 33).

**NON verificato:**
- Il modulo `ui/` e il build completo con Gradle non sono stati compilati in questo ambiente (niente Android SDK).
  Possono servire piccoli ritocchi alle versioni delle librerie o agli import.
- Nessun test su cuffie reali. Le **Nord Buds 3 non compaiono** tra i modelli confermati da QuickBuds:
  il protocollo è condiviso con la famiglia, ma ID funzioni, bit ANC e id dei preset EQ possono cambiare.
  - L'ANC usa la tabella della Buds 4 (Off `01 01 01`, ANC `01 01 02`, Trasparenza `01 01 04`).
  - I nomi dei preset EQ (0 Bilanciato, 1 Voci, 2 Bassi) sono ipotesi dalle Buds 4 / Nord Buds 2r.
  - Alcune Nord Buds rispondono male se la lista di id richiesti è lunga: qui è volutamente corta.

## Primo test sulle Nord Buds 3

1. Connetti, poi apri **Log del protocollo** e premi **Copia**.
2. Cambia modalità ANC dall'app e anche dai tocchi sulle cuffie; scegli un preset EQ; attiva la modalità gioco.
3. Le righe `RX` senza nome sono i frame da decodificare: incollale e le analizziamo (è anche il modo per
   correggere i bit ANC e i preset se qualcosa non corrisponde).

Se l'app non connette: il log mostra quale UUID/canale è stato provato. Chiudi HeyMelody o altre app che
usano le cuffie: un solo programma alla volta può tenere aperto il canale.

## Limiti attuali

- La connessione vive nell'app: se il sistema la chiude in background il link cade (un servizio in primo piano è il passo successivo).
- Niente gesti, Golden Sound, dual-device manager, codec picker: il documento li descrive, ma la priorità è confermare la base.
- Testi dell'interfaccia in italiano, scritti direttamente nei composable.
- Font: `FontFamily.Default` (Google Sans sui Pixel). Per Google Sans Flex / Roboto Flex aggiungi il font in `res/font`.
