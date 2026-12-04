# In-Game-Test: Trident Cooldown Assist

Datum: 28.10.2026
Rohprotokolle: [ingame-release-ticks.log](ingame-release-ticks.log),
[ingame-modes-1.2.0.log](ingame-modes-1.2.0.log)

## Umgebung

| Komponente | Wert |
|---|---|
| Minecraft | 26.1.2 |
| Fabric Loader | 0.20.1 (Gameplay-Test); 0.19.5 (separater Ladetest) |
| Fabric API | 0.155.3+26.1.2 |
| Java | 25 (Temurin 25.0.4.101) |
| Client | Dev-Client (`./gradlew runClient`), Singleplayer mit integriertem Server |
| Welt | flache Testwelt, keine Plugins, keine weiteren Mods |
| Dreizack | `minecraft:trident` mit Sog III |

Der Test wurde von einem temporären In-Game-Harness gesteuert, der nicht im
Release-JAR enthalten ist. Er öffnete die Welt, baute die Arenen, gab den Dreizack
und aktivierte den Assistenten über dieselbe Controller-API wie die Taste.

- Wasser-Arena: 3x3 Wassersäule, 72 Blöcke hoch, verglast, Steinboden/-decke,
  Spieler bei `(0.5, 101, 0.5)`, Blick senkrecht nach oben, Wetter klar.
- Regen-Arena: 9x9 Steinplattform bei `(400.5, 101, 0.5)`, Wetter erzwungen auf Regen.
- Annahme eines Releases: server-synchrones `LivingEntity#isAutoSpinAttack()`
  (Flag 4 der `DATA_LIVING_ENTITY_FLAGS`). Das ist der autoritative Vanilla-Beleg,
  dass der Server den Sog gestartet hat, keine lokale Vorhersage.
- Release-Zeitpunkt: `AssistController`-Telemetrie (`release #n`, Client-Tick,
  bestätigte Lade-Ticks). Ein Release wird genau dann ausgelöst, wenn
  `tick - serverUseConfirmedTick >= TridentItem.THROW_THRESHOLD_TIME` (10) ist.

## Ergebnisse

### Trocken (Kontrolle)

60 Client-Ticks bei aktivem Assistenten, Sog-Dreizack in der Hand, kein Wasser,
kein Regen:

- `useAttempts = 0`
- Zustand: `not in water or rain`
- Ergebnis: **PASS** (keine unnötigen Eingaben)

### Wasser

| Release | Use gesendet (Tick) | Release (Tick) | Bestätigte Lade-Ticks | Annahme |
|---|---:|---:|---:|---|
| #1 | 217 | 228 | 10 | Spin-Flag nach 3 Ticks |
| #2 | 271 | 282 | 10 | Spin-Flag nach 2 Ticks |
| #3 | 324 | 335 | 10 | Spin-Flag nach 2 Ticks |

- `useAttempts` stieg pro Release genau um 1 (insgesamt 3).
- Alle drei Releases wurden vom Server angenommen.
- Kein zusätzlicher Use zwischen den Releases.

### Regen

| Release | Use gesendet (Tick) | Release (Tick) | Bestätigte Lade-Ticks | Annahme |
|---|---:|---:|---:|---|
| #4 | 418 | 429 | 10 | Spin-Flag nach 1 Tick |
| #5 | 470 | 480 | 10 | Spin-Flag nach 1 Tick |
| #6 | 521 | 531 | 10 | Spin-Flag nach 1 Tick |

- `useAttempts` stieg pro Release genau um 1 (insgesamt 6).
- Alle drei Releases wurden vom Server angenommen.

### Abgelehnter Versuch und Erholung

Für einen echten serverseitigen Reject wurde bei Lade-Tick 7 das Wasser nur auf
dem Server entfernt, mit Block-Update-Flags `0` (kein Client-Update). Der Client
sah weiter Wasser, der Server nicht; damit lehnte der Server den Release über die
normale Vanilla-Prüfung `isInWaterOrRain()` ab. Es wurde kein Paket manipuliert
und keine Serverregel umgangen.

| Release | Lade-Ticks | Ergebnis |
|---|---:|---|
| #7 | 10 | **REJECTED**: kein Spin-Flag innerhalb von 7 Ticks |
| #8 (nach Wiederherstellung) | 10 | **ACCEPTED**: Spin-Flag nach 1 Tick |

- Beim Reject blieb `useAttempts` bei 7; der Assistent wurde vom Harness direkt
  nach dem Release deaktiviert, um den Versuch zu isolieren.
- Nach Wiederherstellen des Wassers und erneutem Aktivieren funktionierte der
  nächste Release sofort wieder.
