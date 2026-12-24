# Reizen

Teleporteren naar spelers, terug naar je vorige plek of naar een willekeurige plek. Losse plugin voor Paper 1.21.4 en nieuwer (Java 21).

De automatische tests draaien op een nagebootste server. Test de plugin eerst op een testserver.

| Command | Wat het doet | Wie |
|---|---|---|
| `/back` | Naar waar je doodging of vandaan kwam. Werkt ook na `/home`, `/spawn` en `/tp`. | Iedereen |
| `/rtp` of `/tpr` | Naar een willekeurige veilige plek | Iedereen |
| `/tpa Steve` | Vraagt of je naar Steve toe mag | Iedereen |
| `/tpahere Steve` | Vraagt of Steve naar jou komt | Iedereen |
| `/tpa accept` of `/tpaccept` | Accepteert het nieuwste verzoek, of dat van een speler die je noemt | Iedereen |
| `/tpa deny` of `/tpdeny` | Weigert een verzoek | Iedereen |
| `/top` | Naar het hoogste blok boven je | `reizen.top` (staff) |

- Je moet 3 seconden stilstaan. Beweeg je of raak je gewond, dan gaat het niet door.
- Een verzoek vervalt na 60 seconden. `/rtp` kan een keer per minuut, staff kan vaker.
- Je komt nooit in lava, vuur of de void terecht.
- Alles wordt gelogd in de console, in `plugins/Reizen/reizen.log` en op Discord: wie wat vroeg, het antwoord, en van waar naar waar iemand ging.

De tijden en afstanden stel je in `config.yml` in.
