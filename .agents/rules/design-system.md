---
trigger: always_on
description: Verbindliche 16x16 CI, Industrial-Slate-GUI-System und abgestufte Gestaltungsfreiheit für Items und Blöcke.
---

# Mod Corporate Identity & Design System (Industrial Slate)

Verbindliche Spezifikation für alle 16x16-Assets, Block-Texturen, Item-Sprites, GUI-Atlanten und Screen-Renderer in diesem Projekt.

## 1. Geltungsbereich: Strikt vs. Gestaltungsfreiheit

Die CI gilt nicht überall gleich starr. Halte dich exakt an diese Trennung:

| Bereich | Verbindlichkeit | Regel |
| :--- | :--- | :--- |
| **GUIs, Menüs & HUDs** | **100 % Strikt** | Exakte Industrial-Slate-Palette, 1px-Micro-Fase, festes Pixel-Raster. Keine Abweichungen. |
| **Standard-Rohstoffe & Werkzeuge** | **Strikt / Vanilla+** | Rohstoffe nutzen exakte 1:1-Vanilla-Silhouetten; Werkzeuge & Scheren nutzen präzise, geschärfte Vanilla+-Silhouetten (`minecraft:item/handheld`). |
| **Spezial-Items & Technik** | **Freie Form** | Eigenständige, sofort erkennbare 16x16-Silhouetten ohne erzwungenes Vanilla-Vorbild. |
| **Blöcke & Werkbänke** | **Hybrid** | Materielle/funktionale Erkennbarkeit (z. B. Holzplatte mit Raster) hat Vorrang vor einheitlichem Grau. CI greift über Rahmen, Beschläge, Ports und LEDs. |

---

## 2. Gestaltungsregeln für Items & Blöcke (16x16)

### A. Technische Basis (gilt für alle Sprites)
- **Auflösung:** Strikt `16x16` Pixel, kein Anti-Aliasing, keine Halbtransparenzen (Ausnahme: Glas/Linsen).
- **Lichtquelle:** Fix von **oben links** (Highlights oben/links, Schatten unten/rechts).
- **JAPPA-Shading:** Schatten niemals mit reinem Schwarz (`#000000`) abdunkeln; Farbton bei Schatten leicht ins Kühle verschieben, bei Highlights aufhellen.

### B. Items – Das 2-Klassen-Modell
1. **Klasse 1 – Vanilla-Äquivalente (Formtreue & Vanilla+):**
   - **Rohstoffe (1:1-Maske):** Barren, Nuggets, Stäube, Kristalle und Roh-Erze übernehmen exakt die bekannte Vanilla-Pixelmaske für maximale Inventar-Lesbarkeit.
   - **Werkzeuge & Scheren (Vanilla+ / Geschärfte Silhouette):** Orientieren sich klar an der diagonalen Vanilla-Grundform und -Größe (16x16), nutzen aber präzisere, schärfere und kantigere Klingen-, Spitzen- und Griff-Silhouetten (Industrial-Precision: schlankere Schneiden, definierte Metall-Zwinge/Kopfaufnahme, klarer Knauf) statt der rundlich-klobigen Vanilla-Konturen.
     - *Paxe (Spitzhacke + Axt):* durchgehender diagonaler Stiel, scharfe Spitzhacken-Spitze links, kantige Axt-Klinge mit hellem 1px-Schliff rechts, verbreiterte Metall-Zwinge im Zentrum (`minecraft:item/handheld`).
     - *Industrie-Scheren:* geöffnete Blechscheren-Silhouette mit längeren, gerade geschliffenen Klingen, kantigen Industrial-Slate-Griffbügeln und markantem `2x2px`-Gelenkbolzen (`minecraft:item/generated`). Details: `docs/TOOL_TIERS_SPEC.md`.
2. **Klasse 2 – Eigenständige Items (Design-Freiheit):**
   - Gilt für alle neuen, technischen oder funktionalen Items **ohne** direktes Vanilla-Gegenstück (z. B. Brillen/AR-Visiere, Messgeräte, Netzwerktester, Handhelds, Schraubenschlüssel, Platinen, Kabel, Module).
   - **Verbot von erzwungenem Vanilla-Mapping:** Wandle solche Items **niemals** in artfremde Vanilla-Formen um.
     - *Beispiel Brille / Visier:* Zeichne eine klar erkennbare Brille/Schutzbrille mit Bügeln und getönten Gläsern – **keinen** Vanilla-Helm.
     - *Beispiel Netzwerktester / Multimeter:* Zeichne ein kompaktes Handmessgerät mit Display, Status-LED und Prüfspitze/Stecker – **keinen** Vanilla-Kompass.
   - **Stil-Anker:** Form frei und realitätsnah auf 16x16 abstrahiert, aber immer mit sauberer 1px-Außenkontur (kein `#000000`), maximal 4–5 Helligkeitsstufen pro Material und den Akzentfarben aus Abschnitt 3.

