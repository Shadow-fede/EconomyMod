# EconomyMod (Fabric, Minecraft 26.3)

Mod **solo lato server** (i client vanilla possono collegarsi senza installarla) che gestisce l'economia del server:
negozi dei giocatori, negozi globali gestiti dagli admin, casa d'aste e scambi tra giocatori, tutto con GUI. GUI, messaggi e comandi sono in inglese.

**Requisiti** (cartella `mods/`): Fabric Loader ≥ 0.20.1, Fabric API, **Savs Common Economy** (fornisce la valuta tramite la
Common Economy API di Patbox). Consigliato **LuckPerms** per permessi e limiti.

Compilazione: `./gradlew build` → `build/libs/economymod-1.0.0.jar`.
Il driver SQLite è incluso nel jar; la Common Economy API e la fabric-permissions-api **non** lo sono (le forniscono Savs e LuckPerms).

## Comandi

| Comando | Descrizione |
|---|---|
| `/market` | hub: saldo, negozi, negozio del server, aste, Collection box |
| `/shops [player]` | sfoglia i negozi dei giocatori (o quelli di un giocatore) |
| `/playershop` (alias `/pshop`) | i tuoi negozi (My shops) |
| `/playershop create <name>` · `manage [name]` · `delete <name>` · `open <player>` | gestione dei negozi |
| `/servershop` | negozi del server |
| `/servershop open <id>` · `create <id> [name]` · `edit <id>` · `delete <id>` | gestione dei negozi del server (admin) |
| `/servershop add <id> <amount> <buy> <sell>` | aggiunge l'oggetto in mano (`-` o `0` disattiva acquisto/vendita) |
| `/ah` (alias `/auction`) | casa d'aste |
| `/ah sell` · `/ah sell <price> <duration> [quantity]` | crea un'asta (GUI, oppure rapida con l'oggetto in mano; durate `30m`, `2h`, `1d12h`) |
| `/ah view <id>` · `bid <id> <amount>` · `mine` · `cancel <id>` | dettagli, offerta, le tue aste, annullamento |
| `/trade [player]` · `accept [player]` · `deny [player]` · `cancel` | scambio diretto di oggetti e denaro tra due giocatori |
| `/collect` | Collection box: oggetti da ritirare |
| `/economymod reload` · `log [player]` · `check` | ricarica config, registro transazioni, diagnostica (valuta, oggetti, database) |

`/shop`, `/sell` e `/worth` restano a Savs Common Economy, che li usa per i suoi negozi a baule.

## Sezioni

### Negozi dei giocatori
- `/playershop` → i tuoi negozi: crea (nome in chat), gestisci, elimina (Shift + clic destro).
- **Gestione** (`/playershop manage [name]`): clicca un oggetto del tuo inventario → editor con quantità per lotto e prezzo →
  l'offerta viene creata **con scorta 0**. Le scorte si inseriscono **dopo**: clic sinistro sull'offerta = rifornisci
  con gli oggetti identici che hai nell'inventario.
  Sulle offerte: clic sinistro = rifornisci, clic destro = ritira una pila, Shift + sinistro = modifica, Q = sposta, Shift + destro = rimuovi.
  Pulsanti per rinominare (Rename), cambiare icona (Change icon, poi clic su un oggetto dell'inventario), vedere la vetrina, eliminare.
- **Acquisto** (`/shops [player]`): clic sinistro = 1 lotto, Shift + sinistro = circa una pila, clic destro = quantità scritta in chat.
  Il ricavato va subito al proprietario, anche se è offline. Gli oggetti che non entrano nell'inventario vanno nella Collection box.
- Gli oggetti sono confrontati con tutti i componenti (incantesimi, nome, durabilità...): si vende esattamente ciò che si vede.

### Negozi globali (admin)
- `/servershop` → categorie; clic per aprirle. Clic sinistro = compra, Shift + sinistro = compra una pila,
  clic destro = vendi un lotto, Shift + destro = vendi tutto. Scorte infinite.
- Admin: pulsante **Edit mode** (o `/servershop edit <id>`): clic su un oggetto dell'inventario → editor con
  quantità, prezzo di acquisto e di vendita (0 = disattivato). Sugli oggetti: clic = modifica, Q / Shift + sinistro = sposta,
  Shift + destro = rimuovi. Rinomina, icona ed eliminazione dalla barra in basso.

### Aste
- `/ah` → Auction house (filtri: tutte / mie / mie offerte; ordinamento per scadenza, novità, prezzo). Tempi aggiornati ogni secondo.
- **Creazione** (`/ah sell` o pulsante "Create an auction"): clic su un oggetto dell'inventario (clic = la pila, Shift = tutti gli
  oggetti identici, clic destro ripetuto = somma), quantità, prezzo di partenza (pulsanti ±, Shift = ×100, oppure importo esatto in chat)
  e durata.
