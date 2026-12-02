# Design-Spec WA Remake (Phase 2) – für die Compose-Umsetzung

Referenz zum Anklicken: `design/entwurf.html` (online: https://claude.ai/artifact/TcL6CW9EWPFbdU9KjqycNE, Version 3).
Bei Unklarheiten gilt der Entwurf. Entscheidungen und Feedback des Users: `vault/04 Design.md`.

## 1. Grundsätze
- **Nur dunkel.** Kein helles Theme.
- Ruhige Listen, Glas nur auf **schwebenden** Elementen (Navi-Pille, Eingabeleiste, runde Knöpfe, Chat-Kopf, Verbunden-Pill, Popover).
- Startbildschirm minimal: **Profilbild + Name**, sonst nichts. Keine letzte Nachricht, keine Uhrzeit, keine Suchleiste, kein „Archiviert“, keine „Drittanbieter-Chats“, kein Kamera-/Drei-Punkte-Menü, kein FAB/Meta-AI-Knopf.
- Material-3 als Unterbau ist okay, aber Farben/Formen/Typo kommen aus diesem Spec.

## 2. Farben (Tokens)
| Token | Wert | Verwendung |
|---|---|---|
| bg | `#0A0B0D` | App-Hintergrund |
| fg | `#F3F4F6` | Haupttext |
| fg2 | fg @ 66 % | Nebentext (online-Status, Zeiten im Header) |
| fg3 | fg @ 52 % | Labels, Chevrons, Zeit über Nachrichten |
| line | Weiß @ 8 % | Trennlinien in Karten |
| line2 | Weiß @ 13 % | Glas-Rand, Pin-Gruppen-Rand |
| onAccent | `#0B0C0E` | Text/Icon auf Akzent oder Weiß |
| ok | `#5AD17F` | „Verbunden“-Punkt |
| danger | `#FF7A7A` | verpasster Anruf, Abmelden |
| bubbleThem | Weiß @ 8 % (+ leichter Blur, wenn günstig) | fremde Nachricht |
| bubbleMe | Akzent 30 % gemischt mit `#16181C` | eigene Nachricht |
| card | Weiß @ 4,5 %, Rand line | Einstellungs-Karten |

**Akzentfarben** (wählbar, Standard Minze): Minze `#7FE3B6`, Eisblau `#8EC5FF`, Amethyst `#C3A2FF`, Koralle `#FF9D86`, Sonne `#FFD36E`, Mono `#E9EAEC`.

**Hintergrund-Schimmer** (Haupt-Screens): radialer Verlauf oben links, Akzent @ 20 % → transparent (ca. 110 % × 45 %, Zentrum 15 % / −5 %).

**Chat-Hintergrund** (wenn „Chat-Farbe aus Profilbild“ an): Farbton `h` = dominante Farbe des Profilbilds (androidx.palette, vibrant → muted → dominant). Ebene 1: radial oben mittig `hsl(h, 65 %, 40 %) @ 95 %` → transparent (130 % × 55 %). Ebene 2: linear von `hsl(h, 40 %, 17 %)` oben nach bg bei 62 % Höhe. Ohne Bild: Farbton aus Hash des Namens.

## 3. Typografie
- Überschriften: **Plus Jakarta Sans** ExtraBold (800), 34 sp, letterSpacing −0,02 em, lineHeight 1,1. Login-Titel 38 sp.
- Text: **DM Sans** (variabel `res/font/dm_sans.ttf`, OFL, opsz 14) 400/500/600. Basis 15 sp.
- Zeiten/Zahlen/Code: **Inter** mit `tnum` (DM Sans hat kein `tnum`).
- Fonts als `res/font` bündeln (keine Netzwerk-Fonts).

| Rolle | Größe | Gewicht |
|---|---|---|
| Chatname (ungelesen) | 17 sp | 600 |
| Chatname (gelesen) | 17 sp | 500, fg @ 86 % |
| Nachricht | 15 sp, lineHeight 1,4 | 400 |
| Zeit/Name über Nachricht | 12 sp Inter (Name 12,5 sp/600 DM Sans) | 500 |
| Kopf-Name im Chat | 16 sp | 600 |
| Abschnitts-Label | 12 sp, GROSS, letterSpacing 0,08 em, fg3 | 600 |
| Nav-Label | 10,5 sp | 500 |
| Zeiten/Zahlen/Code | Inter, `fontFeatureSettings = "tnum"` | |

## 4. Formen, Radien, Abstände
- **Profilbilder: abgerundetes Quadrat, Radius 30 %** (`RoundedCornerShape(30)`), für Personen UND Gruppen (User-Wunsch). Fallback ohne Bild: Verlauf aus 2 Farbtönen (Hash des Namens) + Initiale.
- Größen: Liste 58 dp, Chat-Kopf 40 dp, Status 52 dp, Einstellungen-Profil 56 dp.
- Radien: Pill = voll rund; Karte 22 dp; Blase 20 dp; Foto in Blase 16 dp (Blase 4 dp Innenabstand); Pin-Gruppe außen 26 dp, Zeilen darin 22 dp (**innen = außen − Padding**).
- Abstands-Raster: 4 / 8 / 12 / 16 / 20 / 24 dp.
- Listenzeile: Padding 10 dp vertikal / 12 dp horizontal, Abstand Bild↔Name 16 dp, Liste 8 dp Seitenrand, unten 130 dp Platz für die Navi-Pille.
- Seitenränder der Überschrift 20 dp.

## 5. Glas
| Parameter | Standard | Einstellbar |
|---|---|---|
| Tönung | RGB(38, 40, 46) | – |
| Deckkraft | **15 %** | 5–90 % (Regler „Glas-Deckkraft“) |
| Unschärfe | 22 dp | 0–40 dp (Regler „Glas-Unschärfe“) |
| Sättigung | 170 % | – |
| Rand | 1 dp Weiß @ 13 % | – |
| Lichtkante | innen oben 1 dp Weiß @ 7 % | – |
| Schatten | 0/12 dp, Blur 30 dp, Schwarz @ 35 % | – |

Umsetzung: Hintergrund-Blur hinter schwebenden Elementen mit **Haze** (`dev.chrisbanes.haze`) oder `RenderEffect`. Das Popover nutzt mindestens 70 % Deckkraft (Lesbarkeit).

## 6. Screens & Verhalten
**Navi-Pille unten** (schwebend, 14 dp Seitenrand, 16 dp über unten, Höhe 68 dp, 6 dp Innenabstand): Chats · Gruppen · Anrufe · Status · Ich (= Einstellungen). Aktiver Tab: Akzent-Text/Icon + Indikator (Akzent @ 18 %) als **ein** wanderndes Element.

**Chats:** Titel „Chats“ + Glas-Pill „● Verbunden“ rechts (zeigt echten Verbindungsstatus wie bisher). **Nur Einzelchats.** Angeheftete Chats oben in einer gemeinsamen Gruppe mit grauem Rand (line2), Trennlinie dazwischen. Ungelesen = **leuchtender, pulsierender Akzent-Punkt** rechts (10 dp, Glow 12 dp, Puls 2,2 s: Scale 1 → 0,72, Alpha 1 → 0,65).

**Gruppen:** nur Gruppen, unter dem Namen die Mitglieder (13 sp, fg3).

**Anrufe:** Name, darunter Pfeil (rein/raus, verpasst = danger) + Zeitpunkt; rechts runder Glas-Anrufknopf. (Funktion später.)

**Status:** **kein eigener Status.** Abschnitte „Neu“ (Akzent-Ring) und „Gesehen“ (grauer Ring); Ring folgt der Bildform.

**Ich / Einstellungen:** Profil-Karte; Darstellung: Akzentfarbe (6 Kreise), Glas-Deckkraft, Glas-Unschärfe, Schalter „Chat-Farbe aus Profilbild“ (Standard an); Chats: Suchen, Archiviert (Anzahl), Drittanbieter-Chats; Benachrichtigungen; Verbindung: Status + Abmelden. Einstellungen in DataStore speichern. **Alle Anpassungen genau so übernehmen** (User-Wunsch).

**Chat:** schwebender Kopf: Glas-Zurück (44 dp), Glas-Pill mit Bild + Name + online/zuletzt online, Glas-Anrufknopf. Nachrichten:
- **Zeit und Gelesen-Haken stehen ÜBER der Nachricht** (wie Discord), links bei fremden, rechts bei eigenen. In Gruppen davor der Name in eigener Farbe. Neue Kopfzeile, wenn Absender, Gruppen-Autor oder Minute wechselt; sonst teilen sich Nachrichten eine Zeile.
- **Blöcke:** Kopfzeile nur bei Wechsel von Absender, Tag oder Minute. **Keine Haken.** Lesestatus eigener Nachrichten = **Unterstrich unter der Zeit, der sich füllt** (Variante A): ausstehend gepunktet/leise · gesendet ⅓ grau · zugestellt ⅔ grau · gelesen voll in Akzent · Gruppe teilweise gelesen: grauer Strich + Akzentanteil = Anteil der Leser · Fehler: rote Welle, Zeit rot + „Erneut senden“ (auch ausstehend > 90 s). Füllen animiert 420 ms easeOut. Neuester eigener Block 2 dp und volle Deckkraft, ältere 1,5 dp bei 55 %.
- **Gruppen:** Name in fester Farbe pro Mitglied (Hash der Nummer, 10 Töne, HSL s 75 %, l 72 %), davor Squircle-Avatar 24 dp (Platzhalter-Buchstabe in Namensfarbe), nur am Blockanfang. Eigene Blöcke ohne Name/Avatar. Lesestrich „zugestellt/gelesen“ erst voll, wenn **alle** anderen Mitglieder es sind (Baileys `message-receipt.update`, Tabelle `receipts`).
- **Tippen auf die Blase** → Detailzeile darunter: genaue Zeit (Wochentag, Datum, hh:mm:ss), bei eigenen Gruppennachrichten „Gelesen von …“ (mit Uhrzeit) und „Zugestellt: …“.
- **Einstellung „Zeit in der Blase“** (Telegram-Stil, aus per Standard): keine Kopfzeile bei Einzelchats/eigenen Blöcken, Zeit 11 sp unten rechts in jeder Blase, bei eigenen mit Lesestrich darunter; in Gruppen bleibt die Kopfzeile mit Avatar + Name.
- Blasen ohne Zipfel, max. 78 % Breite, Padding 9/14 dp, 4 dp Abstand, 12 dp vor neuer Kopfzeile.
- **Sprachnachricht:** weißer runder Play-Knopf 38 dp (Dreieck optisch 1 dp nach rechts), Wellenform aus ~30 Balken (gespielt weiß, Rest Weiß @ 32 %), Restzeit rechts.
- **Foto:** 4:3, Radius 16, optional Bildunterschrift darunter.
- System-Hinweise (Datum, E2E) als kleine Pill mittig, Schwarz @ 28 %.
- **Eingabeleiste** schwebend: Glas-Pill 54 dp mit Plus-Knopf (42 dp) + Textfeld; daneben runder Akzent-Knopf 54 dp: Mikro ↔ Senden je nach Text.
- **Plus-Menü:** Glas-Popover über dem Plus: Foto & Video, Kamera, Dokument, Standort.

**Login:** (1) „Mit WhatsApp verbinden“, Nummernfeld (Glas, +49), weißer Pill-Knopf „Code anfordern“ (zeigt Ladezustand). (2) „Dein Code“: 8 Zeichen in Kästchen (36×52 dp, Radius 14) als 4 + 4 mit Strich, „Code kopieren“, 3 nummerierte Schritte, „Warte auf Bestätigung …“. (3) Haken-Kreis + „Verbunden“ → „Zu den Chats“. Danach Liste kurz als **Skeleton** (graue Zeilen mit Schimmer), bis Chats geladen sind.

## 7. Bewegung (nach „20 Ways to Make Beautiful AI Animations“)
Easing: `easeOut = CubicBezierEasing(.23f,1f,.32f,1f)`, `easeIn = (.5f,0f,.75f,0f)`, `easeInOut = (.65f,0f,.35f,1f)`. Eintritt 240 ms, Austritt 190 ms (≈ 20 % kürzer). **Kein Federn/Bounce.** Systemeinstellung „Animationen aus“ respektieren.

| Wo | Was |
|---|---|
| Jeder Knopf/Zeile | Scale 0,97 beim Drücken, 140 ms easeOut |
| Listen beim Erscheinen | Zeilen 30 ms versetzt (max. 12), von 8 dp unten + Fade, 280 ms easeOut |
| Chat öffnen | Nachrichten der letzten 10 versetzt 28 ms; Screens überblenden (alt/neu gleichzeitig, neu von Scale 0,985) |
| Chat öffnen/schließen | **Profilbild als Shared Element** Liste ↔ Chat-Kopf (`SharedTransitionLayout`), 320 ms easeInOut |
| Navi-Indikator | gleitet 320 ms easeInOut, streckt sich unterwegs auf ScaleX 1,12 |
| Schalter | Knopf gleitet 240 ms easeInOut und wird dabei ~12 % breiter |
| Plus-Popover | 200 ms easeOut ab Scale 0,95, Ursprung = Plus-Knopf; zu 160 ms easeIn zurück hinein; Plus dreht 45° |
| Mikro ↔ Senden, Play ↔ Pause | Crossfade + Scale 0,6 + Blur 4 dp, 180 ms |
| Gesendete Nachricht | kommt aus Richtung Senden-Knopf (Scale 0,95, +10/+14 dp), 260 ms; Haken pulsieren 1 → 1,35 → 1 (520 ms, 380 ms verzögert) |
| Akzentfarbe ändern | neue Farbe breitet sich als Kreis-Maske vom angetippten Farbkreis aus, 520 ms easeOut |
| Login-Erfolg | Haken zeichnet sich (360 ms), Ring läuft nach außen aus (Scale 1 → 1,6, Fade, 900 ms) |
| Code-Kästchen | 30 ms versetzt einblenden |
| Ungelesen-Punkt | Puls 2,2 s endlos (siehe oben) |

## 8. Komponenten-Liste
`GlassSurface` · `GlassIconButton` · `ConnectionPill` · `GlassNavBar` (mit wanderndem Indikator) · `Avatar` (Squircle 30 %, Fallback-Verlauf) · `ChatRow` · `PinnedGroup` · `UnreadDot` · `SectionLabel` · `SkeletonRow` · `ChatHeader` · `MessageHeader` (Zeit/Haken/Name) · `TextBubble` · `VoiceBubble` (Wellenform) · `PhotoBubble` · `SystemPill` · `InputBar` (mit Icon-Crossfade) · `AttachmentPopover` · `SettingsCard` / `SettingsRow` / `SettingsSlider` / `SettingsToggle` / `AccentSwatches` · `LoginNumber` / `LoginCode` / `LoginSuccess` · `CallRow` · `StatusRow`.

## 9. Nicht Teil von Phase 2
Anrufe, Status-Ansehen, Suche, Archiv, Drittanbieter-Chats, Plus-Menü-Aktionen sind im Entwurf nur Optik. Funktion je nach Plan des Organisators.