### C. Blöcke & Maschinen – Das Hybrid-Prinzip (Material + CI)
- **Funktionale Identität bewahren:** Blöcke, die auf bekannten Konzepten oder Naturmaterialien basieren, behalten ihre typischen Materialfarben und Erkennungsmerkmale.
  - *Beispiel Extended Workbench:* Die Oberseite bleibt erkennbar als **Arbeitsfläche aus Holz (Brauntöne) mit 3x3-Crafting-Raster** und Werkzeug-Details – nicht einfarbig dunkelgrau/schwarz. Die Mod-CI wird durch einen metallischen Außenrahmen (Stahl/Slate), Eckbeschläge mit Micro-Fase oder dezente Akzent-Indikatoren integriert.
- **Reine Industrie-Maschinen:** Gehäuse-Grundkörper nutzen die Industrial-Slate- oder Stahl-Palette mit 1px-Außenrahmen (optische Micro-Fase an den Ecken). Inaktive Seiten bleiben ruhig und kontrastarm; die Funktionsfront trägt Displays, Ports, Kupfer-/Messingkontakte und `2x2px` Status-LEDs.
- **Freigegebene Materialfarben:** Für Blöcke und Items sind natürliche und technische Materialpaletten (z. B. Eichen-/Dunkelholz, Kupfer, Messing, Gold, Keramik, getöntes Glas/Linsen, Sicherheitsgelb bei Messgeräten) ausdrücklich erlaubt, solange sie im JAPPA-5-Stufen-Stil ohne `#000000`-Outlines umgesetzt werden.

### D. Naturblöcke (Holz, Rinde, Planks, Laub – Strikt Vanilla-JAPPA)
- **Kein hartes Kanten-Beveling & kein zufälliges 1px-Rauschen:** Organische Blöcke nutzen weiche, zusammenhängende Pixel-Strukturen (2–5 px lange Fasern, sanfte Kontrastsprünge von max. 15–22 % zwischen Nachbarstufen, keine dunkel-harten Fugen).
- **Planks-Struktur:** Exakt 4 horizontale Dielen pro 16x16-Textur (je 4 px Höhe, Fugen auf `y = 3, 7, 11, 15`), versetzte 1px-Vertikalfugen pro Reihe, weiche horizontale Maserung **ohne** durchgehenden Top-to-Bottom-Schattenverlauf.
- **Laub-Pflicht (Biome-Tinting):** Laub-Texturen sind zwingend **Graustufen-Texturen** mit echten organischen Blatt-Clustern und Alpha-Durchbrüchen (`cutout_mipped`), die zur Laufzeit über `RegisterColorHandlersEvent` (`BiomeColors.getAverageFoliageColor`) eingefärbt werden. Niemals festes Grün in die PNG backen.

---

## 3. Master-Farbpalette

### A. UI- & Gehäuse-Neutrals (Verbindlich für alle GUIs)

| Token | Hex | ARGB (Java) | Verwendung |
| :--- | :--- | :--- | :--- |
| `BORDER_DEEP` | `#191F28` | `0xFF191F28` | Äußerer 1px-Rahmen, Trennlinien, harte Schatten |
| `SLOT_RECESSED` | `#262E3B` | `0xFF262E3B` | Innenfläche von Item-Slots und leeren Balken |
| `PANEL_BASE` | `#333D4D` | `0xFF333D4D` | Primäre Hintergrundfläche aller GUIs und Menüs |
| `SURFACE_ELEVATED` | `#414D61` | `0xFF414D61` | Titelleisten (Header), Standard-Buttons, aktive Tabs, Ghost-Icons |
| `SLOT_EDGE_LIGHT` | `#4D5B72` | `0xFF4D5B72` | Untere/rechte 1px-Innenkante vertiefter Slots, helle Trennlinie |
| `BEVEL_HIGHLIGHT` | `#5B6B85` | `0xFF5B6B85` | 1px-Lichtkante oben/links (Micro-Fase & Tiefenwirkung) |
| `TEXT_PRIMARY` | `#F0F5FA` | `0xFFF0F5FA` | Fenstertitel, numerische Werte, aktive Beschriftungen |
| `TEXT_SECONDARY` | `#A9B7CC` | `0xFFA9B7CC` | Einheiten, Sekundärinfos, inaktive Tabs, Inventar-Label |

