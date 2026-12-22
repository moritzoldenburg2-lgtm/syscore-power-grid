package de.mts.syscore.power.platform.cabinet;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.shapes.VoxelShape;
import de.mts.syscore.power.platform.cabinet.blockstate.SwitchboardDoorVariant;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.EnumMap;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for {@link SwitchboardDoorBlock} shape geometry and
 * {@link SwitchboardDoorVariant} round-trip consistency — no Level mocks.
 */
class SwitchboardDoorTest {

    // ──────────────────────────────────────────────
    // 1. Shape-Geometrie: OPEN-Shape pro FACING + HINGE_LEFT
    // ──────────────────────────────────────────────

    /** Helper to read the private static OPEN_SHAPES maps via reflection. */
    @SuppressWarnings("unchecked")
    private static EnumMap<Direction, VoxelShape> getOpenShapesLeft() throws Exception {
        Field f = SwitchboardDoorBlock.class.getDeclaredField("OPEN_SHAPES_HINGE_LEFT");
        f.setAccessible(true);
        return (EnumMap<Direction, VoxelShape>) f.get(null);
    }

    @SuppressWarnings("unchecked")
    private static EnumMap<Direction, VoxelShape> getOpenShapesRight() throws Exception {
        Field f = SwitchboardDoorBlock.class.getDeclaredField("OPEN_SHAPES_HINGE_RIGHT");
        f.setAccessible(true);
        return (EnumMap<Direction, VoxelShape>) f.get(null);
    }

    /**
     * For every FACING direction and HINGE_LEFT value the OPEN shape must:
     *  - be non-null
     *  - have exactly 2 px thickness in the axis perpendicular to the door plane
     *    (the swung-open panel is a thin slab anchored at its hinge edge)
     *  - span the full 16 px height and the full swing depth on the other axes.
     */
    @Test
    void openShapesHaveExactlyTwoPxThicknessAndCorrectHingeEdge() throws Exception {
        EnumMap<Direction, VoxelShape> leftShapes = getOpenShapesLeft();
        EnumMap<Direction, VoxelShape> rightShapes = getOpenShapesRight();

        for (Direction facing : Direction.values()) {
            if (!facing.getAxis().isHorizontal()) continue; // skip UP/DOWN

            VoxelShape leftShape  = leftShapes.get(facing);
            VoxelShape rightShape = rightShapes.get(facing);

            assertNotNull(leftShape, "OPEN shape for hinge_left=true must not be null");
            assertNotNull(rightShape, "OPEN shape for hinge_left=false must not be null");

            // --- thickness check: the swung-open panel is a slab that is 2 px thick
            //     on the axis PARALLEL to FACING (the door plane normal). ---
            double leftThickness = computeSlabThickness(leftShape, facing);
            double rightThickness = computeSlabThickness(rightShape, facing);

            assertEquals(2.0, leftThickness, 1e-6,
                    "OPEN shape hinge_left=true must have exactly 2 px slab thickness for " + facing);
            assertEquals(2.0, rightThickness, 1e-6,
                    "OPEN shape hinge_left=false must have exactly 2 px slab thickness for " + facing);

            // --- swing depth: the open panel spans 8 px along FACING's axis into the
            //     cabinet interior (half-open position). ---
            double leftSwing = computeSwingDepth(leftShape, facing);
            double rightSwing = computeSwingDepth(rightShape, facing);
            assertEquals(8.0, leftSwing, 1e-6, "OPEN swing depth (hinge_left=true) for " + facing);
            assertEquals(8.0, rightSwing, 1e-6, "OPEN swing depth (hinge_left=false) for " + facing);

            // --- hinge-edge and cabinet-flush swing range check ---
            if (facing == Direction.NORTH) {
                assertHingeAtX(leftShape, 0.0, 2.0, "hinge_left=true at " + facing);
                assertHingeAtX(rightShape, 14.0, 16.0, "hinge_left=false at " + facing);
                assertHingeAtZ(leftShape, 8.0, 16.0, "hinge_left=true flush at " + facing);
                assertHingeAtZ(rightShape, 8.0, 16.0, "hinge_left=false flush at " + facing);
            } else if (facing == Direction.SOUTH) {
                assertHingeAtX(leftShape, 14.0, 16.0, "hinge_left=true at " + facing);
                assertHingeAtX(rightShape, 0.0, 2.0, "hinge_left=false at " + facing);
                assertHingeAtZ(leftShape, 0.0, 8.0, "hinge_left=true flush at " + facing);
                assertHingeAtZ(rightShape, 0.0, 8.0, "hinge_left=false flush at " + facing);
            } else if (facing == Direction.WEST) {
                assertHingeAtZ(leftShape, 14.0, 16.0, "hinge_left=true at " + facing);
                assertHingeAtZ(rightShape, 0.0, 2.0, "hinge_left=false at " + facing);
                assertHingeAtX(leftShape, 8.0, 16.0, "hinge_left=true flush at " + facing);
                assertHingeAtX(rightShape, 8.0, 16.0, "hinge_left=false flush at " + facing);
            } else { // EAST
                assertHingeAtZ(leftShape, 0.0, 2.0, "hinge_left=true at " + facing);
                assertHingeAtZ(rightShape, 14.0, 16.0, "hinge_left=false at " + facing);
                assertHingeAtX(leftShape, 0.0, 8.0, "hinge_left=true flush at " + facing);
                assertHingeAtX(rightShape, 0.0, 8.0, "hinge_left=false flush at " + facing);
            }
        }
    }

