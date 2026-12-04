# Trident Cooldown Assist

Clientseitige Fabric-Mod für **Minecraft Java Edition 26.1.2**, die einen Dreizack mit der
Verzauberung **Sog (Riptide)** im Wasser oder Regen automatisch erneut einsetzt – so früh,
wie es die tatsächliche Spielmechanik zulässt.

Die Mod ist **ausschließlich clientseitig**. Sie setzt weder Plugins noch serverseitige Mods
voraus, verändert keine Serverregeln und verschickt keine selbst gebauten Pakete. Sie benutzt
denselben Item-Use-Pfad wie ein Rechtsklick.

---

## 1. Verifikationsstand

| Punkt | Ergebnis |
|---|---|
| Minecraft-Version `26.1.2` | vorhanden und stabil (Fabric Meta, 28.10.2026) |
| Fabric Loader `0.19.5` | offiziell für 26.1.2 freigegeben; Clientstart mit 0.19.5 erfolgreich getestet |
| Fabric Loader `0.20.1` | aktuelle stabile Version; ebenfalls kompatibel (Gameplay-Test) |
| Fabric API `0.155.3+26.1.2` | neuester 26.1.2-Release auf Modrinth (07.09.2026) |
| Fabric Loom `1.19.3` | Build erfolgreich, Minecraft-Quellen erfolgreich generiert |
| Gradle `9.8.2` | Wrapper aus dem offiziellen `26.1.2`-Branch des Fabric Example Mod |
| Java 25 | erforderlich und verwendet (JDK 25.0.4) |
| `./gradlew build` | **erfolgreich**, JAR erzeugt |
| Dev-Client (`./gradlew runClient`) | Mod geladen, Client-Entrypoint ausgeführt, alle drei Client-Mixins erfolgreich angewendet (Klassenlade-Probe), keine Mod-/Mixin-Startfehler |
| Gameplay-Test im Spiel | **erfolgreich (Kernfunktion, 1.0.0)**: Wasser, Regen, Trocken-Kontrolle und serverseitiger Reject (Details in [test-results/TESTRESULTS.md](test-results/TESTRESULTS.md)) |
| Optionen 1.1.0 | Build, Clientstart und Default-Config geprüft; Delay-/Schutzlogik in 1.2.0 im Spiel gemessen |
| Konfigurations-Screen 1.2.0 | **UI-Smoke-Test erfolgreich**: Screen geöffnet, 8 Widgets, Feldwerte und Einheitenumrechnung geprüft, Config beim Schließen gespeichert |
| Gameplay-Test 1.2.0 | **erfolgreich**: Perfekt ohne Delay 31,0 Ticks, Perfekt mit 40-Tick-Delay 50,0 Ticks, Spam 11,0 Ticks; Haltbarkeitsschutz bei 25 mitten im Laden nach 1 Tick deaktiviert (Details in 9.8) |

Getestet wurden Build, Clientstart, alle drei Client-Mixins und ein echter In-Game-Lauf mit
Sog III: je drei Releases in Wasser und Regen, eine Trocken-Kontrolle ohne Einsatz sowie ein
absichtlich serverseitig abgelehnter Release mit anschließender Erholung. Der Lauf fand auf
einem integrierten Singleplayer-Server statt; echte Netzwerklatenz, Plugins und Anti-Cheat
bleiben offen (Abschnitt 10).

**Fertige JAR:**

```
build/libs/trident-cooldown-assist-1.2.0.jar
```

---

## 2. Wichtige Erkenntnisse zur Spielmechanik (26.1.2)

Vor der Implementierung wurde der tatsächliche Code von 26.1.2 decompiliert und geprüft
(`./gradlew genSources`, offizielle Mojang-Mappings). Die folgenden Punkte sind keine Annahmen,
sondern der reale Vanilla-Ablauf:

### 2.1 Einsatz starten

`TridentItem.use(Level, Player, InteractionHand)`:

1. Schlägt fehl, wenn der Gegenstand beim nächsten Schaden brechen würde
   (`ItemStack.nextDamageWillBreak()`).
2. Schlägt fehl, wenn die Sog-Stärke `> 0` ist und der Spieler **nicht** in Wasser oder Regen
   steht (`Player.isInWaterOrRain()`).
3. Ruft andernfalls `player.startUsingItem(hand)` auf und liefert `InteractionResult.CONSUME`.

Die Sog-Stärke wird nicht über einen fest verdrahteten Verzauberungsnamen geprüft, sondern über
`EnchantmentHelper.getTridentSpinAttackStrength(stack, player)`. Das ist genau die Vanilla-
Bedingung und funktioniert auch mit datengetriebenen Änderungen.

### 2.2 Sog auslösen

`TridentItem.releaseUsing(ItemStack, Level, LivingEntity, int remainingTime)`:

1. Berechnet `timeHeld = getUseDuration(...) - remainingTime`.
2. Bricht ab, wenn `timeHeld < TridentItem.THROW_THRESHOLD_TIME` (**10 Ticks**).
3. Prüft erneut Sog-Stärke, Wasser/Regen, `!isPassenger()` und Haltbarkeit.
4. Auf dem Server: Haltbarkeit −1, Geschwindigkeitsimpuls, `startAutoSpinAttack(20, 8.0F, stack)`,
   Sound.

