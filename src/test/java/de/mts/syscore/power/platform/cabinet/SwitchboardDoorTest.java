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
        Field f = SwitchboardDoorBlock.class.getDeclaredField("OPEN_SHAPES_LEFT");
        f.setAccessible(true);
        return (EnumMap<Direction, VoxelShape>) f.get(null);
    }

    @SuppressWarnings("unchecked")
    private static EnumMap<Direction, VoxelShape> getOpenShapesRight() throws Exception {
        Field f = SwitchboardDoorBlock.class.getDeclaredField("OPEN_SHAPES_RIGHT");
        f.setAccessible(true);
        return (EnumMap<Direction, VoxelShape>) f.get(null);
    }

    /**
     * For every FACING direction and HINGE_LEFT value the OPEN shape must:
     *  - be non-null
     *  - have exactly 2 px thickness in the axis perpendicular to the door plane
     *  - sit at the correct hinge edge (left = counter-clockwise neighbour of FACING,
     *    right = clockwise).
     */
    @Test
    void openShapesHaveExactlyTwoPxThicknessAndCorrectHingeEdge() throws Exception {
        EnumMap<Direction, VoxelShape> leftShapes = getOpenShapesLeft();
        EnumMap<Direction, VoxelShape> rightShapes = getOpenShapesRight();

        for (Direction facing : Direction.values()) {
            if (!facing.getAxis().isHorizontal()) continue; // skip UP/DOWN

            VoxelShape leftShape  = leftShapes.get(facing);
            VoxelShape rightShape = rightShapes.get(facing);

            assertNotNull(leftShape, "OPEN shape for hinge_left=false must not be null");
            assertNotNull(rightShape, "OPEN shape for hinge_left=true must not be null");

            // --- thickness check (exactly 2 px in the axis perpendicular to door plane) ---
            double leftThickness = computeThickness(leftShape, facing);
            double rightThickness = computeThickness(rightShape, facing);

            assertEquals(2.0, leftThickness, 1e-6,
                    "OPEN shape hinge_left=false must have exactly 2 px thickness for " + facing);
            assertEquals(2.0, rightThickness, 1e-6,
                    "OPEN shape hinge_left=true must have exactly 2 px thickness for " + facing);

            // --- hinge-edge check ---
            Direction leftEdge = facing.getCounterClockWise();
            Direction rightEdge = facing.getClockWise();

            if (leftEdge == Direction.NORTH || leftEdge == Direction.SOUTH) {
                // Hinge is on the Z-axis side
                assertHingeAtZ(leftShape, 14.0, 16.0, "hinge_left=false at " + facing);
                assertHingeAtZ(rightShape, 0.0, 2.0, "hinge_left=true at " + facing);
            } else {
                // Hinge is on the X-axis side
                assertHingeAtX(leftShape, 14.0, 16.0, "hinge_left=false at " + facing);
                assertHingeAtX(rightShape, 0.0, 2.0, "hinge_left=true at " + facing);
            }
        }
    }

    /** Compute the thickness of a VoxelShape along the axis perpendicular to FACING. */
    private double computeThickness(VoxelShape shape, Direction facing) {
        // The door plane is perpendicular to FACING. Thickness = max - min on that axis.
        double min, max;
        switch (facing.getAxis()) {
            case X:
                min = shape.minX();
                max = shape.maxX();
                break;
            case Z:
                min = shape.minZ();
                max = shape.maxZ();
                break;
            default:
                return 0.0; // UP/DOWN not used for doors
        }
        return max - min;
    }

    /** Assert that the shape spans exactly [expectedMin, expectedMax] on the X axis. */
    private void assertHingeAtX(VoxelShape shape, double expectedMin, double expectedMax, String label) {
        assertEquals(expectedMin, shape.minX(), 1e-6, label + " minX");
        assertEquals(expectedMax, shape.maxX(), 1e-6, label + " maxX");
    }

    /** Assert that the shape spans exactly [expectedMin, expectedMax] on the Z axis. */
    private void assertHingeAtZ(VoxelShape shape, double expectedMin, double expectedMax, String label) {
        assertEquals(expectedMin, shape.minZ(), 1e-6, label + " minZ");
        assertEquals(expectedMax, shape.maxZ(), 1e-6, label + " maxZ");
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

            double thickness = computeThickness(shape, facing);
            assertEquals(2.0, thickness, 1e-6,
                    "Closed shape must have exactly 2 px thickness for " + facing);
        }
    }

    // ──────────────────────────────────────────────
    // 4. OPEN property presence in BlockState def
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
}
