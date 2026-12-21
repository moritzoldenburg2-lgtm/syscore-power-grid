---
trigger: always_on
description: Verbindliche Design-Erweiterung für das Add-on SysCore Power & Grid (Spannungscodes, 3D-Silhouetten, HMI-Widgets, Effekte & Audio).
---

# SysCore: Power & Grid — Add-on Design System

Diese Datei ergänzt die Master-Spezifikation `.agents/rules/design-system.md` für das Add-on **SysCore: Power & Grid** (Minecraft Java 26.1.2 / NeoForge 26.1.2).  
**Vererbungsregel:** Alle Master-Tokens (`Industrial Slate`, `1px`-Micro-Fase, JAPPA-Shading ohne `#000000`, 3-Achsen-System, Zero-Emoji-Typografie, Zero-BER-Standard) bleiben zu 100 % verbindlich und dürfen hierdurch niemals überschrieben werden.

---

## 1. Add-on-Signatur & Spannungs-Farbcodes

**Grundregel:** 80–85 % jeder Block-, Maschinen- und Multiblock-Textur bleiben im Industrial Slate (`#333D4D` / `#414D61`). Spannungsfarben erscheinen **ausschließlich** an definierten Funktionsmerkmalen: Kabelmäntel (in Core-`cable_tray`), `2px`-Header-Banderole an Schaltschränken, Isolator-Markierungsringe an Durchführungen (Bushings) und HMI-Badges.

### A. Power-&-Grid-Signatur
- **Add-on-Akzent:** Industrie-Amber (`#E0A82E`) für `1px`-Controller-Zierleisten, Header-Linien und Typenschild-Akzentpunkte.
- **HV-Warnkante (`>= 20 kV`):** `2px` diagonal gestreifte Warnkante an HV-Schaltfeld-Sockeln und Trafo-Gefahrenzonen ausschließlich aus `BORDER_DEEP` (`#191F28`) + `#E0A82E` (**niemals** `#000000`).

### B. Verbindliche Spannungs-Farbcodes (6 Hauptebenen + 48V Exot, kein 120V)
Alle Farben entsprechen `VoltageTier.accentColorRgb()` aus `de.mts.syscore.api.power.VoltageTier`:

| Spannungsebene | Power Tier | Basis-Hex | Visuelle Differenzierung |
| :--- | :---: | :---: | :--- |
| **`48V` (Exot)** | Lokal | `#8A6BA8` | Nur `1px`-Kennlinie an der lokalen 48V-USV; **kein** Verteilnetz |
| **`230V AC` (IT-Brücke)** | `PT1` | `#C87A42` | Standard-Werkstattkabel; dedizierte IT-/USV-Abgänge kombinieren `#C87A42` + `#3B8DF8` |
| **`600V 3P AC`** | `PT2` | `#3B9E9C` | 3-Phasen-Werkhallennetz |
| **`1 kV LV`** | `PT3` | `#D6A832` | Erste Industrieschiene, geschirmter Mantel |
| **`20 kV MV` / `Heavy`** | `PT4` / `PT5` | `#D96B27` | `PT5`-Hochstromkabel: `1px` breiter + **Doppel-Streifen** (`#F0A050`) |
| **`110 kV HV`** | `PT6` | `#C93B3B` | Schwerer Endverschluss mit Keramik-Rippen |
| **`380 kV EHV` / `Ultra`** | `PT7` / `PT8` | `#DDE5EE` | Porzellan-Silberweiß + tiefroter Signalring (`#B82E2E`); `PT8` mit **Doppel-Ring** |

### C. Universelle Status-LEDs & LOTO-Optik (`BlockState`-basiert)
- **Status-LED (`2x2 px`, emissiv):** `OFF/IDLE` = `#5B6B85` | `ONLINE/SYNC` = `#36B34E` | `SYNCING/OVERLOAD/RIDE-THROUGH` = `#E0A82E` | `TRIP/LOCKOUT/ESTOP` = `#E54845`.
- **LOTO-Sperre (`LOTO_LOCKED = true`):** Physisch sichtbares, `3x4 px` großes **gelb-rotes Vorhängeschloss** (`#E0A82E` / `#E54845`) direkt über dem Schalterhebel oder Schaltschrank-Türgriff.

---

## 2. 3D-Formensprache & Block-Silhouetten