### B. Primäre System-Akzentfarbe (Signal-Blau)

| Token | Hex | ARGB (Java) | Verwendung |
| :--- | :--- | :--- | :--- |
| `ACCENT_DEEP` | `#234B82` | `0xFF234B82` | Gedrückte/aktive Buttons, hinterlegte Balkenbereiche |
| `ACCENT_CORE` | `#3B8DF8` | `0xFF3B8DF8` | Fortschrittsbalken, aktive Energie, Hover-Rahmen, Input-Marker, Visier-/Display-Akzente |
| `ACCENT_GLOW` | `#79BAFF` | `0xFF79BAFF` | 1px-Spitze (Leading Edge), Fokus-Icons, Messwerte in Tooltips |

### C. Semantische Statusfarben

| Status | Basis (Hex / ARGB) | Highlight (Hex / ARGB) | Bedeutung |
| :--- | :--- | :--- | :--- |
| **Optimal / Aktiv** | `#36B34E` / `0xFF36B34E` | `#6CE681` / `0xFF6CE681` | Betriebsbereit, Ziel erreicht, grüne Status-LED |
| **Warnung / Output** | `#E0A82E` / `0xFFE0A82E` | `#F7D774` / `0xFFF7D774` | Hitze, Auslastung, Ausgangs-Slot-Markierung |
| **Kritisch / Fehler** | `#E54845` / `0xFFE54845` | `#FF8C85` / `0xFFFF8C85` | Energiemangel, Blockade, Überlastung, Lösch-Aktion |

### D. Referenz-Materialrampe „Stahl“ (5-Stufen-Vorlage für Metalle)

| Stufe | Hex | Position im 16x16-Sprite |
| :--- | :--- | :--- |
| **1 – Outline** | `#27303E` | Äußere Kontur |
| **2 – Schatten** | `#414E61` | Untere rechte Flanke und innere Kerben |
| **3 – Basiston** | `#65768F` | Hauptkörper |
| **4 – Lichtkante** | `#93A6C0` | Obere linke Kante und Facetten |
| **5 – Specular** | `#CBD9EB` | Maximal 2–4 Pixel als harter metallischer Glanzpunkt |

---

## 4. GUI-Architektur & Pixel-Spezifikation (Strikt)

### Layout & Fensterrahmen
- **Breite:** Standard `176px` (bündig zum 9x3-Spielerinventar); erweiterte Maschinen `212px` oder über seitlich angedockte Panels (z. B. Rezept-Presets rechts, angrenzende Inventare links).
- **Abstände:** `8px` Außen-Padding; mindestens `4px` Abstand zwischen funktionalen Gruppen.
- **Micro-Fase (Rahmen):**
  - Außenkante: `1px` `BORDER_DEEP` (`#191F28`). Die 4 äußersten Eckpixel bleiben transparent; das jeweils diagonal innenliegende Pixel erhält `BORDER_DEEP`.
  - Innenkante: `1px` `BEVEL_HIGHLIGHT` (`#5B6B85`) oben/links; `1px` `SLOT_RECESSED` (`#262E3B`) unten/rechts.
  - Grundfläche: Glattes `PANEL_BASE` (`#333D4D`) ohne Textur-Rauschen.

### Header & Bereichstrennung
- **Titelleiste:** Obere `18px` in `SURFACE_ELEVATED` (`#414D61`), nach unten getrennt durch `1px` `BORDER_DEEP`.
  - Titel links (`x=8, y=5`): `TEXT_PRIMARY` (`#F0F5FA`), ohne Vanilla-Schlagschatten.
  - Status-LED rechts (`x=width-12, y=7`): `4x4px` in Semantikfarbe (Idle: `TEXT_SECONDARY`).
- **Inventar-Trennlinie:** Horizontale Doppellinie zwischen Funktionsbereich und Spielerinventar (`1px` `#191F28` oben, `1px` `#4D5B72` direkt darunter).