Der 20-Tick-Spin-Angriff ist **kein Cooldown**, der weitere Einsätze blockiert. Im Vanilla-Code
gibt es keine Prüfung, die `startUsingItem` während des Spins verbietet. Die Mod beginnt daher
den nächsten Ladevorgang, sobald der Server „nicht mehr benutzend“ bestätigt hat.

### 2.3 Gibt es einen Item-Cooldown auf dem Dreizack?

**Nein.** In 26.1.2:

- `Items.TRIDENT` setzt keine `DataComponents.USE_COOLDOWN`-Komponente.
- `TridentItem` ruft nie `ItemCooldowns.addCooldown(...)` auf.
- `ItemCooldowns` wird nur über die `USE_COOLDOWN`-Komponente befüllt.

Die echten Begrenzungen sind also:

- 10 Ticks Ladezeit,
- der serverseitig bestätigte „using item“-Zustand,
- der 20-Tick-Spin,
- Haltbarkeit und Umgebung.

Trotzdem respektiert die Mod `ItemCooldowns.isOnCooldown(stack)`, damit server-/modseitig
gesetzte Cooldowns und andere Gegenstände nicht ignoriert werden.

### 2.4 Client-Anzeige vs. Serverzustand

Ein wichtiger Unterschied, der die Implementierung bestimmt:

- `LocalPlayer.isUsingItem()` ist auf dem Client ein **lokales Prädiktionsflag**
  (`startedUsingItem`). Es wird schon gesetzt, wenn der Client den Benutzungsstart vorhersagt,
  nicht erst wenn der Server bestätigt.
- Der Serverzustand steckt in den synchronisierten Entity-Flags
  (`LivingEntity.DATA_LIVING_ENTITY_FLAGS`, Bit 0). Diese werden vom Server gesetzt und über
  Entity-Data-Pakete an den Client übertragen.
- Der Server sendet **keine** verbleibende Ladezeit und **kein** „Sog bereit“-Paket.

Deshalb beobachtet die Mod das synchronisierte Server-Flag über einen schmalen Mixin und misst
die Ladezeit ab dem Tick, in dem dieses Flag auf dem Client eintrifft. Das ist konservativ: Der
Server hat zu diesem Zeitpunkt bereits mit dem Laden begonnen, der Client zählt also nie zu früh
(außer bei Server-Tick-Lag, siehe `releaseMarginTicks`).

### 2.5 Warum ein Mixin zwingend nötig ist

Vanilla bricht jede Item-Benutzung ab, sobald die physische Benutzungstaste nicht gedrückt ist:

```java
// Minecraft#handleKeybinds() – 26.1.2, vereinfacht
if (player.isUsingItem() && !options.keyUse.isDown()) {
    gameMode.releaseUsingItem(player);
}
```

Eine automatisch gestartete Benutzung würde ohne Gegenmaßnahme also **einen Tick später**
abgebrochen. Die Mod verwendet deshalb genau einen verhaltensändernden Mixin, der ausschließlich
diesen einen `releaseUsingItem`-Aufruf überspringt, solange die Mod die Benutzung selbst gestartet
hat. Der eigentliche Release wird weiterhin über den normalen
`MultiPlayerGameMode.releaseUsingItem(Player)`-Pfad gesendet, inklusive aller serverseitigen
Prüfungen.

---

## 3. Funktionen

- Erkennung eines Sog-Dreizacks in Haupt- **oder** Nebenhand.
- Prüfung von Wasser/Regen, Passagierstatus, Haltbarkeit und Item-Cooldown.
- Automatischer Ladevorgang über den normalen Item-Use-Pfad.
- Release exakt nach der Vanilla-Konstante `TridentItem.THROW_THRESHOLD_TIME` (10 Ticks),
  gemessen ab dem serverbestätigten Benutzungsflag.
- Umschalten per Taste **V** (in Minecraft frei änderbar), kein Dauerhalten nötig.
- Konfigurations-Screen per Taste **O** (in Minecraft frei änderbar): Assistent ein-/ausschalten,
  Modus wählen, Delay ein-/ausschalten und bearbeiten, Haltbarkeits-Schutz ein-/ausschalten und
  Schwellwert bearbeiten.
- Modus **Perfekt**: wartet das serverbestätigte Ende des 20-Tick-Sog-Spins ab. Der optionale
  Zusatz-Delay wird **ab dem Release** gerechnet, nicht erst nach dem Spin; der nächste
  Ladevorgang beginnt, wenn beide Bedingungen erfüllt sind. Modus **Spam**: startet direkt nach
  dem Release wieder neu, ohne Spin-Gate und ohne Zusatz-Delay. In beiden Modi bleiben die
  10 Ticks Ladezeit Pflicht; es werden keine ungültigen Pakete erzeugt.
- Statusanzeige `Trident Assist: ON` / `Trident Assist: OFF` oben links, abschaltbar.
- Konfigurierbare Wiederholungsverzögerung zwischen zwei automatischen Einsätzen, in Ticks
  oder Sekunden, mit eigenem Ein-/Ausschalter.
- Haltbarkeits-Schutz: automatische Deaktivierung bei ≤ `minDurability` Resthaltbarkeit
  (Standard 25), inklusive Action-Bar-Hinweis und eigenem Ein-/Ausschalter.
