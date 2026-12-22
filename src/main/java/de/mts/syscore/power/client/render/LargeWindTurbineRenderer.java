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
        double rpm = sync != null ? sync.rotorRpm() : 14.0;
        int tierLevel = bs.getBlock() instanceof LargeWindTurbineControllerBlock b ? b.tier().tierLevel() : 3;

        rs.visible = true;
        rs.facing = facing;
        rs.offsetX = (hub.getX() - base.getX()) + 0.5f;
        rs.offsetY = (hub.getY() - base.getY()) + 0.5f;
        rs.offsetZ = (hub.getZ() - base.getZ()) + 0.5f;
        rs.angleDeg = KineticVoxelHelper.angleFromRpm(rpm, (base.asLong() & 0xFFL));
        rs.tipRgb = tierLevel >= 5 ? RGB_TIP_RED : RGB_TIP_AMBER;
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
        collector.submitCustomGeometry(poseStack, KineticVoxelHelper.SOLID_RENDER_TYPE, (pose, vc) -> {
            int overlay = OverlayTexture.NO_OVERLAY;
            // Nose cone hub
            KineticVoxelHelper.drawShadedBox(pose, vc, -0.32f, -0.32f, -0.55f, 0.32f, 0.32f, 0.35f,
                    RGB_HUB, light, overlay);
            // 3 blades rotated 120 degrees apart
            for (int i = 0; i < 3; i++) {
                float rad = (float) Math.toRadians(i * 120.0);
                float cos = (float) Math.cos(rad);
                float sin = (float) Math.sin(rad);
                // Sample blade along segmented boxes so no extra PoseStack push inside callback is needed.
                for (int seg = 0; seg < 6; seg++) {
                    float d = 0.45f + seg * 0.65f;
                    float halfW = Math.max(0.14f, 0.28f - seg * 0.025f);
                    float cx = cos * d;
                    float cy = sin * d;
                    int col = seg == 5 ? tipRgb : RGB_BLADE;
                    KineticVoxelHelper.drawShadedBox(pose, vc,
                            cx - halfW, cy - halfW, -0.26f,
                            cx + halfW, cy + halfW, -0.06f,
                            col, light, overlay);
                }
            }
        });
        poseStack.popPose();
    }
}
