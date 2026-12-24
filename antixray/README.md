# AntiXray

Beschermt tegen x-ray op twee manieren. Losse plugin voor Paper 1.21.4 en nieuwer (Java 21).

De automatische tests draaien op een nagebootste server. Test de plugin eerst op een testserver.

**1. Erts verbergen.** Paper heeft hier zelf een goede bescherming voor, maar die staat standaard uit. De server stuurt erts dan pas naar een speler als het echt zichtbaar is. Wie x-ray gebruikt, ziet op die plek gewoon steen. Deze plugin zet dat aan met een command.

**2. Verdachte spelers melden.** Erts aan de rand van een grot blijft zichtbaar voor x-ray. Daarom telt de plugin hoeveel iemand graaft per ader die hij vindt. Gaat dat veel te snel, dan krijgt staff een melding.

| Command | Wat het doet |
|---|---|
| `/xray bescherming aan` | Zet het verbergen aan. Herstart daarna de server. |
| `/xray bescherming` | Laat zien of het aan staat |
| `/xray Steve` | Hoeveel aders Steve vond, hoeveel hij daarvoor groef en waar |
| `/xray top` | Wie de laatste 24 uur het snelst erts vond |

| Permission | Standaard | Voor |
|---|---|---|
| `antixray.bekijk` | op | Cijfers bekijken |
| `antixray.meldingen` | op | Meldingen krijgen |
| `antixray.beheer` | op | De bescherming aan- en uitzetten |

- **Een melding is geen bewijs.** Iemand kan ook geluk hebben. Kijk altijd zelf mee voordat je straft. De plugin straft daarom nooit vanzelf.
- Erts dat iemand in een grot ziet of zelf neerzette, telt niet mee.
- De plugin bewaart eerst een kopie van het Paper-bestand voordat hij iets aanpast.
- Wanneer staff een melding krijgt, stel je in `config.yml` in.