- Konfiguration in `config/trident-cooldown-assist.json`; der Screen schreibt sie beim Schließen.
- Debug-Modus mit Zustandslogs und zusätzlicher HUD-Zeile.
- Robust bei Tod, Respawn, Weltwechsel, Verbindungsabbruch, Handwechsel, Itemverlust,
  Umgebungswechsel und Server-Ablehnung (Backoff statt Spam).
- Keine externen Dienste, keine Netzwerkverbindungen außer der normalen Minecraft-Verbindung.

---

## 4. Installation

### Voraussetzungen

- Minecraft Java Edition **26.1.2**
- **Java 25** (offizielle Anforderung dieser Version)
- **Fabric Loader ≥ 0.19.5** (getestet mit 0.19.5; 0.20.1 ebenfalls kompatibel)
- **Fabric API 0.155.3+26.1.2** (oder neuer für 26.1.2)

### Schritte

1. Fabric Loader für 26.1.2 installieren (Fabric Installer).
2. Fabric API `fabric-api-0.155.3+26.1.2.jar` in den `mods`-Ordner legen.
3. `trident-cooldown-assist-1.2.0.jar` aus dem Projektordner in denselben `mods`-Ordner legen.
4. Spiel starten.
5. Unter **Optionen → Steuerung → Tastenbelegung** die Kategorie
   **„Trident-Assistent“** öffnen und prüfen, dass **V** (Umschalten) und **O**
   (Einstellungen) belegt sind. Beide Tasten sind änderbar.
6. Im Spiel **V** drücken. Die Anzeige wechselt auf `Trident Assist: ON`.

Die Mod muss **nicht** auf dem Server installiert werden. Wegen `"environment": "client"` wird
sie auf einem Dedicated Server gar nicht geladen.

### Versionsschutz

`fabric.mod.json` deklariert:

```json
"minecraft": "~26.1.2",
"java": ">=25",
"fabricloader": ">=0.19.5"
```

Auf einer anderen Minecraft-Version verweigert Fabric Loader den Start mit einer verständlichen
Abhängigkeitsmeldung, statt die Mod stillschweigend mit falschen Mappings auszuführen.

---

## 5. Build

### Voraussetzungen

- JDK 25 (`JAVA_HOME` muss darauf zeigen)
- Internetzugang beim ersten Build (Minecraft, Fabric, Gradle)

### Bauen

```bash
./gradlew build
```

Unter Windows (Git Bash) z. B.:

```bash
JAVA_HOME="C:\Program Files\Eclipse Adoptium\jdk-25.0.4.101-hotspot" ./gradlew build
```

Ergebnis:

```
build/libs/trident-cooldown-assist-1.2.0.jar
build/libs/trident-cooldown-assist-1.2.0-sources.jar
```

### Entwicklungsclient

```bash
./gradlew runClient
```

### Versionen

Alle Versionen stehen in `gradle.properties` und wurden gegen die offiziellen Quellen geprüft:

```properties
minecraft_version=26.1.2
loader_version=0.19.5
loom_version=1.19.3
fabric_api_version=0.155.3+26.1.2
```

Hinweis: Ab der 26.x-Reihe liefert Mojang die Spieldateien mit offiziellen Klassennamen aus.
Deshalb gibt es in Loom 1.19 keinen `remapJar`-Schritt mehr; die JAR wird direkt im
`official`-Namespace gebaut (`Fabric-Mapping-Namespace: official`). Das ist korrekt für 26.1.2.

---

## 6. Konfiguration

Beim ersten Start wird angelegt:

```
config/trident-cooldown-assist.json
```

Inhalt und Standardwerte:

```json
{
  "showStatus": true,
  "autoEnableOnStart": false,
  "debug": false,
  "releaseMarginTicks": 0,
  "mode": "PERFECT",
  "delayEnabled": true,
  "repeatDelay": 0.0,
  "repeatDelayUnit": "ticks",
  "durabilityProtection": true,
  "minDurability": 25
}
```

| Option | Bedeutung | Standard |
|---|---|---|
| `showStatus` | Statusanzeige im HUD ein-/ausschalten | `true` |
| `autoEnableOnStart` | Assist beim Spielstart automatisch aktivieren | `false` |
| `debug` | Zustandslogs + Diagnosezeile im HUD | `false` |
| `releaseMarginTicks` | Zusätzliche Ticks vor dem Release (0–10) für Server mit Tick-Lag | `0` |
| `mode` | `PERFECT` = Spin-Ende abwarten; `SPAM` = direkt nach dem Release neu starten | `PERFECT` |
| `delayEnabled` | Zusatz-Delay im Modus `PERFECT` aktivieren | `true` |
| `repeatDelay` | Wartezeit zwischen zwei automatischen Einsätzen; Dezimalwerte erlaubt | `0.0` |
| `repeatDelayUnit` | Einheit für `repeatDelay`: `ticks` oder `seconds` (20 Ticks = 1 s) | `ticks` |
| `durabilityProtection` | Haltbarkeits-Schutz aktivieren | `true` |
| `minDurability` | Assistent deaktiviert sich bei ≤ dieser Resthaltbarkeit eines Sog-Dreizacks; `0` = aus | `25` |