### A. Schaltschränke, Klemmmodule & Optionale Türen
- **Bautiefe:** `HALF_BLOCK_LV` (`<= 1 kV`, `z = 8..16`, bündig an der Rückwand) vs. `FULL_BLOCK_HV` (`>= 20 kV`, `z = 0..16`, Vollblock mit HV-Warn-Sockelkante).
- **Connected-Busbar (`CONNECTED_BUS`):** Benachbarte Felder derselben Spannungsebene verschmelzen über `SINGLE`, `LEFT`, `CENTER`, `RIGHT` zu einer durchgehenden Schaltanlagen-Front mit durchlaufendem `2px`-Spannungsband.
- **Schalterstellung (`BREAKER_POSITION`):** Mechanischer Hebel zeigt `OPEN`, `CLOSED` und eine echte **45°-Mittelstellung** bei `TRIPPED`.
- **Klemmmodule (Klasse 2, 16x16 Items):** Keine 19"-Server-Blades. LV-Module sind präzise **DIN-Hutschienen-Reihenklemmen** (Slate-Gehäuse + Messingschraube + Funktions-Farbclip); HV-Module sind schwere **Vakuum-/SF6-Schaltkassetten** mit sichtbaren Kupfer-Kontaktzungen.
- **Optionale Schaltschrank-Türen (`small` 1x1 / `tall` 1x2; `solid` / `windowed`):**
  - `solid`: Industrial-Slate-Türblatt mit `1px`-Micro-Fase, Drehriegel-Griff und `2x2 px` LED-Lichtleiter.
  - `windowed`: Slate-Rahmen mit abgedunkeltem Sicherheitsglas (`#191F28` + feine diagonale Spiegelkante).
  - An `HALF_BLOCK_LV` sitzt die Tür im selben Block (`z = 6..8`); an `FULL_BLOCK_HV` als `2px` dünner Block direkt davor (`z = 14..16`, automatischer Links-/Rechts-Anschlag bei Doppelfeldern).

### B. Transformatoren & Umspannwerke
- **Ölkessel (`transformer_tank_casing`):** Mattes, kachelruhiges Öl-Slate (`#2B3340`) mit dezenten Schweißnaht-/Bolzen-Rändern.
- **Kühlradiatoren (`transformer_radiator`):** Profilierte 3D-Voxel-Lamellen (`10–12 px` Tiefe), niemals glatte Textur-Würfel.
- **Ausdehnungsgefäß (`transformer_conservator`):** Horizontaler, 90° zur Front gedrehter gefaster Achteck-Zylinder (`12x12 px`) mit Glas-Ölstandsauge an der Stirnseite.
- **Spannungs-skalierte Durchführungen (`transformer_bushing_<voltage>`):**
  - `230V / 600V`: `6 px` hohe Gummi-/Keramik-Stutzen.
  - `1 kV / 20 kV`: `10–12 px` hohe gerippte Silikon-Isolatoren.
  - `110 kV / 380 kV`: `14–16 px` hohe, schlanke **Porzellan-Schirmisolatoren** (`#D5DCE4` mit tiefen Schattenrillen und Metallkappe).

### C. Speicher, Generatoren & Not-Aus
- **230V-Online-USV:** Dunkle Tower-Front mit `#3B8DF8`-Akzentstreifen (optische Brücke zu `SysCore IT`). **48V-Exoten-USV:** Abgesetzter Kompakt-Wandkasten mit `#8A6BA8`-Band.
- **Schrankspeicher & BESS:** Tragen einen **4-Segment-Ladebalken (`SOC_LEVEL 0..4`)** als emissive `BlockState`-Textur (`#36B34E` / `#3B8DF8`, unter 15 % `#E0A82E`).
- **Not-Aus-Säule (`E-Stop`):** `6x6 px` Slate-Standsäule, gelbe Schutzmanschette (`#E0A82E`), roter Pilztaster (`#E54845`), der bei `ESTOP_PRESSED = true` mechanisch um `2 px` einrastet.

### D. Erneuerbare (Windkraft & Solarpark)
- **Windkraft (`small_wind_turbine` 1x3x1 & `large_wind_turbine` Multiblock `PT3–PT5`):**
  - Slate-Sockel/Turm mit Tier-Rahmenfarbe; Rotorblätter in technischem Weißgrau (`#CBD9EB` / `#93A6C0`) mit `2px`-Warnspitzen in `#E0A82E` (bzw. `#C93B3B` bei `PT5`).