- Gesamt: `useAttempts = 8`, `releases = 8`.

## Bewertung

- Der Assistent löst den Release in allen sechs erfolgreichen Läufen nach genau
  **10 serverbestätigten Lade-Ticks** aus. Das ist der früheste Tick, den
  `TridentItem.releaseUsing` in 26.1.2 akzeptiert (`timeHeld >= 10`), ohne die
  Ankunftszeit des Use-Pakets auf dem Server zu raten.
- Die Annahme erfolgte in 1–3 Client-Ticks; das ist die normale Netzwerk-/
  Entity-Data-Latenz des Spin-Flags, nicht die Ladezeit.
- Es wurden keine zusätzlichen Use-Pakete gesendet: ein Use pro Release, im
  trockenen Fall null.
- Ein serverseitig abgelehnter Release führte nicht zum Absturz; nach
  Wiederherstellung der Bedingungen arbeitet der Assistent weiter.

## Einschränkungen

- Getestet wurde ein **integrierter Singleplayer-Server** (gleiche JVM), nicht
  ein dedizierter Server über eine echte Netzwerkverbindung. Latenz, Paketverlust
  und serverseitige Plugins/Anti-Cheat sind damit nicht abgedeckt.
- Der Reject wurde absichtlich per Block-Desync erzeugt. Das prüft die
  Vanilla-Ablehnung des Releases, aber nicht das Verhalten eines konkreten
  Plugins.
- Der Harness deaktivierte den Assistenten nach jedem Release, um einzelne
  Zyklen eindeutig zu messen. Dauerhaftes Chaining (mehrere Sogs während eines
  Spins) wurde nicht gemessen.
- Der Dev-Client verlor während des Laufs gelegentlich den Fensterfokus und
  öffnete das Pausenmenü; der Harness schloss es, damit der Test weiterlief.
  Das ist Testinfrastruktur, kein Mod-Verhalten.
- Die Tick-Zahlen sind Client-Ticks des Harness, keine Server-Ticks.

## Loader-0.19.5-Ladetest

- Fabric Meta führt Loader 0.19.5 für Minecraft 26.1.2 (Profil-JSON HTTP 200).
- `fabric.mod.json`: `fabricloader >=0.19.5` (vorher `>=0.20.1`).
- Dev-Client mit Loader 0.19.5 und Fabric API 0.155.3+26.1.2 gestartet:
  `Loading Minecraft 26.1.2 with Fabric Loader 0.19.5`, Mod `tridentassist 1.2.0`
  geladen, Client-Entrypoint ausgeführt, keine Mod-/Mixin-/Abhängigkeitsfehler.
- Dieser Test prüft Start und Laden, nicht erneut die Gameplay-Mechanik.

## Version 1.1.0: Verzögerung und Haltbarkeits-Schutz

- Neue Optionen: `repeatDelay`, `repeatDelayUnit` (`ticks`/`seconds`), `minDurability`.
- Build mit Loader 0.19.5: erfolgreich; Clientstart: `tridentassist 1.1.0`, keine Fehler.
- Default-Config beim ersten Start geprüft:
  [config-defaults-1.1.0.json](config-defaults-1.1.0.json).
- Einheitenumrechnung geprüft: 2,5 s → 50 Ticks, 0,5 s → 10 Ticks, 12 Ticks → 12 Ticks.
- Diese beiden Punkte wurden in 1.2.0 im Spiel nachgeholt (siehe unten).

## Version 1.2.0: Konfigurations-Screen (O)

- Build mit Fabric Loader 0.19.5: **BUILD SUCCESSFUL**.
- Dev-Client gestartet; Screen per temporärem Harness geöffnet, der nicht im Release-JAR ist.
- `TridentAssistConfigScreen` initialisiert mit **8 Widgets**: Automatik, Modus, Delay,
  Delay-Feld, Einheit, Schutz, Haltbarkeitsfeld, Fertig.
- Delay-Feld `45` (Ticks), dann Einheit auf Sekunden: Feld `2.25`, Effektivwert 45 Ticks.
- Haltbarkeitsfeld `30`: Wert übernommen, Schutz aktiv.
- Button-Callbacks geprüft: Modus wechselt Perfekt ↔ Spam, Delay-Schalter deaktiviert das
  Delay-Feld, Schutz-Schalter deaktiviert das Haltbarkeitsfeld, Assist-Button schaltet AN/AUS.
  Beim Tippen von `0` bleibt das Feld editierbar; erst beim Übernehmen wird der Schutz aus.