Die Verzögerung beginnt nach jedem automatischen Release; der erste Einsatz nach dem Aktivieren
ist sofort. Sie wird nur im Modus `PERFECT` und nur bei `delayEnabled=true` angewendet.
`minDurability` zählt die **Resthaltbarkeit** (`getMaxDamage() - getDamageValue()`), nicht den
Schaden. Wenn der Schutz auslöst, wird eine laufende automatische Benutzung released, der
Assistent deaktiviert und eine Action-Bar-Meldung angezeigt. Erneutes Aktivieren per V bleibt
verweigert, solange der Dreizack unter dem Schwellwert liegt. Der Schutz gilt für Sog-Dreizäcke
in Haupt- und Nebenhand.

Die Datei wird beim Start gelesen. Der Konfigurations-Screen ändert die laufende Config direkt
und schreibt sie beim Schließen. Manuelle Änderungen an der Datei werden beim nächsten Spielstart
geladen; wer im Spiel ändern will, benutzt **O**.

### Tasten

Aktivierungs- und Konfigurationstaste sind bewusst **keine** Einstellungen in der JSON-Datei.
Sie sind reguläre Minecraft-Keybindings und werden von Minecraft selbst dauerhaft in
`options.txt` gespeichert. Änderbar sind sie unter **Optionen → Steuerung → Tastenbelegung** in
der Kategorie „Trident-Assistent“:

- **V** schaltet den Assistenten ein/aus (Standard).
- **O** öffnet den Konfigurations-Screen (Standard).

Damit gibt es genau eine Quelle der Wahrheit und keinen Konflikt zwischen JSON und
Spieloptionen.

### Konfigurations-Screen (O)

Der Screen zeigt oben den aktuellen Status und die aktuelle Wirkung des gewählten Modus.
Alle Änderungen gelten sofort; gespeichert wird beim Schließen (Esc oder **Fertig**).

| Zeile | Bedeutung |
|---|---|
| Automatik | Assistent ein-/ausschalten, gleiche Prüfung wie Taste V |
| Wiederverwendung | **Perfekt** (Spin-Ende abwarten) oder **Spam** (sofort neu starten) |
| Zusatz-Delay | Delay im Modus Perfekt ein-/ausschalten; im Modus Spam deaktiviert |
| Wartezeit + Einheit | Wert bearbeiten und zwischen **Ticks** und **Sekunden** wechseln |
| Haltbarkeits-Schutz | Schutz ein-/ausschalten |
| Abschalten bei | Schwellwert in Resthaltbarkeit bearbeiten (0 = aus) |

Der Wechsel der Einheit erhält die effektive Wartezeit: 40 Ticks werden zu 2 Sekunden und
umgekehrt. Die 10 Ticks Ladezeit kommen in beiden Modi immer hinzu; sie sind keine Einstellung,
sondern Vanilla-Mechanik.

### Debug-Ausgabe

Mit `"debug": true`:

- HUD zeigt eine zweite Zeile mit Zustand, Tickzähler, bestätigter Ladezeit, Server-Flag und
  nächstem Versuch.
- Das Log (`latest.log`) enthält Zustandswechsel mit Präfix `[debug]`.

Nützliche Zustände im Log/HUD:

```
enabled
use sent (main hand)
release after 10 confirmed ticks (server-confirmed charge complete)
release after 10 confirmed ticks (left water/rain)
release after 10 confirmed ticks (cooldown became active)
server did not confirm use (retry in 20 ticks)
item cooldown
not in water or rain
no riptide trident
trident about to break
player unavailable
```

---

## 7. Bedienung

| Aktion | Ergebnis |
|---|---|
| **V** drücken (Assist aus) | Assist an, HUD `Trident Assist: ON` |
| **V** drücken (Assist an) | Assist aus, laufende automatische Benutzung wird sofort beendet |
| **O** drücken | Konfigurations-Screen öffnen; Esc oder **Fertig** schließt und speichert |
| Modus **Perfekt** | Serverbestätigtes Spin-Ende abwarten; der optionale Delay läuft ab dem Release und kann parallel zum Spin ablaufen |
| Modus **Spam** | Nach dem Release sofort den nächsten Ladevorgang starten, ohne Spin-Gate und ohne Zusatz-Delay |
| Sog-Dreizack in Wasser/Regen | Automatischer Ladevorgang und Release nach 10 bestätigten Ticks |
| Wassser/Regen verlassen | Laufender Ladevorgang wird beendet, keine weiteren Versuche |
| Gegenstand wechseln | Benutzung wird beendet, kein Fremd-Release |
| Tod/Respawn/Weltwechsel/Disconnect | Zustand wird zurückgesetzt, kein Crash |

---

## 8. Architektur und Dateien

```
src/main/java/dev/tridentassist/
├── TridentAssistClient.java      Client-Entrypoint, Keybindings, Tick-Event, HUD-Registrierung
├── AssistController.java         Zustandsmaschine für Erkennung, Ladevorgang und Release
├── TridentAssistConfig.java      JSON-Konfiguration (Gson), Modus und Schalter
├── TridentAssistConfigScreen.java Konfigurations-Screen (O), Buttons und Textfelder
├── TridentAssistHud.java         HUD-Element (Fabric HudElementRegistry)
└── mixin/
    ├── MinecraftMixin.java       unterdrückt den Vanilla-Auto-Release der eigenen Benutzung
    ├── LocalPlayerMixin.java     beobachtet das serverbestätigte Using-Flag
    └── LivingEntityAccessor.java Zugriff auf DATA_LIVING_ENTITY_FLAGS

src/main/resources/
├── fabric.mod.json
├── tridentassist.client.mixins.json
└── assets/tridentassist/lang/{en_us,de_de}.json
```