- **Solarpark (`solar_panel_t1..t4`):**
  - `6 px` hoher, leicht geneigter Modulblock auf Montagegestell; `N/E/S/W` Connected-Panel-BlockState entfernt innere Rahmenkanten zwischen gleichstufigen Modulen.
  - **Zell-Farbstufen:** `T1` Mattes Dunkelblau-Grau (`#233247`) + Kupfer-Busbars (`#C87A42`) | `T2` Tiefes PV-Blau (`#1A2638`) + `1px`-Silber-Gitter (`#93A6C0`) | `T3` Dunkles Indigo (`#1B2038`) + Gold-Mikrogitter (`#D6A832`) | `T4` Antireflex-Obsidian-Violett (`#151929`) + `#3B8DF8`-Kantenlinie.

---

## 3. Power-HMI-Widgets & Diagnose-Overlays

Alle Screens erben von `BasePowerHmiScreen` und nutzen `SysCoreHmiWidgets` aus Core:
- **Standard-Header (`18 px`):** Gerätename (`#F0F5FA`) + kompaktes Badge `[PTx | Spannung]` + `4x4 px` Status-LED + `[LOTO]`-Schalter (bei aktivem LOTO färbt sich der Header-Rand `#E0A82E`).
- **Schaltschrank-HMI:** Horizontale Sammelschiene oben (in Spannungsfarbe) mit `ist / max kW` und Ring-Badge (`[N-1]` in `#6CE681` oder `[STICH]` in `#A9B7CC`). Darunter vertikale Klemmmodul-Streifen mit eigenem Lastbalken, `[I / 0]`-Taster, `[RESET]` bei Trip und UFLS-Wahlschalter (`P1–P4` bei HV).
- **Synchronoskop-Widget (`56x56 px`, Großgeneratoren):** Dunkles `#191F28`-Instrument mit Frequenz-Skala (`47,50`–`52,50 Hz`), grünem Synchronfenster (`±0,15 Hz`) und flüssig interpoliertem Ist-Zeiger (`currentHz`). `[KUPPELN]`-Button leuchtet erst im Fenster `#36B34E` auf.
- **Multimeter-Stromzange (Kein Chat-Spam):** Rechtsklick blendet für `4 s` das kompakte `SysCoreHmiWidgets`-Telemetrie-HUD (`#191F28` bei 94 % Deckkraft) mit Spannung, Strom, Leistung, Frequenz, Auslastung, Redundanz und Lockout-Grund ein.

---

## 4. Kinetik-Ausnahmen, Partikel & Soundscape

### A. Erlaubte BER-Kinetik (Streng distanzgecullt)
1. **Turbinen- & Phasenschieber-Sichtfenster (`< 32 Blöcke`):** Rotierende Stahl-/Kupferwelle hinter `8x8 px`-Glas, Drehzahl exakt proportional zu `currentHz`.
2. **Windrad-Rotoren (`< 48 Blöcke` klein / `< 96 Blöcke` groß):** Flüssige 3-Blatt-Rotation proportional zur Windleistung (Großanlagen realistisch langsam: `12–28 RPM`).
3. **Schaltschrank-Tür-Schwenk (`< 32 Blöcke`):** `5-Tick`-Öffnungs-/Schließ-Interpolation (per Client-Config auf Instant-BlockState umstellbar).

### B. Partikel-Effekte (Gedämpft & ereignisgesteuert)
- **Korona-Entladung:** Feine bläulich-weiße Mikroblitz-Funken (`#79BAFF` / `#DDE5EE`) an `110 kV` / `380 kV` Porzellan-Bushings bei Regen/Gewitter.
- **Arc Flash:** Kurzer `4-Tick` blauer Lichtbogen (`#3B8DF8` + weiße Funken) bei Kurzschluss-Trip oder Fehlsynchronisation.
- **Thermik & Medien:** Hitzeflimmern/Warn-Rauch an überlasteten Trafo-Radiatoren (`> 110 %` / `> 140 %`), Kaltstart-Ruß am Diesel-Genset, getakteter weißer Abdampf an KWK-Turbinen, nach unten sinkender Kältenebel an `PT7–PT8` SMES-Schlitzen.

### C. Industrie-Soundscape (Client-Config-Lautstärke)
- **Loops:** `transformer_hum` / `hv_bus_hum` (50/100 Hz, ~12 Blöcke, Oberton-Knistern ab `> 100 %` Last); `generator_spin` (Pitch skaliert `0.35f..1.0f` mit `currentHz`); `wind_blade_whoosh` (RPM-gekoppelt); subtiles `solar_inverter_hum` (~6 Blöcke, nachts stumm).
- **Ereignisse:** `sync_engage_thump`, `breaker_click_lv`, `breaker_slam_hv`, `cabinet_door_open`/`_close`, `loto_padlock_click`, `arc_flash_bang`, `trip_alarm_triple` (3x gedämpfter Bestätigungston — **niemals** endloser Dauer-Alarm).