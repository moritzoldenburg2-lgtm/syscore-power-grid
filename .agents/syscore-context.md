# SysCore Ecosystem Context (Verbindliche Architektur & Abhaengigkeiten)

## 1. Plattform & Toolchain
- Zielplattform: Minecraft 26.1.2 / NeoForge 26.1.2.130 / Java 25 (`net.minecraft.resources.Identifier`, MC-26.1.2 `ValueInput`/`ValueOutput` statt altem `CompoundTag`).
- Gradle-Aufrufe immer mit `--no-daemon --console=plain`.
- Python-Pillow (`PIL`) ist systemweit installiert -> `python3 tools/generate_assets.py` direkt ausfuehren (kein `/tmp/venv` noetig).

## 2. Repo-Beziehung: `syscore-core` <-> `syscore-power-grid`
- `syscore-power-grid` bezieht `de.mts.syscore:syscore-core` ueber `mavenLocal()` (`~/.m2/repository/de/mts/syscore/syscore-core/`).
- Das lokale Geschwister-Repository liegt unter `/home/madmin/projects/syscore-core`.
- Nutze fuer API-Signaturen ZUERST `inspect_java_class(fqcn)` (liest direkt echte Java-Quellen aus `syscore-core` + Projekt + JARs) oder `inspect_sibling_repo(repo="syscore-core", ...)` statt `unzip`/`find`.
- Wenn eine Abhaengigkeit oder API-Aenderung aus `syscore-core` im lokalen Maven-Cache fehlt oder veraltet ist, rufe `sync_maven_dependency(repo="syscore-core")` auf (fuehrt automatisch `publishToMavenLocal` aus).

## 3. Harte Architektur- & Design-Grenzen
- **API-Grenze:** Add-ons (`syscore-power-grid`) importieren aus `syscore-core` AUSSCHLIESSLICH `de.mts.syscore.api.*` (0 Imports aus `de.mts.syscore.platform.*` oder `de.mts.syscore.core.*`).
- **Kernel-Reinheit:** Alles unter `de.mts.syscore.power.core.*` bleibt zu 100 % frei von `net.minecraft.*` und `net.neoforged.*`.
- **NeoForge-Fallen vermeiden:**
  - `RegisterCapabilitiesEvent` und `RegisterMenuScreensEvent` gehoeren auf den **MOD-Bus** (`modEventBus`), nicht auf `NeoForge.EVENT_BUS`.
  - Keine `DeferredRegister`-Instanz doppelt registrieren; `.get()` nie vor Abschluss der Registrierung aufrufen.
  - `CustomPacketPayload.Type` immer mit eigenem Namespace (`Identifier.fromNamespaceAndPath("syscore_power", ...)`), nie mit Default-Domain `minecraft`.
- **Design-System:** Industrial Slate (`#E0A82E` Signatur, keine `#000000`-Outlines mit Alpha > 0, keine Emojis, Zero-BER über BlockStates).

## 4. CI / GitHub Actions
- `.github/workflows/ci.yml` baut vor dem Add-on automatisch `moritzoldenburg2-lgtm/syscore-core` per `publishToMavenLocal` und prueft `tools/generate_assets.py` + `./gradlew clean test build`.
- Aenderungen an `build.gradle` oder der `syscore-core`-Version muessen mit `.github/workflows/ci.yml` und `release.yml` kompatibel bleiben.