### Verwendete Mixins (alle clientseitig)

| Mixin | Ziel | Zweck |
|---|---|---|
| `MinecraftMixin` | `Minecraft#handleKeybinds()V`, Aufruf `MultiPlayerGameMode.releaseUsingItem(Player)V` | Verhindert den sofortigen Vanilla-Release, solange die Mod die Benutzung besitzt. Kein anderer Teil der Methode wird verändert. |
| `LocalPlayerMixin` | `LocalPlayer#onSyncedDataUpdated(EntityDataAccessor)V` (TAIL) | Liest das serverbestätigte Using-Flag und meldet es dem Controller. Rein beobachtend. |
| `LivingEntityAccessor` | `LivingEntity.DATA_LIVING_ENTITY_FLAGS` | Read-only-Zugriff auf das synchrone Flag. |

Weitere Mixins gibt es nicht. Es werden keine Pakete manuell erzeugt, keine Cooldowns
zurückgesetzt und keine Servervalidierungen umgangen.

### Ablauf pro Client-Tick

1. Kontext prüfen (Spieler, Welt, GUI, Tod, Spectator).
2. Serverbestätigtes Using-Flag auswerten.
3. Falls Server benutzt: Ladezeit ab Bestätigung messen; bei ≥ 10 (+ Margin) Release über
   `MultiPlayerGameMode.releaseUsingItem`.
4. Im Modus **Perfekt** nach dem Release auf das serverbestätigte Spin-Flag warten (mit
   20-Tick-Bestätigungs-Timeout). Der optionale Delay wird ab dem Release gerechnet und läuft
   parallel zum Spin; der nächste Use startet erst, wenn beide Bedingungen erfüllt sind.
5. Falls Server nicht benutzt: Hand wählen, Umgebung/Cooldown/Haltbarkeit prüfen, dann
   `MultiPlayerGameMode.useItem` aufrufen.
6. Auf Serverbestätigung warten; ohne Bestätigung nach 40 Ticks Backoff (20 → 200 Ticks).

---

## 9. Testplan

Die Tests sind so aufgebaut, dass lokal reproduzierbare Fälle klar von serverabhängigem
Verhalten getrennt sind. Empfohlen: Kreativmodus, `debug=true`, Singleplayer und ein eigener
Testserver.

### 9.1 Lokal reproduzierbar (Singleplayer)

