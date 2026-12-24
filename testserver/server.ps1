# Lokale testserver voor MC-scripts. Dubbelklik op start.bat om hem te starten.
# Haalt Java, Paper en de plugins op in deze map. Er wordt niets op je pc geinstalleerd:
# gooi de map weg en alles is weg.
# Beide opties zijn voor de automatische test: alles ophalen zonder te starten, en een andere versie dan main.
param([switch]$AlleenKlaarzetten, [string]$Versie = 'main')

$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue' # anders is downloaden heel traag
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
$Agent = 'MC-scripts-testserver/1.0 (https://github.com/biertjeoke/Mc-scripts-tuko)'
$Repo = 'biertjeoke/Mc-scripts-tuko'
$Minecraft = '1.21.11'
$Geheugen = '2G'

$Map = $PSScriptRoot
$Tools = Join-Path $Map 'tools'
$Plugins = Join-Path $Map 'plugins'
$Scripts = Join-Path $Plugins 'Skript\scripts'
$Origineel = Join-Path $Tools 'scripts-origineel'
foreach ($m in $Tools, $Scripts, $Origineel) { New-Item -ItemType Directory -Force $m | Out-Null }

function Zeg($t) { Write-Host "[testserver] $t" -ForegroundColor Cyan }
function Json($url) { Invoke-RestMethod -UseBasicParsing -UserAgent $Agent -Uri $url }

# Downloadt een bestand en controleert of het klopt. Pas daarna komt het op zijn plek.
function Haal($url, $doel, $soort, $hash) {
    $tijdelijk = "$doel.download"
    Invoke-WebRequest -UseBasicParsing -UserAgent $Agent -Uri $url -OutFile $tijdelijk
    if ($hash) {
        $echt = (Get-FileHash -Algorithm $soort $tijdelijk).Hash
        if ($echt -ne $hash) { Remove-Item $tijdelijk; throw "De download van $url is beschadigd. Probeer het opnieuw." }
    }
    Move-Item -Force $tijdelijk $doel
}

function PakUit($zip, $doel) {
    if (Test-Path $doel) { Remove-Item -Recurse -Force $doel }
    $uit = "$doel-uitpakken"
    if (Test-Path $uit) { Remove-Item -Recurse -Force $uit }
    Expand-Archive -Path $zip -DestinationPath $uit
    Move-Item (Get-ChildItem $uit -Directory | Select-Object -First 1).FullName $doel
    Remove-Item -Recurse -Force $uit
    Remove-Item $zip
}

function RegelJava {
    $jdk = Join-Path $Tools 'jdk'
    if (-not (Test-Path "$jdk\bin\java.exe")) {
        Zeg 'Java 21 ophalen (ongeveer 200 MB)...'
        $p = (Json 'https://api.adoptium.net/v3/assets/latest/21/hotspot?architecture=x64&image_type=jdk&os=windows&vendor=eclipse')[0].binary.package
        Haal $p.link "$Tools\jdk.zip" 'SHA256' $p.checksum
        PakUit "$Tools\jdk.zip" $jdk
    }
    $env:JAVA_HOME = $jdk
}

function RegelPaper {
    if (Test-Path "$Map\paper.jar") { return }
    Zeg "Paper $Minecraft ophalen..."
    $builds = @(Json "https://fill.papermc.io/v3/projects/paper/versions/$Minecraft/builds" | ForEach-Object { $_ })
    $b = $builds | Where-Object { $_.channel -eq 'STABLE' } | Sort-Object { [int]$_.id } -Descending | Select-Object -First 1
    if (-not $b) { throw "Er is geen stabiele Paper voor $Minecraft." }
    $d = $b.downloads.'server:default'
    Haal $d.url "$Map\paper.jar" 'SHA256' $d.checksums.sha256
}

