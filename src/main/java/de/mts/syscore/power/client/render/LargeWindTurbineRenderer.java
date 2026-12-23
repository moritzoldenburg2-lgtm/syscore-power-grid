package de.mts.syscore.power.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import de.mts.syscore.power.client.SysCorePowerClientConfig;
import de.mts.syscore.power.client.screen.RenewableClientData;
import de.mts.syscore.power.platform.renewable.LargeWindTurbineControllerBlock;
import de.mts.syscore.power.platform.renewable.LargeWindTurbineControllerBlockEntity;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Distance-culled (&lt; 96 blocks) 3-blade rotor BER for 3x5x3 large wind turbines (PT3..PT5).
 * Tip colors: amber {@code #E0A82E} for PT3/PT4, signal red {@code #C93B3B} for PT5.
 */
public final class LargeWindTurbineRenderer
        implements BlockEntityRenderer<LargeWindTurbineControllerBlockEntity, LargeWindTurbineRenderer.RenderState> {

    public static final int VIEW_DISTANCE = 96;
    private static final int RGB_HUB = 0x5B6B85;
    private static final int RGB_BLADE = 0xCBD9EB;
    private static final int RGB_TIP_AMBER = 0xE0A82E;
    private static final int RGB_TIP_RED = 0xC93B3B;

    public LargeWindTurbineRenderer(BlockEntityRendererProvider.Context context) {
    }

    public static final class RenderState extends BlockEntityRenderState {
        boolean visible;
        Direction facing = Direction.NORTH;
        float offsetX;
        float offsetY;
        float offsetZ;
        float angleDeg;
        int tipRgb = RGB_TIP_AMBER;
    }

    @Override
    public int getViewDistance() {
        return VIEW_DISTANCE;
    }

    @Override
    public AABB getRenderBoundingBox(LargeWindTurbineControllerBlockEntity blockEntity) {
        return new AABB(blockEntity.getBlockPos()).inflate(8.0, 10.0, 8.0);
    }

    @Override
    public RenderState createRenderState() {
        return new RenderState();
    }

    @Override
    public void extractRenderState(
            LargeWindTurbineControllerBlockEntity be,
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
        boolean formed = bs.hasProperty(LargeWindTurbineControllerBlock.FORMED)
                && bs.getValue(LargeWindTurbineControllerBlock.FORMED);
        if (!formed) {
            rs.visible = false;
            return;
        }
        Direction facing = bs.hasProperty(LargeWindTurbineControllerBlock.FACING)
                ? bs.getValue(LargeWindTurbineControllerBlock.FACING) : Direction.NORTH;
        BlockPos base = be.getBlockPos();
        BlockPos hub = be.resolveRotorHubPos().relative(facing, 1);
        RenewableClientData sync = RenewableClientData.getIfPresent(base);
        double rpm = sync != null ? sync.rotorRpm() : fallbackRpmFromState(bs);
        int tierLevel = bs.getBlock() instanceof LargeWindTurbineControllerBlock b ? b.tier().tierLevel() : 3;

        rs.visible = true;
        rs.facing = facing;
        rs.offsetX = (hub.getX() - base.getX()) + 0.5f;
        rs.offsetY = (hub.getY() - base.getY()) + 0.5f;
        rs.offsetZ = (hub.getZ() - base.getZ()) + 0.5f;
        rs.angleDeg = KineticVoxelHelper.angleFromRpm(rpm, (base.asLong() & 0xFFL));
        rs.tipRgb = tierLevel >= 5 ? RGB_TIP_RED : RGB_TIP_AMBER;
    }

    /** Chunk-load RPM fallback before first sync packet arrives. */
    public static double fallbackRpmFromState(BlockState bs) {
        if (bs.hasProperty(LargeWindTurbineControllerBlock.FORMED)
                && !bs.getValue(LargeWindTurbineControllerBlock.FORMED)) {
            return 0.0;
        }
        if (bs.hasProperty(LargeWindTurbineControllerBlock.LOTO_LOCKED)
                && bs.getValue(LargeWindTurbineControllerBlock.LOTO_LOCKED)) {
            return 0.0;
        }
        if (bs.hasProperty(LargeWindTurbineControllerBlock.POWER_VISUAL_STATE)) {
            var vis = bs.getValue(LargeWindTurbineControllerBlock.POWER_VISUAL_STATE);
            if (vis == de.mts.syscore.power.platform.cabinet.blockstate.SwitchboardVisualState.OFF
                    || vis == de.mts.syscore.power.platform.cabinet.blockstate.SwitchboardVisualState.IDLE
                    || vis == de.mts.syscore.power.platform.cabinet.blockstate.SwitchboardVisualState.LOCKOUT) {
                return 0.0;
            }
        }
        return 14.0;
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
        poseStack.translate(rs.offsetX, rs.offsetY, rs.offsetZ);
        float yaw = switch (rs.facing) {
            case SOUTH -> 180.0f;
            case WEST -> 90.0f;
            case EAST -> -90.0f;
            default -> 0.0f;
        };
        poseStack.mulPose(Axis.YP.rotationDegrees(yaw));
        poseStack.mulPose(Axis.ZP.rotationDegrees(rs.angleDeg));

        final int tipRgb = rs.tipRgb;
        final int light = rs.lightCoords;
        // Center nose cone hub
        collector.submitCustomGeometry(poseStack, KineticVoxelHelper.SOLID_RENDER_TYPE, (pose, vc) -> {
            KineticVoxelHelper.drawShadedBox(pose, vc, -0.34f, -0.34f, -0.58f, 0.34f, 0.34f, 0.36f,
                    RGB_HUB, light, OverlayTexture.NO_OVERLAY);
        });
        // 3 solid continuous tapered blades rotated cleanly via PoseStack (zero stair-stepping/gaps)
        for (int i = 0; i < 3; i++) {
            poseStack.pushPose();
            poseStack.mulPose(Axis.ZP.rotationDegrees(i * 120.0f));
            collector.submitCustomGeometry(poseStack, KineticVoxelHelper.SOLID_RENDER_TYPE, (pose, vc) -> {
                int overlay = OverlayTexture.NO_OVERLAY;
                // Root collar
                KineticVoxelHelper.drawShadedBox(pose, vc, -0.20f, 0.25f, -0.28f, 0.20f, 0.90f, -0.04f,
                        RGB_HUB, light, overlay);
                // Inner blade section
                KineticVoxelHelper.drawShadedBox(pose, vc, -0.26f, 0.85f, -0.25f, 0.26f, 2.05f, -0.07f,
                        RGB_BLADE, light, overlay);
                // Mid blade section (tapered)
                KineticVoxelHelper.drawShadedBox(pose, vc, -0.21f, 2.00f, -0.24f, 0.21f, 3.10f, -0.08f,
                        RGB_BLADE, light, overlay);
                // Outer blade section (tapered)
                KineticVoxelHelper.drawShadedBox(pose, vc, -0.16f, 3.05f, -0.23f, 0.16f, 3.75f, -0.09f,
                        RGB_BLADE, light, overlay);
                // Warning tip cap (amber PT3/PT4, signal red PT5)
                KineticVoxelHelper.drawShadedBox(pose, vc, -0.14f, 3.70f, -0.24f, 0.14f, 4.18f, -0.08f,
                        tipRgb, light, overlay);
            });
            poseStack.popPose();
        }
        poseStack.popPose();
    }
}