| ID | Szenario | Aufbau | Erwartung |
|---|---|---|---|
| T1 | Sog-Dreizack im Wasser | Kreativ, Dreizack mit Sog, in ein Wasserbecken stellen, V an | Automatischer Einsatz; HUD zeigt ON; Log „release after 10 confirmed ticks“; keine weiteren Klicks nötig |
| T2 | Sog-Dreizack im Regen | Nach draußen, freie Sicht zum Himmel, `/weather rain`, V an | Wie T1; `isInRain` muss wahr sein (nicht unter einer Decke) |
| T3 | Dreizack ohne Sog | Dreizack ohne Sog in der Hand, V an | Kein Einsatz; Zustand „no riptide trident“; keine Pakete |
| T4 | Trocken | Sog-Dreizack, kein Wasser/Regen, V an | Kein Einsatz; Zustand „not in water or rain“ |
| T5 | Item-Cooldown aktiv | Nur mit Mod/Server, der einen Cooldown setzt (Vanilla-Dreizack hat keinen) | Kein `useItem`, solange `ItemCooldowns` aktiv; Zustand „item cooldown“ |
| T6 | Cooldown gerade abgelaufen | Wie T5, kurz vor Ablauf | Einsatz im ersten Tick nach Ablauf, ohne Dauerfeuer |
| T7 | Umschalten während des Ladens | V an, kurz vor dem Release V aus | Release wird gesendet, danach keine automatischen Eingaben mehr; HUD OFF |
| T8 | Handwechsel | Sog-Dreizack in die Nebenhand legen, V an | Einsatz aus der Nebenhand; Wechsel während des Ladens beendet die Benutzung sauber |
| T9 | Deaktivieren während eines Versuchs | V an, direkt nach dem Start V aus | Kein weiterer automatischer `useItem`/Release; Log „deaktiviert … beendet“ |
| T10 | Haltbarkeitsschutz | Dreizack auf 25 Resthaltbarkeit | Assistent deaktiviert sich automatisch, Action-Bar-Meldung, HUD OFF; erneutes V bleibt OFF |
| T16 | Verzögerung in Sekunden | `repeatDelay=2`, `repeatDelayUnit="seconds"`, im Wasser | Nächster automatischer Einsatz erst nach ca. 2 s (40 Ticks) plus Ladezeit |
| T17 | Verzögerung in Ticks | `repeatDelay=40`, `repeatDelayUnit="ticks"`, im Wasser | Nächster automatischer Einsatz erst nach ca. 40 Ticks plus Ladezeit |
| T18 | Konfigurations-Screen | **O** drücken | Screen öffnet, Status und 6 Zeilen sichtbar; Esc/Fertig schließt ohne Crash |
| T19 | Modus Perfekt | `mode="PERFECT"`, im Wasser, Assist an | Nächster Einsatz erst nach Spin-Ende (ca. 20 Ticks) plus 10 Ticks Laden; kein Versuch während des Spins |
| T20 | Modus Spam | `mode="SPAM"`, im Wasser, Assist an | Nächster Ladevorgang direkt nach dem Release; ca. 10 Ticks bis zum nächsten Release, kein Extra-Delay |
| T21 | Delay-Toggle | Im Screen **Zusatz-Delay** aus, dann an | Aus: nur Spin-Ende; an: Wartezeit ab Release, nächster Use nach dem späteren von Spin-Ende und Delay |
| T22 | Einheitenwechsel | Im Screen 40 Ticks eintragen, Einheit auf Sekunden | Feld zeigt 2; Effektivwert bleibt 40 Ticks; zurück auf Ticks zeigt wieder 40 |
| T23 | Schutz-Toggle | Im Screen Schutz aus, Dreizack auf 20 Resthaltbarkeit | Keine automatische Deaktivierung, solange Schutz aus ist; nach Einschalten deaktiviert der nächste Tick |
| T24 | Schwellwert bearbeiten | Im Screen **Abschalten bei** auf 30, Dreizack auf 30 | Assistent deaktiviert sich, Action-Bar-Meldung, HUD OFF |
| T25 | Persistenz | Im Screen Modus/Delay/Schwelle ändern, Spiel beenden, neu starten | Werte stehen in `config/trident-cooldown-assist.json` und sind im Screen wieder sichtbar |
| T11 | Tod/Respawn | Während des Ladens sterben und respawnen | Kein Crash, Zustand zurückgesetzt; nach Respawn mit V an wieder bereit |
| T12 | Weltwechsel/Disconnect | Welt verlassen, andere Welt betreten | Kein Crash, kein Release in die alte Welt; Zustand zurückgesetzt |
| T13 | Statusanzeige | `showStatus=false`, Spiel neu starten | Keine HUD-Zeile, Assist funktioniert weiter |
| T14 | Auto-Enable | `autoEnableOnStart=true`, Spiel neu starten | HUD zeigt ON ohne Tastendruck; Standard bleibt AUS |
| T15 | Debug | `debug=true` | Zusätzliche HUD-Zeile und `[debug]`-Logs; ohne Debug keine zusätzlichen Logs |

### 9.2 Serverabhängig

| ID | Szenario | Erwartung |
|---|---|---|
| S1 | Normaler Multiplayer-Server, Wasser/Regen | Einsatz wird serverbestätigt ausgelöst; Release nach 10 bestätigten Ticks; keine Client-Fehler |
| S2 | Hoher Ping (100–300 ms) | Release erfolgt weiterhin; ggf. `releaseMarginTicks=1–3` setzen, falls der Server ablehnt |
| S3 | Server mit starkem Tick-Lag | Ohne Margin können Releases abgelehnt werden; Mod backofft und wiederholt, kein Spam. Mit Margin robuster. |
| S4 | Server/Plugin verändert Sog-Regeln | Kein Crash; die Mod beendet die Benutzung und versucht es erneut, solange die Vanilla-Bedingungen clientseitig erfüllt sind. Bei ausbleibender Serverbestätigung eines Use greift exponentielles Backoff. |
| S5 | Server setzt eigene Item-Cooldowns | Mod respektiert `ItemCooldowns`, solange der Client sie kennt; unbekannte Server-Cooldowns können nicht vorab erkannt werden (siehe Abschnitt 10) |
| S6 | Anti-Cheat/Server verbietet automatische Eingaben | Mod umgeht keine Servervalidierung, kann aber von Regeln/Plugins abgelehnt werden; das ist kein Bug der Mod |

### 9.3 Beobachtung

- HUD mit `debug=true`: Zustand, bestätigte Ladezeit, Server-Flag, nächster Versuch.
- `logs/latest.log`: Zustandswechsel und Backoffs.
- Optional Serverseite: `mspt`, Plugins, Cooldown-Meldungen.

### 9.4 Trennung der Aussagekraft

- **Lokal reproduzierbar:** Erkennung, Umgebungsprüfung, Handwechsel, HUD, Konfiguration,
  Deaktivierung, Tod/Respawn, Build und Clientstart.
- **Serverabhängig:** tatsächliche Annahme des Releases, Latenz, Tick-Lag, Plugins,
  Anti-Cheat, abweichende Cooldowns. Der durchgeführte In-Game-Test deckt davon nur den
  integrierten Singleplayer-Server ab; echte Netzwerklatenz und Plugins bleiben offen.

### 9.5 Durchgeführter In-Game-Test (28.10.2026, Version 1.0.0)

- Umgebung: Dev-Client, Minecraft 26.1.2, Fabric Loader 0.20.1, Fabric API 0.155.3+26.1.2,
  Java 25, flache Testwelt, keine weiteren Mods, Sog III.
