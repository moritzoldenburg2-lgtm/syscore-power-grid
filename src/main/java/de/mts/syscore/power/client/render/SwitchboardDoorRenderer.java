package de.mts.syscore.power.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import de.mts.syscore.power.client.SysCorePowerClientConfig;
import de.mts.syscore.power.platform.cabinet.SwitchboardDoorBlock;
import de.mts.syscore.power.platform.cabinet.SwitchboardDoorBlockEntity;
import de.mts.syscore.power.platform.cabinet.blockstate.SwitchboardDoorVariant;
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
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.WeakHashMap;

/**
 * Distance-culled (&lt; 32 blocks) 5-tick swing animation overlay for HV switchboard doors.
 * Renders only while actively swinging between closed (0 deg) and open (90 deg) so settled
 * doors stay strictly on the zero-overhead vanilla BlockState model.
 */
public final class SwitchboardDoorRenderer
        implements BlockEntityRenderer<SwitchboardDoorBlockEntity, SwitchboardDoorRenderer.RenderState> {

    public static final int VIEW_DISTANCE = 32;
    private static final double SWING_DURATION_NS = 0.25 * 1.0e9; // 5 ticks at 20 TPS
    private static final int RGB_DOOR = 0x414D61;
    private static final int RGB_EDGE = 0x5B6B85;

    private static final class AnimState {
        boolean lastOpen;
        long transitionStartNs;
        float startAngle;
        float targetAngle;
    }

    private final WeakHashMap<SwitchboardDoorBlockEntity, AnimState> animations = new WeakHashMap<>();

    public SwitchboardDoorRenderer(BlockEntityRendererProvider.Context context) {
    }

    public static final class RenderState extends BlockEntityRenderState {
        boolean visible;
        Direction facing = Direction.NORTH;
        boolean hingeLeft;
        float angleDeg;
        boolean windowed;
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
            SwitchboardDoorBlockEntity be,
            RenderState rs,
            float partialTick,
            Vec3 cameraPosition,
            @Nullable ModelFeatureRenderer.CrumblingOverlay breakProgress
    ) {
        BlockEntityRenderState.extractBase(be, rs, breakProgress);
        if (!SysCorePowerClientConfig.doorSwingAnimationEnabled()) {
            rs.visible = false;
            return;
        }
        BlockState bs = be.getBlockState();
        if (!(bs.getBlock() instanceof SwitchboardDoorBlock)) {
            rs.visible = false;
            return;
        }
        boolean open = bs.getValue(SwitchboardDoorBlock.OPEN);
        long now = System.nanoTime();
        AnimState anim = animations.computeIfAbsent(be, k -> {
            AnimState a = new AnimState();
            a.lastOpen = open;
            a.startAngle = open ? 90.0f : 0.0f;
            a.targetAngle = a.startAngle;
            a.transitionStartNs = now - (long) SWING_DURATION_NS;
            return a;
        });
        if (anim.lastOpen != open) {
            float progress = Math.min(1.0f, Math.max(0.0f, (float) ((now - anim.transitionStartNs) / SWING_DURATION_NS)));
            float current = anim.startAngle + (anim.targetAngle - anim.startAngle) * progress;
            anim.lastOpen = open;
            anim.startAngle = current;
            anim.targetAngle = open ? 90.0f : 0.0f;
            anim.transitionStartNs = now;
        }
        double elapsed = now - anim.transitionStartNs;
        if (elapsed >= SWING_DURATION_NS) {
            rs.visible = false;
            return;
        }
        float t = Math.min(1.0f, Math.max(0.0f, (float) (elapsed / SWING_DURATION_NS)));
        float smooth = t * t * (3.0f - 2.0f * t);
        rs.visible = true;
        rs.facing = bs.getValue(SwitchboardDoorBlock.FACING);
        rs.hingeLeft = bs.getValue(SwitchboardDoorBlock.HINGE_LEFT);
        rs.angleDeg = anim.startAngle + (anim.targetAngle - anim.startAngle) * smooth;
        rs.windowed = bs.getValue(SwitchboardDoorBlock.DOOR_VARIANT) == SwitchboardDoorVariant.WINDOWED;
        BlockPos ignored = be.getBlockPos();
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
        poseStack.translate(0.5f, 0.0f, 0.5f);
        float yaw = switch (rs.facing) {
            case SOUTH -> 180.0f;
            case WEST -> 90.0f;
            case EAST -> -90.0f;
            default -> 0.0f;
        };
        poseStack.mulPose(Axis.YP.rotationDegrees(yaw));
        float hingeX = rs.hingeLeft ? -0.5f : 0.5f;
        poseStack.translate(hingeX, 0.0f, 0.4375f);
        poseStack.mulPose(Axis.YP.rotationDegrees(rs.hingeLeft ? -rs.angleDeg : rs.angleDeg));

        final float x0 = rs.hingeLeft ? 0.0f : -1.0f;
        final float x1 = rs.hingeLeft ? 1.0f : 0.0f;
        final boolean windowed = rs.windowed;
        final int light = rs.lightCoords;
        collector.submitCustomGeometry(poseStack, KineticVoxelHelper.SOLID_RENDER_TYPE, (pose, vc) -> {
            int overlay = OverlayTexture.NO_OVERLAY;
            if (windowed) {
                KineticVoxelHelper.drawShadedBox(pose, vc, x0, 0.0f, -0.0625f, x1, 0.25f, 0.0625f,
                        RGB_DOOR, light, overlay);
                KineticVoxelHelper.drawShadedBox(pose, vc, x0, 0.75f, -0.0625f, x1, 1.0f, 0.0625f,
                        RGB_DOOR, light, overlay);
                KineticVoxelHelper.drawShadedBox(pose, vc, x0, 0.25f, -0.0625f, x0 + 0.18f, 0.75f, 0.0625f,
                        RGB_EDGE, light, overlay);
                KineticVoxelHelper.drawShadedBox(pose, vc, x1 - 0.18f, 0.25f, -0.0625f, x1, 0.75f, 0.0625f,
                        RGB_EDGE, light, overlay);
            } else {
                KineticVoxelHelper.drawShadedBox(pose, vc, x0, 0.0f, -0.0625f, x1, 1.0f, 0.0625f,
                        RGB_DOOR, light, overlay);
            }
        });
        poseStack.popPose();
    }
}
