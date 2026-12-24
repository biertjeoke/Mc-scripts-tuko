# Skript-commands

Kleine commands voor een Minecraft-server, gemaakt met [Skript](https://github.com/SkriptLang/Skript). Getest met Paper 1.21.11 en Skript 2.17.2.

De automatische tests draaien op een nagebootste server. Test de plugin eerst op een testserver.
## Commands

| Command | Wat het doet | Permission |
|---|---|---|
| `/sethome`, `/home`, `/delhome` | Homes, maximaal 3 per speler | - |
| `/spawn`, `/lobby` | Teleport na 3 seconden stilstaan | - |
| `/setspawn`, `/setlobby` | Plek instellen | `server.setspawn` |
| `/craft` | Opent een crafting table | `server.craft` |
| `/stonec` | Opent een stonecutter | `server.stonec` |
| `/oven` | Smelt wat je vasthoudt, kost coal | `server.oven` |
| `/brew` | Maakt 3 potions, kost ingredienten en blaze powder als brandstof | `server.brew` |
| `/pv 1` t/m `/pv 4` | Eigen kluizen van 3 rijen | `server.pv` |
| `/daily` | Dagelijkse beloning met reeks | - |
| `/advent` | Adventskalender: elke dag een pakketje | - |
| `/heal` | Maakt jezelf of een speler gezond | `server.heal` |
| `/sgive` | Geeft een item en logt wie, wat, aan wie en wanneer | `server.sgive` |

## Installeren

1. Installeer Skript 2.17 of nieuwer op een Paper-server.
2. Zet de `.sk`-bestanden in `plugins/Skript/scripts/`.
3. Voer `/sk reload scripts` uit en kijk of er fouten in de console staan.
4. Zet in `advent.sk` de begin- en einddatum van je adventskalender. De rest gaat vanzelf.
5. Geef staff die gives live wil zien de permission `server.sgive.notify`. De logs staan in `plugins/Skript/logs/staff.log`.

## Discord-logs

Elk command dat lukt, wordt gelogd in `plugins/Skript/logs/` en op Discord.

| Kanaal | Wat erin komt |
|---|---|
| `staff-logs` | `/sgive`, `/setspawn`, `/setlobby` |
| `server-logs` | Alle andere commands |

1. Installeer DiscordSRV en zet je bot-token in de config van DiscordSRV. Zet het token nooit in deze repository.
2. Maak de kanalen `staff-logs` en `server-logs` en zorg dat alleen staff ze kan zien.
3. Geef de bot in beide kanalen de rechten View Channel en Send Messages.

Andere kanaalnamen stel je in bovenaan `functies.sk`. Zonder DiscordSRV werken alleen de logbestanden.

Bij `/pv` staat in de log wat iemand erin legde en eruit haalde.