- Trocken: 0 Use-Versuche in 60 Ticks.
- Wasser: 3 von 3 Releases angenommen, jeweils nach **10 serverbestätigten Lade-Ticks**.
- Regen: 3 von 3 Releases angenommen, jeweils nach **10 serverbestätigten Lade-Ticks**.
- Reject: ein Release wurde durch serverseitig entferntes Wasser abgelehnt (kein Spin-Flag);
  nach Wiederherstellung wurde der nächste Release wieder angenommen.
- Kein zusätzlicher Use zwischen den Releases; ein Use pro Release.
- Messmethode, Rohprotokoll und Einschränkungen: [test-results/TESTRESULTS.md](test-results/TESTRESULTS.md).

### 9.6 Loader-0.19.5-Test (28.10.2026)

- Fabric Meta listet Loader **0.19.5** als kompatibel für 26.1.2 (Profil-JSON: HTTP 200).
- `fabric.mod.json` verlangt jetzt `fabricloader >=0.19.5` statt `>=0.20.1`.
- Dev-Client mit Loader 0.19.5: `Loading Minecraft 26.1.2 with Fabric Loader 0.19.5`,
  Fabric API 0.155.3+26.1.2 geladen, `tridentassist 1.2.0` geladen, Client-Entrypoint
  ausgeführt, keine Mod-/Mixin-/Abhängigkeitsfehler.
- Der Gameplay-Test aus 9.5 lief auf Loader 0.20.1; der 0.19.5-Test prüft Start und Laden.

### 9.7 Konfigurations-Screen-Test (28.10.2026, Version 1.2.0)

- Dev-Client mit Fabric Loader 0.19.5, Minecraft 26.1.2, Fabric API 0.155.3+26.1.2.
- Screen per Harness geöffnet: `TridentAssistConfigScreen` initialisiert, **8 Widgets**
  (Automatik, Modus, Delay, Delay-Feld, Einheit, Schutz, Haltbarkeitsfeld, Fertig).
- Delay-Feld `45` (Ticks) → Einheitenwechsel auf Sekunden → Feld `2.25`; Effektivwert 45 Ticks.
- Haltbarkeitsfeld `30` übernommen; Schutz blieb aktiv.
- Button-Callbacks geprüft: Modus Perfekt ↔ Spam, Delay-Schalter mit Feld-Aktivierung,
  Schutz-Schalter mit Feld-Aktivierung, Assist-Button AN/AUS. Beim Tippen von `0` bleibt das
  Haltbarkeitsfeld editierbar; erst beim Übernehmen wird der Schutz aus.
- Screen geschlossen; Config geschrieben und mit `mode=PERFECT`, `delayEnabled=true`,
  `repeatDelay=2.5`, `repeatDelayUnit=seconds`, `durabilityProtection=true`,
  `minDurability=30` wieder eingelesen.
- Kein Crash, keine Mod-/Mixin-/GUI-Fehler im Log. Rohauszug:
  [test-results/ui-smoke-1.2.0.log](test-results/ui-smoke-1.2.0.log). Dieser Test prüft Screen,
  Feldverarbeitung, Einheitenumrechnung, Buttons und Persistenz; er prüft nicht das Gameplay der
  beiden Modi.

### 9.8 Gameplay-Messung 1.2.0: Modi und Haltbarkeit (28.10.2026)

- Umgebung: Dev-Client, Minecraft 26.1.2, Fabric Loader 0.19.5, Fabric API 0.155.3+26.1.2,
  Java 25, integrierter Singleplayer-Server, flache Testwelt, geschlossener 3x3-Wasserschacht
  (y=100..171), Sog III, Kreativmodus, keine weiteren Mods.
- Ein temporärer Harness steuerte den Controller über dieselbe API wie **V** und baute die Arena
  serverseitig auf; er ist nicht im Release-JAR enthalten.
- **Release-Tick** = Client-Tick, in dem der Controller `releaseUsingItem` sendet.
  **Lade-Ticks** = serverbestätigte Ticks seit dem Using-Flag. **Abstand** = Client-Ticks
  zwischen zwei Releases.
- Konfiguration: `perfect0` = `PERFECT`, Delay an, 0 Ticks; `perfect40` = `PERFECT`, Delay an,
  40 Ticks; `spam` = `SPAM`, Delay aus, `repeatDelay=40` (wird im Spam-Modus ignoriert).

| Lauf | Releases | Use-Versuche | Abstände (Ticks) | Mittel | Lade-Ticks je Release |
|---|---:|---:|---|---:|---|
| Perfekt, 0 Delay | 3 | 3 | 31, 31 | **31,0** | 10, 10, 10 |
| Perfekt, 40 Ticks Delay | 3 | 3 | 50, 50 | **50,0** | 10, 10, 10 |
| Spam | 3 | 3 | 11, 11 | **11,0** | 10, 10, 10 |

- **Perfekt, 0 Delay:** Der nächste Use begann nach dem serverbestätigten Spin-Ende (19–20
  Ticks beobachtet); daraus folgen 20 Ticks Spin + 10 Ticks Laden + 1 Beobachtungstakt ≈ 31.
  Es gab keinen Use während des Spins.
- **Perfekt, 40 Ticks Delay:** Der Spin endete nach 20 Ticks, der nächste Use begann aber erst
  40 Ticks nach dem Release; der nächste Release folgte 50 Ticks nach dem vorherigen. Das
  bestätigt: Der Delay wird **ab dem Release** gerechnet und läuft parallel zum Spin, nicht
  additiv danach.
