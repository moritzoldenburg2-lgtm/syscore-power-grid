package de.mts.syscore.power.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import de.mts.syscore.power.client.SysCorePowerClientConfig;
import de.mts.syscore.power.client.screen.GeneratorClientData;
import de.mts.syscore.power.core.generation.GeneratorFamily;
import de.mts.syscore.power.platform.generation.GeneratorBlock;
import de.mts.syscore.power.platform.generation.GeneratorBlockEntity;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Distance-culled (&lt; 32 blocks) rotating flywheel / shaft indicator BER for
 * {@link GeneratorFamily#SYNC_TURBINE} and {@link GeneratorFamily#SYNCHRONOUS_CONDENSER} only.
 */
public final class GeneratorKineticRenderer
        implements BlockEntityRenderer<GeneratorBlockEntity, GeneratorKineticRenderer.RenderState> {

    public static final int VIEW_DISTANCE = 32;
    private static final int RGB_SHAFT = 0x93A6C0;
    private static final int RGB_MARKER = 0xE0A82E;

    public GeneratorKineticRenderer(BlockEntityRendererProvider.Context context) {
    }

    public static final class RenderState extends BlockEntityRenderState {
        boolean visible;
        Direction facing = Direction.NORTH;
        float angleDeg;
    }

    @Override
    public int getViewDistance() {
        return VIEW_DISTANCE;
    }

    @Override
    public RenderState createRenderState() {
        return new RenderState();
    }

    @Override
    public void extractRenderState(
            GeneratorBlockEntity be,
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
        GeneratorFamily fam = be.state().spec().family();
        if (fam != GeneratorFamily.SYNC_TURBINE && fam != GeneratorFamily.SYNCHRONOUS_CONDENSER) {
            rs.visible = false;
            return;
        }
        BlockState bs = be.getBlockState();
        if (fam.isMultiblock() && bs.hasProperty(GeneratorBlock.FORMED) && !bs.getValue(GeneratorBlock.FORMED)) {
            rs.visible = false;
            return;
        }
        GeneratorClientData sync = GeneratorClientData.getIfPresent(be.getBlockPos());
        double hz = sync != null ? sync.rotorHz() : fallbackHzFromState(bs);
        if (hz <= 0.1) {
            rs.visible = false;
            return;
        }
        rs.visible = true;
        rs.facing = bs.hasProperty(GeneratorBlock.FACING) ? bs.getValue(GeneratorBlock.FACING) : Direction.NORTH;
        rs.angleDeg = KineticVoxelHelper.angleFromRpm(hz * 2.5, (be.getBlockPos().asLong() & 0xFFL));
    }

    /** Chunk-load rotor frequency fallback before first sync packet arrives. */
    public static double fallbackHzFromState(BlockState bs) {
        if (bs.hasProperty(GeneratorBlock.FORMED) && !bs.getValue(GeneratorBlock.FORMED)) {
            return 0.0;
        }
        if (bs.hasProperty(GeneratorBlock.LOTO_LOCKED) && bs.getValue(GeneratorBlock.LOTO_LOCKED)) {
            return 0.0;
        }
        if (bs.hasProperty(GeneratorBlock.POWER_VISUAL_STATE)
                && bs.getValue(GeneratorBlock.POWER_VISUAL_STATE)
                == de.mts.syscore.power.platform.cabinet.blockstate.SwitchboardVisualState.ONLINE) {
            return 50.0;
        }
        return 0.0;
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
        poseStack.translate(0.5f, 0.5f, 0.5f);
        float yaw = switch (rs.facing) {
            case SOUTH -> 180.0f;
            case WEST -> 90.0f;
            case EAST -> -90.0f;
            default -> 0.0f;
        };
        poseStack.mulPose(Axis.YP.rotationDegrees(yaw));
        poseStack.translate(0.0f, 0.0f, -0.52f);
        poseStack.mulPose(Axis.ZP.rotationDegrees(rs.angleDeg));

        final int light = rs.lightCoords;
        collector.submitCustomGeometry(poseStack, KineticVoxelHelper.SOLID_RENDER_TYPE, (pose, vc) -> {
            int overlay = OverlayTexture.NO_OVERLAY;
            KineticVoxelHelper.drawShadedBox(pose, vc, -0.18f, -0.05f, -0.04f, 0.18f, 0.05f, 0.04f,
                    RGB_SHAFT, light, overlay);
            KineticVoxelHelper.drawShadedBox(pose, vc, -0.05f, -0.18f, -0.04f, 0.05f, 0.18f, 0.04f,
                    RGB_SHAFT, light, overlay);
            KineticVoxelHelper.drawShadedBox(pose, vc, 0.10f, -0.05f, -0.05f, 0.18f, 0.05f, 0.05f,
                    RGB_MARKER, light, overlay);
        });
        poseStack.popPose();
    }
}
