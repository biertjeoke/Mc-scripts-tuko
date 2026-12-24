# Kratten

Kratten met keys die je krijgt door te stemmen of te kopen. Losse plugin voor Paper 1.21.4 en nieuwer (Java 21).

De automatische tests draaien op een nagebootste server. Test de plugin eerst op een testserver.

## Voor spelers

| Command | Wat het doet |
|---|---|
| `/krat` | Je keys en alle kratten. Klik om de inhoud en de kansen te zien en te openen. |
| `/leveringen` | Prijzen ophalen die niet in je inventory pasten |
| `/vote` | Links om te stemmen |
| `/koop` | Link naar de webshop |

Keys staan op je naam en niet in je inventory. Je kunt ze dus niet kwijtraken als je doodgaat.

## Voor beheerders (`kratten.beheer`)

| Command | Wat het doet |
|---|---|
| `/krat zet stem` | Maakt van het blok waar je naar kijkt een krat |
| `/krat weg` | Haalt de krat weg |
| `/krat geef Steve goud 2` | Geeft keys |
| `/krat stem Steve` | Doet alsof Steve stemt |
| `/krat log Steve` | Welke keys en prijzen Steve kreeg, en van wie |
| `/krat herlaad` | Leest `config.yml` opnieuw |

Kratten, prijzen en kansen staan in `config.yml`.

## Logs

Alles wordt gelogd: `/krat geef`, stemmen, aankopen, terugbetalingen, welke prijs iemand kreeg of koos, leveringen, en waar een krat staat. Je ziet het met `/krat log`, in de console en op Discord. `staff-logs` krijgt wat staff doet en aankopen, `server-logs` de rest. De kanalen stel je in `config.yml` in.

## Keys voor stemmen

1. Zet NuVotifier op je server en vul de gegevens daarvan in op je stemwebsite.
2. Zet je stemlinks bij `stemmen.links`.
3. Elke stem geeft een key voor de Stemkrat. Elke tiende stem geeft ook een key voor de Gouden krat.

Wie offline stemt, heeft zijn key als hij weer inlogt.

## Keys verkopen

De betaling loopt via Tebex, een webshop voor gameservers. Deze plugin ziet dus nooit betaalgegevens.

1. Maak een webshop op tebex.io. Ben je onder de 18, laat dan een ouder dit doen.
2. Zet de Tebex-plugin op je server en koppel hem met de sleutel uit Tebex. Zet die sleutel nooit op GitHub.
3. Maak een pakket en zet daar dit command bij, voor als de betaling binnen is:

   `krat koop {username} stijl {purchaseQuantity} {transaction}`

4. Zet dit command bij een terugbetaling of chargeback:

   `krat terugbetaald {transaction}`

5. Zet de link van je webshop bij `winkel` in `config.yml`.
6. Test met de handmatige betaling van Tebex, niet met een echte.

Elke betaling telt een keer, ook als het command twee keer binnenkomt. De key komt vanzelf, ook als de speler offline is.

### Waarom alleen kratten waar je zelf kiest te koop zijn

Betalen voor een verrassing is een lootbox. Mojang schrijft voor dat alles op een server geschikt is voor alle leeftijden en noemt gokken als voorbeeld van wat niet mag. Ook mag je niets verkopen dat iemand sterker maakt dan anderen. Daarom kiest de speler bij een betaalde krat zelf zijn item, en zitten er in de Stijlkrat alleen versieringen.

Mojang wil verder dat je op je server en in je webshop duidelijk zet dat je niet bij Mojang of Microsoft hoort, wie de verkoper is en hoe je die kunt bereiken. Lees de regels zelf: https://www.minecraft.net/en-us/usage-guidelines