- Nach Schließen gespeicherte Config:
  `mode=PERFECT`, `delayEnabled=true`, `repeatDelay=2.5`,
  `repeatDelayUnit=seconds`, `durabilityProtection=true`, `minDurability=30`.
- Kein Crash, keine Mod-/Mixin-/GUI-Fehler im Log.
- Rohauszug: [ui-smoke-1.2.0.log](ui-smoke-1.2.0.log).

## Version 1.2.0: Gameplay-Messung der Modi und des Haltbarkeits-Schutzes

Datum: 28.10.2026 · Rohprotokoll: [ingame-modes-1.2.0.log](ingame-modes-1.2.0.log)

### Umgebung und Methode

| Komponente | Wert |
|---|---|
| Minecraft | 26.1.2 |
| Fabric Loader | 0.19.5 |
| Fabric API | 0.155.3+26.1.2 |
| Java | 25 (Temurin 25.0.4.101) |
| Client | Dev-Client, integrierter Singleplayer-Server |
| Welt | flache Testwelt, geschlossener 3x3-Wasserschacht (y=100..171), Kreativmodus |
| Dreizack | `minecraft:trident` mit Sog III |

Der temporäre Harness ist nicht im Release-JAR. Er steuerte denselben Controller wie die
Tasten **V**/**O**, baute die Arena serverseitig auf und setzte den Dreizack per
Inventar-Sync. Gemessen wurden Client-Ticks; ein Release ist der Tick, in dem der Controller
`releaseUsingItem` sendet, ein Lade-Tick ist ein serverbestätigter Tick seit dem Using-Flag.

### Ergebnisse

| Lauf | Releases | Use-Versuche | Abstände (Ticks) | Mittel | Lade-Ticks |
|---|---:|---:|---|---:|---|
| Perfekt, 0 Delay | 3 | 3 | 31, 31 | **31,0** | 10, 10, 10 |
| Perfekt, 40 Ticks Delay | 3 | 3 | 50, 50 | **50,0** | 10, 10, 10 |
| Spam | 3 | 3 | 11, 11 | **11,0** | 10, 10, 10 |

- **Perfekt, 0 Delay:** Use begann nach dem serverbestätigten Spin-Ende (19–20 Ticks);
  20 Ticks Spin + 10 Ticks Laden + 1 Beobachtungstakt ≈ 31.
- **Perfekt, 40 Ticks Delay:** Der Spin endete nach 20 Ticks, der nächste Use begann aber erst
  40 Ticks nach dem Release; der nächste Release folgte nach 50 Ticks. Der Delay wird also ab
  dem Release gerechnet und läuft parallel zum Spin, nicht additiv danach.
- **Spam:** Use 1 Tick nach dem Release, nächster Release nach 11 Ticks. Der neue Ladevorgang
  während des laufenden Spins wurde vom Server akzeptiert; das Spin-Flag blieb aktiv. Das ist
  der normale Vanilla-Use-Pfad, kein Paket-Bypass.
- In allen Läufen: genau ein Use pro Release, kein zusätzlicher Use, kein Backoff, keine
  lokale Ablehnung.

### Haltbarkeits-Schutz

- Start mit 26 Resthaltbarkeit. Bei Lade-Tick 5 eines automatischen Ladevorgangs wurde die
  Resthaltbarkeit serverseitig auf **25** gesetzt.
- Deaktivierung **1 Tick später**; `useAttempts` blieb 10, `releaseCount` blieb 9, kein
  Sog-Release. Zustand: `breaking protection (25 durability)`.
- Erneutes **V** bei 25: `enabled=false` (verweigert). Nach Reparatur auf 26: `enabled=true`.
- Die Action-Bar-Meldung wird gesetzt; sichtbar geprüft wurden Controller-Zustand und HUD,
  nicht per Screenshot.

### Einschränkungen

- Die ersten beiden Releases jedes Laufs zeigten das server-synchronisierte Spin-Flag. Nach dem
  dritten Release wurde der Lauf sofort beendet; dessen Annahme wurde nicht mehr abgewartet.
  Es gab keine Backoff- oder Ablehnungsmeldung.
- Getestet wurde ein integrierter Singleplayer-Server, kein dedizierter Server über eine echte
  Netzwerkverbindung. Latenz, Paketverlust, Plugins und Anti-Cheat bleiben offen.
- Die Messung lief nur in Wasser, nicht erneut in Regen; Regen wurde in 1.0.0 geprüft.
- Der Screen wurde auf dem Hauptmenü getestet, nicht auf einem dedizierten Server; die
  **O**-Taste wurde im UI-Test nicht physisch gedrückt.
