# MC-scripts

Plugins en scripts voor een Minecraft-server op Paper. Alles staat los van elkaar, dus je kunt pakken wat je nodig hebt.

| Map | Wat het doet |
|---|---|
| [`terugblik`](terugblik) | Logt wat er op de server gebeurt en draait het terug zonder dubbele items. Met `/tb rollback`, `/rollbackp`, `/invclear`, undo en een webpagina. |
| [`kratten`](kratten) | Kratten met keys die je krijgt door te stemmen of te kopen, en `/leveringen` voor wie een volle inventory heeft. |
| [`reizen`](reizen) | `/back`, `/top`, `/rtp`, `/tpa` en `/tpahere`. |
| [`antixray`](antixray) | Verbergt erts voor spelers met x-ray en meldt wie verdacht veel vindt. |
| [`scripts`](scripts) | Skript-commands zoals `/home`, `/spawn`, `/pv`, `/brew`, `/advent`, `/daily`, `/heal` en `/sgive`. |
| [`testserver`](testserver) | Start een testserver met alles erop, op je eigen Windows-pc. |

De eerste vier zijn Java-plugins, voor Paper 1.21.4 en nieuwer met Java 21.

## Installeren

**Plugins:** open [Actions](../../actions/workflows/plugins.yml), klik op de bovenste groene run en download onderaan de plugin die je wilt. Zet de `.jar` in `plugins/` en herstart de server. Of bouw hem zelf met `mvn package` in de map van de plugin.

**Scripts:** zie [`scripts`](scripts).

## Uitproberen op je eigen pc

1. Download [`start.bat`](testserver/start.bat) en [`server.ps1`](testserver/server.ps1) in een lege map.
2. Dubbelklik op `start.bat`. Hij haalt Java, Paper en alle plugins op en vraagt of je akkoord gaat met de Minecraft EULA.
3. Open Minecraft 1.21.11 en ga naar `localhost`.

Alleen jij kunt op die server. Er wordt niets op je pc geinstalleerd.

## Status

Bij elke wijziging draaien er automatische tests op een nagebootste server, en wordt de testserver op Windows opgebouwd. Dit is nog niet gebruikt op een server met veel spelers. Probeer het dus eerst op een testserver en maak een back-up.