- Gli oggetti vengono custoditi dalla mod. Ogni offerta preleva subito il denaro; chi viene superato è rimborsato all'istante.
  Anti-cecchino: un'offerta negli ultimi `auctionAntiSnipeSeconds` prolunga l'asta.
- A fine asta: il vincitore trova gli oggetti nella Collection box, il venditore riceve il denaro meno `auctionTaxPercent`.
  Senza offerte gli oggetti tornano al venditore. Il venditore può annullare solo se non ci sono offerte (i moderatori sempre, con rimborso).

### Scambi tra giocatori
- `/trade <player>` invia una richiesta (scade dopo `tradeRequestTimeoutSeconds`); l'altro giocatore riceve in chat i pulsanti
  **Accept** / **Decline** (`/trade accept [player]`, `/trade deny [player]`). `/trade` senza argomenti apre l'elenco dei giocatori
  online (anche dal pulsante "Trade with a player" in `/market`). `/trade cancel` ritira la richiesta o annulla lo scambio.
  Se due giocatori si mandano la richiesta a vicenda, lo scambio parte subito.
- **GUI**: a sinistra la tua offerta (20 slot), a destra quella dell'altro. Clic su un oggetto dell'inventario = offri la pila
  (clic destro = un oggetto alla volta); clic su un tuo oggetto offerto = riprendilo. Lingotto d'oro = denaro offerto
  (clic sinistro = importo in chat, destro = azzera).
- **Conferma**: entrambi premono "Click when ready"; parte un conto alla rovescia di `tradeCountdownSeconds` e poi lo scambio avviene
  tutto insieme. **Qualsiasi modifica alle offerte annulla entrambe le conferme** (anti-truffa).