### Item-Slots
- **Standard-Slot (`18x18px`):** Innenfläche `16x16px` in `SLOT_RECESSED` (`#262E3B`); 1px-Rahmen oben/links `BORDER_DEEP` (`#191F28`), unten/rechts `SLOT_EDGE_LIGHT` (`#4D5B72`).
- **Input-Slot:** Dezente 1px-Markierung an der Unterkante oder umlaufend in `ACCENT_CORE` (`#3B8DF8`).
- **Output-Slot:** Optional `26x26px` Fokus-Einfassung in `SURFACE_ELEVATED` (`#414D61`) mit 1px-Markierung in `#E0A82E`.
- **Ghost-Icons (leere Spezial-Slots):** Zentriertes `16x16`-Piktogramm in `SURFACE_ELEVATED` (`#414D61`) auf `SLOT_RECESSED` (`#262E3B`).

### Fortschritts- & Energie-Widgets
- **Prozessbalken / Pfeil:** Kantige Form (`24x6px` oder `22x15px`), `1px` `BORDER_DEEP` Rahmen, leerer Hintergrund `SLOT_RECESSED`. Füllung in `ACCENT_CORE` (`#3B8DF8`) mit 1px-Spitze in `ACCENT_GLOW` (`#79BAFF`).
- **Energie- / Speicherbalken:** Vertikal (`10x52px`), horizontale `1px`-Skalierungsstriche in `PANEL_BASE` (`#333D4D`) alle `10px` (20%-Schritte).

### Interaktionszustände (Buttons & Tabs)
Standardgrößen: `16x16px` für Icon-Buttons, `22x22px` für seitliche Tabs (Außenkanten mit 1px-Micro-Fase; aktive Tabs verbinden sich nahtlos mit `PANEL_BASE`).

| Zustand | Hintergrund | Rahmen (Oben/Links – Unten/Rechts) | Icon / Text |
| :--- | :--- | :--- | :--- |
| **Default** | `#414D61` | `#5B6B85` – `#191F28` | `#F0F5FA` |
| **Hover** | `#4C5A70` | Umlaufend `1px` `#3B8DF8` | `#FFFFFF` |
| **Active / On** | `#234B82` | Invertiert: `#191F28` – `#3B8DF8` | `#79BAFF` |
| **Disabled** | `#2A3240` | Umlaufend `1px` `#3A4557` | `#6E7D94` |

### Tooltips
- **Hintergrund:** `#191F28` bei 94 % Deckkraft (`0xF0191F28`).
- **Rahmen:** Scharfe `1px`-Linie in `ACCENT_CORE` (`#3B8DF8`) für technische Widgets/Maschinen oder `BEVEL_HIGHLIGHT` (`#5B6B85`) für Standard-Items.
- **Typografie:** Titel `#F0F5FA`, Zahlenwerte `#79BAFF`, Einheiten/Labels `#A9B7CC`, Statuszeilen in Semantikfarbe.

---

## 5. Verbindliche Abnahme-Kriterien (Agent-Linting)

1. **Objekt-Erkennbarkeit vor Zwangsvorlage:** Spezial-Items ohne Vanilla-Gegenstück müssen auf den ersten Blick als ihr tatsächliches Objekt erkennbar sein (keine Brille als Helm, kein Messgerät als Kompass).
2. **Material-Echtheit bei Blöcken:** Werkbänke und Hybrid-Blöcke behalten erkennbare Materialflächen (z. B. Holz mit Raster) statt reiner Grau-Einfärbung.
3. **Strikte GUI-Einheitlichkeit:** Kein Vanilla-Grau (`#C6C6C6`) in Mod-GUIs, strikte 1px-Micro-Fase an allen Fenster- und Tab-Ecken.
4. **Saubere Pixel-Art:** Keine `#000000`-Outlines, kein Anti-Aliasing, konsistente Lichtquelle von oben links.
5. **Farbdisziplin im UI:** Maximal eine primäre Interaktions-Akzentfarbe (`#3B8DF8`) pro Screen. Grün (`#36B34E`), Amber (`#E0A82E`) und Rot (`#E54845`) dienen nur für echte Status-/IO-Signale. Ein `1px`-Add-on-Signaturstreifen sowie kompakte semantische Header-Badges (z. B. `[PT5 | 20 kV]`) sind ausdrücklich zulässig.
6. **Zero-Emoji-Typografie:** In GUIs, Tooltips, HUDs und Sprachdateien sind Unicode-Emojis und unzuverlässige Piktogramm-Symbole (`⚠`, `☢`, `⚡`) verboten. Kennzeichnungen erfolgen über klare, eckige ASCII-Badges (`[RAD]`, `[LOTO]`, `[TRIP]`, `[H2O]`) in Semantikfarben.
---

## 6. 3-Achsen-CI-System (Tier & Add-on-Skalierung)