# Met $vast kies je een bepaalde versie. Staat er een andere, dan wordt die vervangen.
function RegelModrinth($naam, $slug, $vast) {
    $notitie = "$Tools\$naam-versie.txt"
    $staat = if (Test-Path $notitie) { (Get-Content $notitie -Raw).Trim() } else { '' }
    if ((Test-Path "$Plugins\$naam.jar") -and (-not $vast -or $staat -eq $vast)) { return }
    Zeg "$naam $vast ophalen..."
    $q = 'loaders=' + [uri]::EscapeDataString('["paper","spigot","bukkit"]') + '&game_versions=' + [uri]::EscapeDataString("[`"$Minecraft`"]")
    $versies = @(Json "https://api.modrinth.com/v2/project/$slug/version?$q" | ForEach-Object { $_ })
    if ($vast) { $versies = @($versies | Where-Object { $_.version_number -match ('^' + [regex]::Escape($vast) + '(\D|$)') }) }
    $v = $versies | Where-Object { $_.version_type -eq 'release' } | Select-Object -First 1
    if (-not $v) { $v = $versies | Select-Object -First 1 }
    if (-not $v) { throw "$naam heeft geen versie voor Minecraft $Minecraft." }
    $f = @($v.files | Where-Object { $_.primary }) + @($v.files) | Select-Object -First 1
    Haal $f.url "$Plugins\$naam.jar" 'SHA512' $f.hashes.sha512
    if ($vast) { Set-Content -Encoding ASCII $notitie $vast }
}

function RegelSkript {
    if (Test-Path "$Plugins\Skript.jar") { return }
    Zeg 'Skript ophalen...'
    $r = Json 'https://api.github.com/repos/SkriptLang/Skript/releases/latest'
    $a = $r.assets | Where-Object { $_.name -match '^Skript-?[\d.]*\.jar$' } | Select-Object -First 1
    if (-not $a) { throw 'De download van Skript is niet gevonden.' }
    $hash = if ($a.digest) { $a.digest -replace '^sha256:', '' } else { $null }
    Haal $a.browser_download_url "$Plugins\Skript.jar" 'SHA256' $hash
}

# Haalt de nieuwste scripts en plugins van GitHub. Scripts die jij hebt aangepast, blijven zoals ze zijn.
function RegelEigenWerk {
    $versieBestand = "$Tools\versie.txt"
    $oud = if (Test-Path $versieBestand) { (Get-Content $versieBestand -Raw).Trim() } else { '' }
    try { $nieuw = (Json "https://api.github.com/repos/$Repo/commits/$Versie").sha }
    catch { if ($oud) { Zeg 'GitHub is niet bereikbaar. Ik gebruik de vorige versie.'; return } else { throw } }
    if ($oud -eq $nieuw -and (Test-Path "$Plugins\Terugblik.jar")) { return }

    Zeg 'Scripts en plugins ophalen van GitHub...'
    Haal "https://github.com/$Repo/archive/$nieuw.zip" "$Tools\repo.zip" $null $null
    $bron = "$Tools\repo"
    PakUit "$Tools\repo.zip" $bron
    foreach ($f in Get-ChildItem "$bron\scripts\*.sk") {
        $hier = Join-Path $Scripts $f.Name; $vorige = Join-Path $Origineel $f.Name
        $aangepast = (Test-Path $hier) -and (-not (Test-Path $vorige) -or (Get-FileHash $hier).Hash -ne (Get-FileHash $vorige).Hash)
        if ($aangepast) { Zeg "$($f.Name) heb je zelf aangepast, dus die laat ik staan." } else { Copy-Item $f.FullName $hier -Force }
        Copy-Item $f.FullName $vorige -Force
    }
    # Een script dat niet meer bestaat, gaat weg. Behalve als jij het hebt aangepast.
    foreach ($f in Get-ChildItem "$Origineel\*.sk") {
        if (Test-Path "$bron\scripts\$($f.Name)") { continue }
        $hier = Join-Path $Scripts $f.Name
        if ((Test-Path $hier) -and (Get-FileHash $hier).Hash -eq (Get-FileHash $f.FullName).Hash) { Remove-Item $hier; Zeg "$($f.Name) is niet meer nodig en is weggehaald." }
        Remove-Item $f.FullName
    }

    $mvn = "$Tools\maven"
    if (-not (Test-Path "$mvn\bin\mvn.cmd")) {
        $v = '3.9.11'; $u = "https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/$v/apache-maven-$v-bin.zip"
        $h = (Invoke-WebRequest -UseBasicParsing -UserAgent $Agent -Uri "$u.sha512").Content
        if ($h -is [byte[]]) { $h = [Text.Encoding]::ASCII.GetString($h) }
        Haal $u "$Tools\maven.zip" 'SHA512' $h.Trim()
        PakUit "$Tools\maven.zip" $mvn
    }
    # Elke map met een pom.xml is een plugin. Nieuwe plugins komen dus vanzelf mee.
    foreach ($m in Get-ChildItem $bron -Directory | Where-Object { Test-Path "$($_.FullName)\pom.xml" }) {
        Zeg "$($m.Name) bouwen. De eerste keer duurt dat een paar minuten..."
        & "$mvn\bin\mvn.cmd" -B -q '-Dmaven.test.skip=true' "-Dmaven.repo.local=$Tools\m2" -f "$($m.FullName)\pom.xml" package | Out-Host
        if ($LASTEXITCODE -ne 0) { throw "$($m.Name) bouwen is mislukt. Stuur Tuko de tekst hierboven." }
        Copy-Item "$($m.FullName)\target\*.jar" $Plugins -Force
    }
    # Ook dit startscript blijft bij. De nieuwe versie werkt vanaf de volgende keer.
    if ((Get-FileHash "$bron\testserver\server.ps1").Hash -ne (Get-FileHash $PSCommandPath).Hash) { Copy-Item "$bron\testserver\server.ps1" $PSCommandPath -Force; Zeg 'Het startscript is bijgewerkt voor de volgende keer.' }

    # De webpagina mag hier aan, want hij is alleen op deze pc te openen.
    $config = "$Plugins\Terugblik\config.yml"
    if (-not (Test-Path $config)) {
        New-Item -ItemType Directory -Force (Split-Path $config) | Out-Null
        (Get-Content "$bron\terugblik\src\main\resources\config.yml") -replace '^  aan: false$', '  aan: true' | Set-Content -Encoding ASCII $config
    }
    Set-Content -Encoding ASCII $versieBestand $nieuw
}

function RegelInstellingen {
    if (Test-Path "$Map\server.properties") { return }
    # server-ip op 127.0.0.1: alleen jij kunt op deze server, vanaf deze pc.
    @('motd=Testserver MC-scripts', 'server-ip=127.0.0.1', 'server-port=25565', 'online-mode=true', 'max-players=5', 'view-distance=8',
      'difficulty=normal', 'gamemode=survival', 'spawn-protection=0') | Set-Content -Encoding ASCII "$Map\server.properties"
}

function VraagEula {
    $eula = "$Map\eula.txt"
    if ((Test-Path $eula) -and (Select-String -Quiet -Path $eula -Pattern '^\s*eula\s*=\s*true')) { return $true }
    Write-Host ''
    Write-Host 'Voor een Minecraft-server moet je akkoord gaan met de Minecraft EULA:'
    Write-Host 'https://aka.ms/MinecraftEULA' -ForegroundColor Yellow
    if ((Read-Host 'Heb je die gelezen en ga je akkoord? Typ JA') -ne 'JA') { return $false }
    Set-Content -Encoding ASCII $eula 'eula=true'
    return $true
}

try {
    if (-not $AlleenKlaarzetten -and -not (VraagEula)) { Zeg 'Zonder akkoord kan de server niet starten. Er is niets gedownload.'; exit 0 }
    RegelJava
    RegelPaper
    RegelSkript
    RegelModrinth 'WorldEdit' 'worldedit' '7.4.2' # nieuwere versies hebben Java 25 nodig
    # Terugblik doet dit nu zelf. De map met oude logs blijft staan.
    if (Test-Path "$Plugins\CoreProtect.jar") { Remove-Item "$Plugins\CoreProtect.jar"; Zeg 'CoreProtect is niet meer nodig en is weggehaald.' }
    RegelEigenWerk
    RegelInstellingen
    if ($AlleenKlaarzetten) { Zeg 'Alles staat klaar.'; exit 0 }

    Zeg "Server starten. Open Minecraft $Minecraft en ga naar: localhost"
    Zeg 'Typ hieronder: op JouwNaam    (dan ben je beheerder)'
    Zeg 'Typ hieronder: stop           (dan slaat hij alles op en sluit hij af)'
    Set-Location $Map
    & "$env:JAVA_HOME\bin\java.exe" "-Xms1G" "-Xmx$Geheugen" -jar paper.jar --nogui
} catch {
    Write-Host ''
    Write-Host "Het ging mis: $($_.Exception.Message)" -ForegroundColor Red
    Write-Host 'Stuur deze tekst naar Tuko.' -ForegroundColor Red
    exit 1
}