- **Spam:** Der nächste Use begann 1 Tick nach dem Release, der nächste Release nach 11 Ticks.
  Der Server akzeptierte den neuen Ladevorgang während des laufenden Spins; das Spin-Flag blieb
  aktiv. Das ist der normale Vanilla-Use-Pfad, kein Paket-Bypass.
- In allen drei Läufen entsprach die Zahl der Use-Versuche genau der Zahl der Releases; es gab
  keinen zusätzlichen Use, keinen Backoff und keine lokale Ablehnung.

**Haltbarkeits-Schutz:**

- Start mit 26 Resthaltbarkeit. Während eines automatischen Ladevorgangs bei Lade-Tick 5 wurde
  die Resthaltbarkeit serverseitig auf **25** gesetzt.
- Der Controller deaktivierte den Assistenten **1 Tick später**; `useAttempts` blieb bei 10,
  `releaseCount` blieb bei 9, es wurde kein Sog-Release ausgelöst. Zustand:
  `breaking protection (25 durability)`.
- Ein erneutes **V** bei 25 blieb aus (`enabled=false`). Nach Reparatur auf 26 ließ sich der
  Assistent wieder einschalten (`enabled=true`).
- Die Action-Bar-Meldung wird gesetzt; sichtbar geprüft wurde der Zustand über Controller-Log
  und HUD-Zustand, nicht per Screenshot.

**Aussagekraft:** Die ersten beiden Releases jedes Laufs zeigten das server-synchronisierte
Spin-Flag. Nach dem dritten Release wurde der jeweilige Lauf sofort beendet, daher wurde dessen
Annahme nicht mehr abgewartet. Es gab jedoch keine Backoff- oder Ablehnungsmeldung. Die Messung
lief auf einem integrierten Singleplayer-Server; echte Netzwerklatenz, Plugins, Anti-Cheat und
dedizierte Server bleiben offen. Rohprotokoll:
[test-results/ingame-modes-1.2.0.log](test-results/ingame-modes-1.2.0.log).

---

## 10. Grenzen und Einschränkungen

1. **Kein serverbestätigtes „bereit“-Paket.** Der Client kennt nur das synchronisierte
   Using-Flag, nicht die exakte verbleibende Ladezeit auf dem Server. Die Mod zählt daher
   Client-Ticks ab der Serverbestätigung. Das ist auf einem stabilen Server korrekt; bei
   Server-Tick-Lag kann der Server weniger Ticks gezählt haben. Dagegen hilft
   `releaseMarginTicks`.
2. **Der 20-Tick-Spin ist kein Item-Cooldown.** Vanilla setzt für den Dreizack keinen
   `ItemCooldowns`-Eintrag. Der Modus **Perfekt** behandelt das serverbestätigte Spin-Ende
   trotzdem als Wartegate, weil ein neuer Ladevorgang während des Spins je nach Server/Plugin
   abgelehnt werden kann. Der Modus **Spam** startet dagegen sofort nach dem Release neu. Beide
   Modi benutzen ausschließlich den normalen Use-Pfad; es gibt keinen Cooldown-Reset und keinen
   Bypass.
3. **Wetter/Umgebung sind clientseitig.** `isInWaterOrRain()` wird lokal ausgewertet. Wenn der
   Server eine andere Sicht auf Wetter oder Position hat, kann er den Release ablehnen. Die Mod
   erkennt das nicht direkt; sie beendet die Benutzung, wenn der Server sie beendet, und
   versucht es erneut, solange die Client-Bedingungen erfüllt sind.
4. **Unbekannte Server-Cooldowns.** Der Client kennt nur Cooldowns, die ihm über das Spiel
   mitgeteilt werden. Ein serverseitiges Plugin kann einen Cooldown haben, den der Client nicht
   sieht; dann kann ein Versuch abgelehnt werden.
5. **Haltbarkeit.** Jeder erfolgreiche Sog-Einsatz kostet 1 Haltbarkeit. Der Haltbarkeits-Schutz
   deaktiviert den Assistenten bei ≤ `minDurability` (Standard 25) Resthaltbarkeit, sofern
   `durabilityProtection=true` ist. Mit `minDurability=0` verhindert zusätzlich
   `nextDamageWillBreak()` den allerletzten Einsatz.
6. **Gameplay-Test nur im integrierten Singleplayer-Server.** Ein Lauf mit Sog III in Wasser
   und Regen, eine Trocken-Kontrolle und ein serverseitiger Reject wurden durchgeführt (siehe
   [test-results/TESTRESULTS.md](test-results/TESTRESULTS.md)). Nicht getestet: dedizierter
   Server, echte Netzwerklatenz, Plugins, Anti-Cheat und Multiplayer. Die Aussagen zur
   Spielmechanik stammen aus dem decompilierten 26.1.2-Code und wurden durch diesen Lauf
   bestätigt, nicht aus einem Multiplayer-Test.

---

## 11. Lizenz

MIT – siehe [LICENSE](LICENSE).

Kein offizielles Minecraft-Produkt. Nicht von Mojang oder Microsoft genehmigt oder mit ihnen
verbunden.