80–85 % jeder Maschinen- und Multiblock-Textur bleiben im Industrial Slate (`#333D4D` / `#414D61`). Visuelle Differenzierung erfolgt ausschließlich über diese drei Achsen:

### Achse 1 – Rahmen-Legierung pro Tech-Tier (`2px` Strukturrahmen / Flansche)
Alle Hex-Werte bilden jeweils Stufe 3 (Basis) einer 5-Stufen-JAPPA-Rampe ohne `#000000`:

| Tech-Tier | Power-Tiers | Material-Optik | Rahmen-Basis (Hex) | Detail-Akzent (Nieten / Kanten) |
| :--- | :---: | :--- | :---: | :--- |
| **T1** | `PT1–PT2` | Geschweißter Stahl & Bronze | `#536073` | `#B87D44` (Bronze-Bolzen) |
| **T2** | `PT3–PT4` | Gebürstetes Aluminium & Kobalt | `#7B8EA6` | `#4E6E9E` (Kobalt-Flansche) |
| **T3** | `PT5–PT6` | Dunkles Titan-Gunmetal | `#28303D` | `#9CA8B8` (Heller Titanschliff) |
| **T4** | `PT7–PT8` | Schweres Osmiridium & Kryo | `#1B2230` | `#4E74BA` / `#3B8DF8` (Supraleiter-Ader) |

### Achse 2 – Standardisiertes Tier-Typenschild (`8x3 px`)
- **Position:** Fest im unteren linken oder oberen rechten `1px`-Rahmeneck jedes Controllers, Kerns oder Tier-Blocks.
- **Kodierung:** `1` bis `4` präzise `1x2 px`-Striche in `#CBD9EB` für `T1–T4`.
- **Sub-Tier-Kennzeichnung:** Standard-Stufe trägt einen einfachen `1px`-Unterstrich; Heavy-/Ultra-Stufen (`PT2`, `PT5`, `PT8` etc.) tragen einen doppelten Unterstrich plus `1px`-Akzentpunkt in der Add-on-Signaturfarbe.

### Achse 3 – Add-on-Signaturfarben (nur für Logos, `1px`-Header-Linien & Controller-Zierleisten)

| Add-on | Signaturfarbe (Hex) | Spezifisches Akzentmerkmal |
| :--- | :---: | :--- |
| **SysCore Core** | `#5B6B85` / `#3B8DF8` | Neutrale Industrial-Slate-Basis |
| **SysCore Power & Grid** | `#E0A82E` | `2px`-Warnkante aus `BORDER_DEEP` (`#191F28`) + `#E0A82E` an HV-Sockeln (`>= 20 kV`, niemals `#000000`) |
| **SysCore IT** | `#3B8DF8` / `#54C7EC` | Daten-Cyan für Aktivitäts-LEDs & Bus-Leitungen |
| **SysCore Industry** | `#C86D3B` | Oxid-Orange für Prozess- & Flansch-Kennungen |

---

## 7. Multiblocks, 3D-Modelle, Effekte & Add-on-Vererbung

- **Zero-BER-Standard:** Status-LEDs (`2x2 px`), Ladebalken (`SoC`), Schalterstellungen, Türen und LOTO-Schlösser werden zwingend über `BlockState`-Modelle gelöst (0-FPS-Overhead). Dynamische `BlockEntityRenderer` sind nur für echte Kinetik (rotierende Wellen, Windräder, kurze Tür-Schwenks) mit striktem Distance-Culling zulässig.
- **Multiblock-Flächenruhe:** Großflächige Hüllenblöcke (Kessel, BESS-Container, Schrank-Rückwände) nutzen kontrastarme Flächen ohne laute 16x16-Kachelränder; visuelle Details konzentrieren sich auf Controller, Ports, Radiatoren und Durchführungen.
- **Industrie-Effekte & Partikel:** Gedämpfte, physikalisch plausible Effekte (Dampf, Hitzeflimmern, Kältenebel, kurze blaue Lichtbogen-Funken `#79BAFF`). Keine bunten Magie- oder Dauer-Partikelwolken.
- **Add-on-Erweiterungen:** Jedes Add-on pflegt eine eigene, knappe `.agents/rules/design-addon-<name>.md` für domänenspezifische Silhouetten, Farbcodes (z. B. Spannungsebenen) und Spezial-Widgets. Diese Datei darf die Master-Tokens (Abschnitt 3–6) ausschließlich ergänzen, niemals überschreiben.