- Chiudere la GUI, disconnettersi, morire o lo spegnimento del server annullano lo scambio: gli oggetti tornano al proprietario
  (o nella Collection box se non è online/l'inventario è pieno).
- Gli oggetti offerti sono custoditi nel database (`trade_escrow`): dopo un crash vengono restituiti nella Collection box all'avvio.
  Il denaro viene prelevato solo al completamento. Ogni scambio è registrato (`TRADE_ITEM`, `TRADE_MONEY` in `/economymod log`).

### Collection box
`/collect`: aste vinte o scadute, scorte di negozi eliminati, acquisti che non entravano nell'inventario. All'accesso viene ricordato.

## Permessi (LuckPerms)
Se un nodo non è impostato vale il livello op di fallback indicato (modificabile in config: 0 = tutti, 1‑4 = op, 5 = nessuno).

| Nodo | Cosa consente | Fallback |
|---|---|---|
| `economymod.market` | `/market`, `/collect` | tutti |
| `economymod.shop.use` | sfogliare e comprare dai negozi dei giocatori | tutti |
| `economymod.shop.create` | creare e gestire i propri negozi | tutti |
| `economymod.shop.admin` | gestire/eliminare i negozi di chiunque | op 3 |
| `economymod.adminshop.use` | comprare/vendere nei negozi del server | tutti |
| `economymod.adminshop.manage` | creare e modificare i negozi del server | op 3 |
| `economymod.auction.use` | vedere le aste e fare offerte | tutti |
| `economymod.auction.sell` | creare aste | tutti |
| `economymod.auction.admin` | annullare qualsiasi asta | op 3 |
| `economymod.trade` | scambiare con altri giocatori (`/trade`) | tutti |
| `economymod.admin` | `/economymod reload`, `/economymod log [player]`, `/economymod check` | op 3 |
| `economymod.bypass.shoplimit` | negozi (100) e offerte (225) illimitati | op 4 |
| `economymod.bypass.auctionlimit` | aste attive illimitate (100) | op 4 |

### Limiti per gruppo/giocatore
Numero di negozi, offerte per negozio e aste attive si impostano con le meta di LuckPerms:
```
/lp group default meta set economymod.max-shops 1
/lp group vip meta set economymod.max-shops 3
/lp group vip meta set economymod.max-listings 54
/lp user Steve meta set economymod.max-auctions 10
```
oppure con nodi numerici (vale il numero più alto a `true`): `economymod.shops.<n>`, `economymod.listings.<n>`, `economymod.auctions.<n>`.
Priorità: nodo di bypass → meta → nodo numerico più alto → valore in config (`maxShopsPerPlayer`, `maxListingsPerShop`, `maxAuctionsPerPlayer`).

## Configurazione — `config/economymod.json`
Gli importi sono testo (`"10"`, `"2.50"`), convertiti dalla valuta stessa. In gioco e in config i decimali si possono
scrivere con la virgola o con il punto (`12,50` = `12.50`); niente separatori delle migliaia ambigui come `1.000`.

| Chiave | Default | Descrizione |
|---|---|---|
| `economyProvider`, `currency` | `savs_common_economy`, `savs_common_economy:dollar` | provider e valuta della Common Economy API |
| `maxShopsPerPlayer`, `maxListingsPerShop` | 1, 27 | limiti di base dei negozi |
| `shopCreationCost` | `"0"` | costo di creazione di un negozio |
| `shopTaxPercent` | 0 | tassa sulle vendite dei negozi |
| `maxStockPerListing` | 100000 | scorta massima per offerta |
| `maxAuctionsPerPlayer` | 3 | aste attive per giocatore |
| `auctionDurationsMinutes` | 30 m … 3 g | durate selezionabili nella GUI |
| `auctionMin/MaxDurationMinutes` | 10, 10080 | limiti della durata (anche da comando) |
| `auctionMin/MaxStartPrice` | `"1"`, `"100000000"` | limiti del prezzo di partenza |
| `auctionListingFee` | `"0"` | tassa fissa di inserzione |
| `auctionTaxPercent` | 5 | trattenuta sul ricavato dell'asta |
| `auctionMinBidIncrementPercent`, `auctionMinBidIncrement` | 5, `"1"` | rilancio minimo (il maggiore dei due) |
| `auctionAntiSnipeSeconds` | 30 | prolungamento anti-cecchino (0 = off) |
| `auctionMaxQuantity` | 2304 | oggetti massimi per asta |
| `auctionBroadcast` | true | annuncia le nuove aste in chat |
| `tradeRequestTimeoutSeconds`, `tradeCountdownSeconds` | 60, 3 | scadenza delle richieste di scambio e conto alla rovescia finale |
| `tradeMaxDistance` | 0 | distanza massima per avviare uno scambio (0 = illimitata, anche tra dimensioni) |
| `tradeRespectBlacklist` | true | applica `blacklistedItems` anche agli scambi |
| `blacklistedItems` | bedrock, barrier, … | oggetti non vendibili/astabili |
| `logTransactions`, `chatInputTimeoutSeconds` | true, 60 | registro e timeout dell'input in chat (scrivi `cancel` per annullare) |
| `*PermissionLevel` | vedi tabella permessi | livelli op di fallback |

`/economymod reload` ricarica il file.

## Memorizzazione dei dati — `<mondo>/economymod/economy.db` (SQLite)
- **Scrittura immediata e transazionale**: ogni acquisto, offerta o modifica è salvato subito (WAL). Un crash del server non fa
  perdere oggetti in custodia né offerte già pagate, a differenza dei dati salvati solo all'autosave del mondo.
- **Oggetti completi**: gli ItemStack sono salvati come NBT binario con tutti i componenti e la DataVersion di Minecraft;
  dopo un aggiornamento del gioco vengono convertiti con il DataFixer vanilla.
- **Denaro mai perso**: se un versamento a un giocatore fallisce viene salvato tra i pagamenti in sospeso e riprovato al suo accesso.
- Tabelle: `player_shops`, `shop_listings`, `admin_shops`, `admin_shop_items`, `auctions` (anche lo storico), `collection`, `trade_escrow`,
  `pending_payments`, `transactions` (registro consultabile con `/economymod log`). Schema versionato per le migrazioni.
- I dati sono tenuti in memoria e letti all'avvio, quindi le GUI non interrogano il database a ogni clic.
