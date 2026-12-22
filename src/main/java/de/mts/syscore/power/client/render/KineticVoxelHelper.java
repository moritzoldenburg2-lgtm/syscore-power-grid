package de.mts.syscore.power.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import de.mts.syscore.power.SysCorePowerConstants;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;

/** Shared shaded box geometry helper for distance-culled kinetic BERs (zero #000000 shadows). */
public final class KineticVoxelHelper {

    public static final Identifier KINETIC_WHITE_TEXTURE =
            Identifier.fromNamespaceAndPath(SysCorePowerConstants.MOD_ID, "textures/block/kinetic_white.png");

    public static final RenderType SOLID_RENDER_TYPE = RenderTypes.entitySolid(KINETIC_WHITE_TEXTURE);

    private KineticVoxelHelper() {
    }

    public static void drawShadedBox(
            PoseStack.Pose pose,
            VertexConsumer vc,
            float x0, float y0, float z0,
            float x1, float y1, float z1,
            int rgb,
            int light,
            int overlay
    ) {
        float minX = Math.min(x0, x1);
        float maxX = Math.max(x0, x1);
        float minY = Math.min(y0, y1);
        float maxY = Math.max(y0, y1);
        float minZ = Math.min(z0, z1);
        float maxZ = Math.max(z0, z1);
        if (maxX - minX < 1.0e-4f || maxY - minY < 1.0e-4f || maxZ - minZ < 1.0e-4f) {
            return;
        }
        Matrix4f m = pose.pose();
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;

        // UP (+Y, 1.00)
        quad(pose, m, vc, minX, maxY, minZ, minX, maxY, maxZ, maxX, maxY, maxZ, maxX, maxY, minZ,
                0, 1, 0, r, g, b, light, overlay);
        // DOWN (-Y, cool JAPPA shadow)
        quad(pose, m, vc, minX, minY, maxZ, minX, minY, minZ, maxX, minY, minZ, maxX, minY, maxZ,
                0, -1, 0, Math.max(20, Math.round(r * 0.64f)), Math.max(24, Math.round(g * 0.65f)),
                Math.max(32, Math.round(b * 0.68f)), light, overlay);
        // NORTH (-Z) / SOUTH (+Z)
        int rn = Math.max(22, Math.round(r * 0.88f));
        int gn = Math.max(26, Math.round(g * 0.88f));
        int bn = Math.max(34, Math.round(b * 0.90f));
        quad(pose, m, vc, minX, minY, minZ, maxX, minY, minZ, maxX, maxY, minZ, minX, maxY, minZ,
                0, 0, -1, rn, gn, bn, light, overlay);
        quad(pose, m, vc, maxX, minY, maxZ, minX, minY, maxZ, minX, maxY, maxZ, maxX, maxY, maxZ,
                0, 0, 1, rn, gn, bn, light, overlay);
        // WEST (-X) / EAST (+X)
        int rw = Math.max(21, Math.round(r * 0.76f));
        int gw = Math.max(25, Math.round(g * 0.77f));
        int bw = Math.max(33, Math.round(b * 0.80f));
        quad(pose, m, vc, minX, minY, maxZ, minX, minY, minZ, minX, maxY, minZ, minX, maxY, maxZ,
                -1, 0, 0, rw, gw, bw, light, overlay);
        quad(pose, m, vc, maxX, minY, minZ, maxX, minY, maxZ, maxX, maxY, maxZ, maxX, maxY, minZ,
                1, 0, 0, rw, gw, bw, light, overlay);
    }

    private static void quad(
            PoseStack.Pose pose, Matrix4f m, VertexConsumer vc,
            float x0, float y0, float z0,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float x3, float y3, float z3,
            float nx, float ny, float nz,
            int r, int g, int b,
            int light, int overlay
    ) {
        vc.addVertex(m, x0, y0, z0).setColor(r, g, b, 255).setUv(0.1f, 0.1f)
                .setOverlay(overlay).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(m, x1, y1, z1).setColor(r, g, b, 255).setUv(0.9f, 0.1f)
                .setOverlay(overlay).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(m, x2, y2, z2).setColor(r, g, b, 255).setUv(0.9f, 0.9f)
                .setOverlay(overlay).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(m, x3, y3, z3).setColor(r, g, b, 255).setUv(0.1f, 0.9f)
                .setOverlay(overlay).setLight(light).setNormal(pose, nx, ny, nz);
    }

    /** Computes deterministic continuous angle in degrees from wall time and RPM. */
    public static float angleFromRpm(double rpm, double seedOffsetDeg) {
        if (rpm <= 0.1) {
            return (float) (seedOffsetDeg % 360.0);
        }
        double seconds = System.nanoTime() * 1.0e-9;
        double degPerSec = rpm * 6.0;
        return (float) ((seconds * degPerSec + seedOffsetDeg) % 360.0);
    }
}