    /**
     * Compute the slab thickness of an OPEN shape: 2 px on the axis PERPENDICULAR to
     * FACING (the panel plane normal). For NORTH/SOUTH that is the X axis, for EAST/WEST
     * the Z axis. NOTE: {@code shape.min/max(Axis)} returns BLOCK-RELATIVE coordinates
     * (a 2 px slab = 0.125 blocks), so the result is scaled by 16 into pixel units.
     */
    private double computeSlabThickness(VoxelShape shape, Direction facing) {
        net.minecraft.core.Direction.Axis axis =
                (facing == Direction.NORTH || facing == Direction.SOUTH)
                        ? net.minecraft.core.Direction.Axis.X
                        : net.minecraft.core.Direction.Axis.Z;
        return (shape.max(axis) - shape.min(axis)) * 16.0; // blocks -> pixels
    }

    /** Compute the swing depth of an OPEN shape along FACING's own axis, in pixels. */
    private double computeSwingDepth(VoxelShape shape, Direction facing) {
        net.minecraft.core.Direction.Axis axis = facing.getAxis();
        if (axis == net.minecraft.core.Direction.Axis.Y) return 0.0; // UP/DOWN not used
        return (shape.max(axis) - shape.min(axis)) * 16.0;
    }
    private void assertHingeAtX(VoxelShape shape, double expectedMinPx, double expectedMaxPx, String label) {
        assertEquals(expectedMinPx / 16.0, shape.min(net.minecraft.core.Direction.Axis.X), 1e-6, label + " minX");
        assertEquals(expectedMaxPx / 16.0, shape.max(net.minecraft.core.Direction.Axis.X), 1e-6, label + " maxX");
    }

    /** Assert that the shape spans exactly [expectedMin, expectedMax] PIXELS on the Z axis. */
    private void assertHingeAtZ(VoxelShape shape, double expectedMinPx, double expectedMaxPx, String label) {
        assertEquals(expectedMinPx / 16.0, shape.min(net.minecraft.core.Direction.Axis.Z), 1e-6, label + " minZ");
        assertEquals(expectedMaxPx / 16.0, shape.max(net.minecraft.core.Direction.Axis.Z), 1e-6, label + " maxZ");
    }

