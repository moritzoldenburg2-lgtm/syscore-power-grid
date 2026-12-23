package de.mts.syscore.power.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import de.mts.syscore.power.client.SysCorePowerClientConfig;
import de.mts.syscore.power.client.screen.RenewableClientData;
import de.mts.syscore.power.platform.renewable.SmallWindTurbineBlock;
import de.mts.syscore.power.platform.renewable.SmallWindTurbineBlockEntity;
import de.mts.syscore.power.platform.renewable.WindTurbinePart;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Distance-culled (&lt; 48 blocks) spinning vertical Darrieus rotor BER for the 1x3x1 small wind turbine. */
public final class SmallWindTurbineRenderer
        implements BlockEntityRenderer<SmallWindTurbineBlockEntity, SmallWindTurbineRenderer.RenderState> {

    public static final int VIEW_DISTANCE = 48;
    private static final int RGB_STRUT = 0x65768F;
    private static final int RGB_BLADE = 0xCBD9EB;
    private static final int RGB_TIP = 0xE0A82E;

    public SmallWindTurbineRenderer(BlockEntityRendererProvider.Context context) {
    }

    public static final class RenderState extends BlockEntityRenderState {
        boolean visible;
        float angleDeg;
    }

    @Override
    public int getViewDistance() {
        return VIEW_DISTANCE;
    }

    @Override
    public AABB getRenderBoundingBox(SmallWindTurbineBlockEntity blockEntity) {
        return new AABB(blockEntity.getBlockPos()).expandTowards(0.0, 3.0, 0.0).inflate(1.5, 0.5, 1.5);
    }

    @Override
    public RenderState createRenderState() {
        return new RenderState();
    }

    @Override
    public void extractRenderState(
            SmallWindTurbineBlockEntity be,
            RenderState rs,
            float partialTick,
            Vec3 cameraPosition,
            @Nullable ModelFeatureRenderer.CrumblingOverlay breakProgress
    ) {
        BlockEntityRenderState.extractBase(be, rs, breakProgress);
        if (!SysCorePowerClientConfig.kineticRenderersEnabled()) {
            rs.visible = false;
            return;
        }
        BlockState bs = be.getBlockState();
        boolean isBase = bs.hasProperty(SmallWindTurbineBlock.PART)
                && bs.getValue(SmallWindTurbineBlock.PART) == WindTurbinePart.BASE;
        if (!isBase) {
            rs.visible = false;
            return;
        }
        RenewableClientData sync = RenewableClientData.getIfPresent(be.getBlockPos());
        double rpm = sync != null ? sync.rotorRpm() : fallbackRpmFromState(bs);
        rs.visible = true;
        rs.angleDeg = KineticVoxelHelper.angleFromRpm(rpm * 1.4, (be.getBlockPos().asLong() & 0xFFL));
    }

    /** Chunk-load RPM fallback before first sync packet arrives. */
    public static double fallbackRpmFromState(BlockState bs) {
        if (bs.hasProperty(SmallWindTurbineBlock.LOTO_LOCKED)
                && bs.getValue(SmallWindTurbineBlock.LOTO_LOCKED)) {
            return 0.0;
        }
        if (bs.hasProperty(SmallWindTurbineBlock.POWER_VISUAL_STATE)) {
            var vis = bs.getValue(SmallWindTurbineBlock.POWER_VISUAL_STATE);
            if (vis == de.mts.syscore.power.platform.cabinet.blockstate.SwitchboardVisualState.OFF
                    || vis == de.mts.syscore.power.platform.cabinet.blockstate.SwitchboardVisualState.IDLE
                    || vis == de.mts.syscore.power.platform.cabinet.blockstate.SwitchboardVisualState.LOCKOUT) {
                return 0.0;
            }
        }
        return 18.0;
    }

    @Override
    public void submit(
            RenderState rs,
            PoseStack poseStack,
            SubmitNodeCollector collector,
            CameraRenderState cameraState
    ) {
        if (!rs.visible) {
            return;
        }
        poseStack.pushPose();
        poseStack.translate(0.5f, 2.5f, 0.5f);
        poseStack.mulPose(Axis.YP.rotationDegrees(rs.angleDeg));

        final int light = rs.lightCoords;
        collector.submitCustomGeometry(poseStack, KineticVoxelHelper.SOLID_RENDER_TYPE, (pose, vc) -> {
            int overlay = OverlayTexture.NO_OVERLAY;
            // Cross struts
            KineticVoxelHelper.drawShadedBox(pose, vc, -0.44f, -0.05f, -0.05f, 0.44f, 0.05f, 0.05f,
                    RGB_STRUT, light, overlay);
            KineticVoxelHelper.drawShadedBox(pose, vc, -0.05f, -0.05f, -0.44f, 0.05f, 0.05f, 0.44f,
                    RGB_STRUT, light, overlay);
            // 3 vertical swept blades with amber tip caps
            for (int i = 0; i < 3; i++) {
                float rad = (float) Math.toRadians(i * 120.0);
                float cx = (float) Math.cos(rad) * 0.44f;
                float cz = (float) Math.sin(rad) * 0.44f;
                KineticVoxelHelper.drawShadedBox(pose, vc, cx - 0.07f, -0.34f, cz - 0.07f,
                        cx + 0.07f, 0.34f, cz + 0.07f, RGB_BLADE, light, overlay);
                KineticVoxelHelper.drawShadedBox(pose, vc, cx - 0.07f, 0.34f, cz - 0.07f,
                        cx + 0.07f, 0.44f, cz + 0.07f, RGB_TIP, light, overlay);
                KineticVoxelHelper.drawShadedBox(pose, vc, cx - 0.07f, -0.44f, cz - 0.07f,
                        cx + 0.07f, -0.34f, cz + 0.07f, RGB_TIP, light, overlay);
            }
        });
        poseStack.popPose();
    }
}
