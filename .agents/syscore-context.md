# SysCore Ecosystem Context (Verbindliche Architektur & NeoForge-26.1.2-Regeln)

## 1. Plattform & Toolchain
- Zielplattform: Minecraft 26.1.2 / NeoForge 26.1.2.130 / Java 25 (`net.minecraft.resources.Identifier`, `ValueInput`/`ValueOutput`).
- Gradle-Aufrufe immer mit `--no-daemon --console=plain`. Python-Pillow (`PIL`) ist systemweit installiert.
- **Repo-Hygiene:** Entpacke JARs NIEMALS in das Projektverzeichnis (kein `mcjar/`!), sondern ausschliesslich nach `/tmp/` — noch besser: nutze `inspect_java_class(fqcn)` und `inspect_sibling_repo(repo="syscore-core", ...)`.

## 2. Repo-Beziehung: `syscore-core` <-> `syscore-power-grid`
- `syscore-power-grid` bezieht `de.mts.syscore:syscore-core` ueber `mavenLocal()`. Geschwister-Repo: `/home/madmin/projects/syscore-core`.
- Nutze `sync_maven_dependency(repo="syscore-core")` bei fehlendem/veraltetem Artefakt.

## 3. Harte Architektur- & Dedicated-Server-Grenzen
- **API-Grenze:** Add-ons importieren aus `syscore-core` AUSSCHLIESSLICH `de.mts.syscore.api.*` (0 Imports aus `de.mts.syscore.platform.*` oder `de.mts.syscore.core.*`).
- **Kernel-Reinheit:** `de.mts.syscore.power.core.*` bleibt zu 100 % frei von `net.minecraft.*` und `net.neoforged.*`.
- **Dedicated-Server-Sicherheit (Dist-Trennung):** Common-/Server-Klassen (`power.platform.*`, `power.registry.*`) duerfen NIEMALS `*.client.*` oder `net.minecraft.client.*` importieren! Client-Sync-Handler ueber einen expliziten Client-Bridge-Callback / Dist-Guard entkoppeln.

## 4. NeoForge-26.1.2-Checkliste (Null-Toleranz-Regeln)
- **EntityBlock:** Jeder Block mit BlockEntity MUSS `implements EntityBlock` tragen und `newBlockEntity(BlockPos, BlockState)` implementieren.
- **Registry-Init:** Alle `DeferredBlock`/`DeferredItem` zuerst registrieren; `BlockEntityType`-Supplier rufen `holder.get()` AUSSCHLIESSLICH innerhalb der `() ->`-Lambda auf, nie beim Klassenladen.
- **Creative-Tab:** Jeder Block, der an `output.accept(...)` uebergeben wird, braucht ein registriertes `BlockItem` auf `PowerItems.ITEMS` (sonst `Items.AIR` -> `IllegalStateException`).
- **Event-Bus:** `RegisterCapabilitiesEvent`, `RegisterMenuScreensEvent`, `RegisterPayloadHandlersEvent` immer auf `modEventBus`.
- **Netzwerk-Payloads:** Eigener Namespace (`syscore_power`), symmetrische 64-Bit Lo/Hi-Kodierung (am besten direkt `writeLong`/`readLong` & `writeDouble`/`readDouble` im Payload statt manuellem Int-Splitting!), Lockout-Keys als `String` statt fragiler Core-Ordinals, Server-Validierung (Spielerdistanz, Menue offen, `limit > 0`, Enum-Bounds-Check).
- **HMI-Screens:** Jede `AbstractContainerScreen`-Subklasse, die `extractRenderState(...)` ueberschreibt, MUSS `super.extractRenderState(...)` aufrufen. Keine Vanilla-Buttons (Industrial Slate Custom-Widgets), kein Widget-Ueberlauf ueber `PANEL_WIDTH`, Initial-Sync beim `openMenu(...)`, Live-Refresh bei neuen Sync-Paketen.
- **Shared-EventScheduler:** Nie `pollDue()` mit `continue` fuer fremde Event-Kinds aufrufen (fremde Events wuerden geloescht!).
- **BlockStates & Zero-BER:** Fuer horizontale Maschinen/Schraenke immer `BlockStateProperties.HORIZONTAL_FACING` (4 Richtungen) + `multipart` JSONs mit korrekten `"y"`-Rotationen (0/90/180/270) und echten Teil-Modellen (Bus, LEDs, LOTO, Tueren, E-Stop-Pilz) statt 960 Flat-Varianten.

## 5. Pflicht-Tests vor Abschluss
- Jede Netzwerk-/Snapshot-Klasse braucht einen **echten Round-Trip-Unit-Test** (`encode -> decode -> apply`) inkl. 64-Bit-Werten (`wattTripLimit > Integer.MAX_VALUE`, `double`-Telemetrie) und Add-on-`PowerGridLockouts`.
- Asset-Tests pruefen neben 16x16 & `#000000` auch echte `multipart`/BlockState-Vollstaendigkeit und `y`-Rotationen.

## 6. Verbindliche Asset-, Interaction- & Multi-Dim-Regeln (Phase 2+ Hardened)
- **Vanilla Multipart BlockStates:** `blockstates/*.json` nutzen AUSSCHLIESSLICH flache Property-Maps in `"when"` (z.B. `{"facing": "north", "loto_locked": "true"}` oder `"AND"`/`"OR"`, kein `"when"` fuer unbedingte Teile) — NIEMALS `"match_all"`, `"type"`, `"minecraft:blockstate_condition"`, `"minecraft:all_of"` oder `"minecraft:bool"`.
- **Block-/Item-Modelle:** `models/block/*.json` duerfen NIEMALS `"multipart"` oder `"elements": []` (ausser Fluid-Particle-Models) enthalten; jede in BlockStates referenzierte Model-JSON und jede Textur-PNG muss real existieren.
- **Pillow RGBA:** In `tools/generate_assets.py` muessen ALLE Pixelwerte 4-Tupel `(r, g, b, 255)` sein — niemals nackte 24-Bit-Integers (`0xRRGGBB` -> Alpha 0!).
- **MC 26.1.2 `useItemOn` vs `useWithoutItem`:** Wenn ein Block beide ueberschreibt, MUSS `useItemOn` fuer leere Hand / nicht-zutreffende Items `InteractionResult.TRY_WITH_EMPTY_HAND` zurueckgeben (nicht `FAIL` oder `PASS`), sonst wird `useWithoutItem` nie aufgerufen.
- **Industrial Slate HMI Master-Palette (`DESIGN_RULES.md`):** Buttons Default `0xFF414D61`, Hover `0xFF4C5A70` + Rahmen `0xFF3B8DF8`, Active `0xFF234B82` + Text/Akzent `0xFF79BAFF`, Bevel `0xFF191F28` / `0xFF5B6B85`. Keine eigenen Sonderfarben.
- **Singleplayer/Multi-Dim-Sicherheit:** Statische Server-Registries (wie `PowerProtectionRuntime`) muessen strikt nach `ResourceKey<Level>` (Dimension) + `BlockPos` getrennt sein und duerfen NIEMALS clientseitig mutiert werden (`!level.isClientSide()`).