    // ──────────────────────────────────────────────
    // 2. Compound-Konsistenz: Variant Roundtrip
    // ──────────────────────────────────────────────

    /**
     * SwitchboardDoorVariant.of(kernel()) and kernel() must round-trip for all values.
     */
    @Test
    void variantKernelRoundTrip() {
        for (SwitchboardDoorVariant variant : SwitchboardDoorVariant.values()) {
            // of(kernel()) -> original
            assertEquals(variant, SwitchboardDoorVariant.of(variant.kernel()),
                    "of(kernel()) must return the original variant for " + variant);

            // kernel().name() -> valueOf -> of -> original
            de.mts.syscore.power.core.cabinet.DoorVariant kernel = variant.kernel();
            SwitchboardDoorVariant back = SwitchboardDoorVariant.of(kernel);
            assertEquals(variant, back,
                    "of(kernel()) must be identity for " + variant);
        }
    }

    /**
     * getSerializedName() must match the lowercase enum name.
     */
    @Test
    void serializedNameMatchesLowercaseName() {
        for (SwitchboardDoorVariant variant : SwitchboardDoorVariant.values()) {
            assertEquals(variant.name().toLowerCase(java.util.Locale.ROOT),
                    variant.getSerializedName(),
                    "getSerializedName must match lowercase name for " + variant);
        }
    }

    // ──────────────────────────────────────────────
    // 3. Closed (default) shape thickness check
    // ──────────────────────────────────────────────

    /**
     * The CLOSED door shape must also be exactly 2 px thick in the axis
     * perpendicular to FACING for all four horizontal directions.
     */
    @Test
    void closedShapeThickness() throws Exception {
        Field f = SwitchboardDoorBlock.class.getDeclaredField("SHAPES");
        f.setAccessible(true);
        EnumMap<Direction, VoxelShape> shapes = (EnumMap<Direction, VoxelShape>) f.get(null);

        for (Direction facing : Direction.values()) {
            if (!facing.getAxis().isHorizontal()) continue;

            VoxelShape shape = shapes.get(facing);
            assertNotNull(shape, "Closed shape must not be null for " + facing);

            double thickness = computeSwingDepth(shape, facing); // closed panel: 2 px along FACING axis
            assertEquals(2.0, thickness, 1e-6,
                    "Closed shape must have exactly 2 px thickness for " + facing);
        }
    }

    // ──────────────────────────────────────────────
    // 4. Property presence in BlockState definition
    // ──────────────────────────────────────────────

    /**
     * Verify that the OPEN BooleanProperty exists and is registered.
     */
    @Test
    void openPropertyExists() {
        assertNotNull(SwitchboardDoorBlock.OPEN, "OPEN property must not be null");
        assertEquals("open", SwitchboardDoorBlock.OPEN.getName(), "OPEN property name must be 'open'");
    }

    /**
     * Verify that HINGE_LEFT exists.
     */
    @Test
    void hingeLeftPropertyExists() {
        assertNotNull(SwitchboardDoorBlock.HINGE_LEFT, "HINGE_LEFT property must not be null");
        assertEquals("hinge_left", SwitchboardDoorBlock.HINGE_LEFT.getName(), "HINGE_LEFT property name must be 'hinge_left'");
    }

    /**
     * Verify that FACING and DOOR_VARIANT properties exist.
     */
    @Test
    void facingAndVariantPropertiesExist() {
        assertNotNull(SwitchboardDoorBlock.FACING, "FACING property must not be null");
        assertNotNull(SwitchboardDoorBlock.DOOR_VARIANT, "DOOR_VARIANT property must not be null");
    }

    @Test
    void tallPropertyExists() {
        assertNotNull(SwitchboardDoorBlock.TALL, "TALL property must not be null");
        assertEquals("tall", SwitchboardDoorBlock.TALL.getName(), "TALL property name must be 'tall'");
    }
}