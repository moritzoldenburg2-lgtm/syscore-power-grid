package de.mts.syscore.power.client;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Static regression test for the HMI render-order gate blocker:
 * "super.extractRenderState(...) wird VOR drawPanelWithMicroBevel(...) aufgerufen
 *  -> Panel uebermalt Widgets/EditBox".
 * <p>
 * The MC 26.1.2 render pipeline is:
 * extractRenderState (vanilla background/labels) -> extractContents (slots/labels)
 * -> widget pass (registered Renderables, e.g. EditBox via addRenderableWidget).
 * This test verifies via source analysis that the layering in
 * {@code BasePowerHmiScreen} guarantees widgets are never overdrawn by the panel.
 * <p>
 * No Minecraft classes are instantiated here (no client in the unit-test JVM);
 * the checks are pure source/regex analysis, consistent with the other static
 * tests in this project (see PowerGridAssetsTest).
 */
class HmiRenderOrderTest {

    private static final Path BASE_SCREEN = Path.of(
            "src/main/java/de/mts/syscore/power/client/screen/BasePowerHmiScreen.java");

    private static String readSource(Path path) throws IOException {
        assertTrue(Files.exists(path), "Source file must exist: " + path);
        try {
            return Files.readString(path);
        } catch (IOException e) {
            throw new IOException("Cannot read " + path, e);
        }
    }

    /** Extracts the body of the first method whose signature contains {@code signatureMarker}. */
    private static String extractMethodBody(String source, String signatureMarker) {
        int sigIdx = source.indexOf(signatureMarker);
        assertTrue(sigIdx >= 0, "Method signature not found: " + signatureMarker);
        int braceStart = source.indexOf('{', sigIdx);
        assertTrue(braceStart >= 0, "Method body start not found for: " + signatureMarker);
        int depth = 0;
        int start = braceStart;
        for (int i = braceStart; i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return source.substring(start + 1, i);
                }
            }
        }
        throw new IllegalStateException("Unbalanced braces after: " + signatureMarker);
    }

    @Test
    void chromeIsDrawnExactlyOnceBeforeSuperContentPass() throws IOException {
        String source = stripComments(readSource(BASE_SCREEN));

        // The chrome (panel background + header) must be drawn EXACTLY ONCE per
        // frame, in the extractContents(...) override BEFORE super.extractContents(...).
        // It must NOT be drawn again in extractRenderState(...) — a second call
        // would double-paint the chrome (the old in-game bug this test guards).
        String ersBody = extractMethodBody(source, "public void extractRenderState(GuiGraphicsExtractor");
        assertTrue(!ersBody.contains("drawHmiChrome("),
                "extractRenderState must NOT draw the HMI chrome: it is drawn exactly once "
                        + "in extractContents(...) — a second call double-paints the chrome");

        String ecBody = extractMethodBody(source, "public void extractContents(GuiGraphicsExtractor");
        int chromeIdx = ecBody.indexOf("drawHmiChrome(");
        int superIdx = ecBody.indexOf("super.extractContents(");
        assertTrue(chromeIdx >= 0,
                "extractContents override must draw the HMI chrome (drawHmiChrome) exactly once");
        assertTrue(superIdx >= 0,
                "extractContents override must call super.extractContents(...)");
        assertTrue(chromeIdx < superIdx,
                "drawHmiChrome(...) must run BEFORE super.extractContents(...): super already "
                        + "renders the registered widgets, so a later panel background would "
                        + "overpaint them (in-game bug: HMI content invisible after resize)");
    }

    @Test
    void hmiContentRegistrationHasNoStaleGuard() throws IOException {
        String source = stripComments(readSource(BASE_SCREEN));

        // The one-shot guard must be gone: init() re-runs on window resize and
        // rebuilds the widget list; a stale flag would drop the HMI content.
        assertTrue(!source.contains("hmiContentRegistered"),
                "The hmiContentRegistered one-shot guard must be removed so the HMI "
                        + "content survives a window resize (init() re-registers it)");
    }

    /** Removes // line comments and /* * / block comments from Java source. */
    private static String stripComments(String src) {
        return src.replaceAll("(?s)/\\*.*?\\*/", "")
                .replaceAll("(?m)//.*$", "");
    }

    @Test
    void extractContentsDrawsChromeBeforeSuper() throws IOException {
        String source = readSource(BASE_SCREEN);
        String body = extractMethodBody(source, "public void extractContents(GuiGraphicsExtractor");

        int chromeIdx = body.indexOf("drawHmiChrome(");
        int superIdx = body.indexOf("super.extractContents(");

        assertTrue(chromeIdx >= 0,
                "extractContents override must draw the HMI chrome (drawHmiChrome)");
        assertTrue(superIdx >= 0,
                "extractContents override must call super.extractContents(...)");
        assertTrue(chromeIdx < superIdx,
                "Panel chrome must be drawn BEFORE super.extractContents(...) so the vanilla "
                        + "content pass (slots/labels) is layered on top and never overdrawn");
    }

    @Test
    void hmiContentIsRegisteredAsRenderableWidget() throws IOException {
        String source = readSource(BASE_SCREEN);

        assertTrue(source.contains("registerHmiContentWidget()"),
                "BasePowerHmiScreen must provide registerHmiContentWidget()");
        assertTrue(source.contains("addRenderableOnly("),
                "HMI content must be registered via addRenderableOnly(...) so the vanilla "
                        + "widget pass renders it AFTER the panel chrome (never overdrawn)");
        assertTrue(source.contains("drawHmiContent("),
                "The registered renderable must draw drawHmiContent(...)");
    }

    @Test
    void switchboardScreenRegistersHmiContentWidget() throws IOException {
        Path screen = Path.of(
                "src/main/java/de/mts/syscore/power/client/screen/SwitchboardScreen.java");
        String source = readSource(screen);

        int regIdx = source.indexOf("registerHmiContentWidget()");
        assertTrue(regIdx >= 0,
                "SwitchboardScreen must call registerHmiContentWidget() so its HMI content "
                        + "(telemetry, slate buttons) is drawn in the widget pass");

        // No double-draw: drawHmiContent must not be invoked directly in extractRenderState.
        String ersBody = extractMethodBody(source, "public void extractRenderState(GuiGraphicsExtractor");
        assertTrue(!ersBody.contains("drawHmiContent("),
                "drawHmiContent must NOT be drawn directly in extractRenderState "
                        + "(would double-draw next to the registered widget pass)");
    }

    @Test
    void superExtractRenderStateIsNotNullInPipeline() throws IOException {
        // Sanity: the base class still overrides extractRenderState at all
        // (guard against accidental removal of the override).
        String source = readSource(BASE_SCREEN);
        assertNotNull(source);
        assertTrue(source.contains("@Override"),
                "BasePowerHmiScreen must keep its @Override pipeline methods");
        assertTrue(source.contains("super.extractRenderState("),
                "The mandatory super.extractRenderState(...) call must remain");
    }
}