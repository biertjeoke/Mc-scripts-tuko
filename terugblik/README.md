# Terugblik

Een losse log- en rollbackplugin voor Paper 1.21.4 en nieuwer (Java 21).


Status: compileert, en 46 automatische tests slagen. Een deel daarvan draait op een nagebootste server (MockBukkit), met 80 willekeurige diefstallen waarna het aantal items gelijk moet blijven. De plugin draait op een echte testserver, maar nog niet alles is daar geprobeerd. Test hem eerst zelf.

## Commands

| Command | Wat het doet |
|---|---|
| `/tb i` | Klik op een blok of kist en zie de geschiedenis |
| `/tb zoek tijd:1d speler:Steve soort:kist tekst:diamond min:10` | Zoekt in alle logs, ook in shulkers en bundles |
| `/tb rollback 2h Steve straal:20` | Laat eerst een voorbeeld zien. De tijd mag `30s`, `10m`, `2h` of `1d` zijn. |
| `/tb rollback tijd:2h gebied` | Gebied tussen `/tb pos1` en `/tb pos2` |
| `/tb rollback tijd:2h wereld` | Hele wereld |
| `/rollbackp Steve 10m` | Geeft terug wat Steve verloor of in kisten legde |
| `/invclear Steve` | Leegt de inventory van Steve en bewaart hem |
| `/invclearundo Steve` | Zet hem terug. Vaker typen gaat verder terug. |
| `/tb undo` | Maakt je laatste rollback ongedaan |
| `/tb bevestig` | Voert de rollback of undo uit |
| `/tb open` | Laat zien wie nog items moet inleveren of krijgt |
| `/tb kwijt Steve` | Scheldt kwijt wat Steve nog moet inleveren |
| `/tb web` | Inloglink voor de webpagina |

## Permissions

| Permission | Standaard | Voor |
|---|---|---|
| `terugblik.bekijk` | op | Kijken, zoeken en de webpagina |
| `terugblik.chat` | op | Ook chat en commands bekijken |
| `terugblik.rollback` | op | Rollback en undo |
| `terugblik.invclear` | op | Inventory legen en terugzetten |
| `terugblik.globaal` | niemand | Rollback van een hele wereld |
| `terugblik.forceer` | niemand | Kisten meteen vol terugzetten |
| `terugblik.eigen` | niemand | Alleen je eigen werk terugdraaien |

## Een ticket van uren geleden oplossen

Ga naar de plek en gebruik een begin- en eindtijd. Alles wat er daarna is gebouwd, blijft staan.

1. Typ `/tb i` en klik op een kapot blok of een kist. Je ziet wie het was en hoe laat.
2. Draai alleen die periode terug: `/tb rollback 17:00-17:20 Steve straal:30`
3. Kijk naar het voorbeeld en typ `/tb bevestig`.

Zo geef je een periode op:

| Schrijf | Betekent |
|---|---|
| `12h` | De laatste 12 uur |
| `13h-12h` | Van 13 tot 12 uur geleden |
| `17:00-17:20` | De laatste keer dat het zo laat was |
| `van:23-12/17:00 tot:23-12/17:20` | Een bepaalde dag |

Dit werkt ook bij `/rollbackp` en `/tb zoek`. Is de dader offline of zijn de drops allang weg, dan werkt het ook. Logs blijven 30 dagen bewaard, dat stel je in met `bewaar-dagen`.

## Zo ontstaan er geen dubbele items

- De plugin onthoudt wat er uit een kist is gehaald en wat er uit een gebroken blok viel.
- Bij een rollback worden die items weggehaald bij de dader, uit zijn enderchest, van de grond en uit kisten waar hij ze in legde, waar die ook staan.
- **Kisten** krijgen alleen terug wat gevonden is. De rest moet de dader nog inleveren. Dat gebeurt vanzelf als hij inlogt of een kist sluit, en komt dan alsnog in de kist.
- **Gewone blokken** komen altijd terug. Mist de drop, dan moet de dader die later nog inleveren.
- **Kostbare blokken, ertsen en shulkers** komen alleen terug als de drops er nog zijn. De lijst staat in `config.yml`.
- **Drops van TNT** hoeft niemand in te leveren als ze weg zijn, want een explosie vernietigt ze vaak.
- Met `forceer` komt alles meteen terug en wordt de buit weggehaald zodra de dader inlogt.
- Heeft de dader de items weggegeven, dan haalt de plugin ze niet bij die ander weg.

## Een speler zijn spullen teruggeven

`/rollbackp Steve 10m` geeft terug wat Steve in de laatste 10 minuten kwijtraakte:

- **Doodgegaan:** wat nog op de grond ligt, wordt daar weggehaald. Je kunt het dus niet ook nog oprapen.
- **In een kist gelegd:** dat gaat eruit en terug naar Steve. Haalde een ander het eruit, dan wordt het bij hem weggehaald. Dit werkt ook in een claim, want het zijn Steve zijn eigen items.
- **In lava gevallen of verdwenen:** wordt vergoed.
- **Opgeraapt door een ander:** wordt bij hem weggehaald.
- **Zelf opgeraapt:** krijgt hij niet nog een keer.

Zit zijn inventory vol, dan valt er niets op de grond. Hij krijgt de rest zodra er plek is.

Wat Steve zelf weggooide met Q, of in `/pv` legde, komt niet terug. Elk item telt een keer. `/tb undo` werkt hier niet voor.

## Wat er wordt gelogd

- Blokken breken en plaatsen, emmers, vuur en explosies. TNT en vuur staan op naam van wie ze neerzette of aanstak.
- Kisten, ovens, droppers en andere blokken met slots, per klik
- Hoppers, per kist per 5 minuten samengevat
- Mobs die door een speler zijn gedood
- Chat en commands. Van `/login`, `/msg` en andere commands uit `verberg-commands` wordt alleen de naam bewaard.
- `/fill`, `/setblock` en `/clone` van spelers en de console
- WorldEdit, ook `//undo`

Claims van Towny en Lands worden bij een rollback overgeslagen.

## Webpagina

Zet `web.aan` op `true` in `config.yml` en herstart. Typ `/tb web` en klik op de link. Op de pagina kun je alleen kijken, niet terugdraaien.

Standaard werkt hij alleen op de computer waar de server draait. Staat je server ergens anders, gebruik dan een van deze manieren:

- **SSH-tunnel:** `ssh -L 8765:localhost:8765 jij@jouw-server` en open daarna de link.
- **Reverse proxy met https**, zoals Caddy of nginx. Zet het https-adres bij `web.link`.

Zet `web.adres` niet op `0.0.0.0` zonder https. Dan kan iemand op hetzelfde netwerk je login afluisteren.

## Wat hij niet kan

- `/fill` in een `/execute`, een command block of een datapack wordt niet gelogd.
- FastAsyncWorldEdit en Folia worden niet ondersteund.
- Water en lava die verder stromen, zand dat valt, zuigers en groeiende bomen worden niet gelogd. Bij het weghalen van een bron trekt de stroom wel weg.
- Gedode monsters komen niet terug. Dieren, dorpelingen en golems wel.
- Een kist die iemand na de rollback al gebruikt heeft, kan `/tb undo` soms niet meer precies herstellen.
