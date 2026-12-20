package de.mts.syscore.power.core.cabinet;

/**
 * Bus-connection shape of a switchboard cabinet derived from its left/right neighbours
 * (pure Java, zero BlockState overhead).
 */
public enum ConnectedBusShape {

    /** No same-tier neighbour on either side. */
    SINGLE,

    /** Same-tier neighbour on the left side only. */
    LEFT,

    /** Same-tier neighbours on both sides. */
    CENTER,

    /** Same-tier neighbour on the right side only. */
    RIGHT;

    /**
     * Pure computation of the bus shape from neighbour flags.
     *
     * @param hasLeftNeighbor  same {@code VoltageTier} and facing on the left
     * @param hasRightNeighbor same {@code VoltageTier} and facing on the right
     */
    public static ConnectedBusShape compute(boolean hasLeftNeighbor, boolean hasRightNeighbor) {
        if (hasLeftNeighbor && hasRightNeighbor) {
            return CENTER;
        }
        if (hasLeftNeighbor) {
            return LEFT;
        }
        if (hasRightNeighbor) {
            return RIGHT;
        }
        return SINGLE;
    }
}