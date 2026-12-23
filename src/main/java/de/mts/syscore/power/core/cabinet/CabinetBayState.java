package de.mts.syscore.power.core.cabinet;

import de.mts.syscore.api.LockoutReason;
import de.mts.syscore.api.key.Key;
import de.mts.syscore.api.power.VoltageTier;
import de.mts.syscore.api.tier.IPowerTier;
import de.mts.syscore.api.tier.PowerTiers;
import de.mts.syscore.power.api.cabinet.ITerminalModuleDescriptor;
import de.mts.syscore.power.api.cabinet.TerminalModuleRegistry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Pure-Java state of one switchboard bay (Schaltfeld).
 *
 * <p>Hard rule: while {@code lotoLocked} is {@code true}, every close/reset command fails
 * and {@link #isConducting()} is always {@code false}.
 */
public final class CabinetBayState {

    /** Maximum number of terminal modules per bay (matches the switchboard slot count). */
    public static final int SLOT_LIMIT = 4;

    private final IPowerTier tier;
    private CabinetRole role;
    private final List<Key> moduleKeys = new ArrayList<>();
    private BreakerPosition breakerPosition;
    private boolean lotoLocked;
    private UUID lotoActorId;
    private long wattTripLimit;
    private UflsPriority uflsPriority;
    private LockoutReason lockoutReason;
    private DoorVariant doorVariant;
    private boolean doorOpen;

    public CabinetBayState(IPowerTier tier) {
        this(tier, CabinetRole.FEEDER);
    }

    public CabinetBayState(IPowerTier tier, CabinetRole role) {
        this.tier = Objects.requireNonNull(tier, "tier");
        this.role = Objects.requireNonNull(role, "role");
        this.breakerPosition = BreakerPosition.OPEN;
        this.uflsPriority = UflsPriority.NONE;
        this.doorVariant = DoorVariant.NONE;
        this.wattTripLimit = tier.nominalWatts();
    }

    public CabinetBayState(int tierLevel) {
        this(PowerTiers.byLevel(tierLevel)
                .orElseThrow(() -> new IllegalArgumentException("Unknown power tier: PT" + tierLevel)));
    }

    // ---- configuration ----

    public IPowerTier tier() {
        return tier;
    }

    public int tierLevel() {
        return tier.tierLevel();
    }

    public CabinetRole role() {
        return role;
    }

    public void setRole(CabinetRole role) {
        this.role = Objects.requireNonNull(role, "role");
    }

    /** Returns the installed built-in terminal module kinds (external keys are omitted). */
    public List<TerminalModuleKind> modules() {
        List<TerminalModuleKind> kinds = new ArrayList<>(moduleKeys.size());
        for (Key key : moduleKeys) {
            TerminalModuleKind.fromKey(key).ifPresent(kinds::add);
        }
        return Collections.unmodifiableList(kinds);
    }

    /** Returns all installed terminal module keys (built-in and external add-ons). */
    public List<Key> installedModuleKeys() {
        return Collections.unmodifiableList(moduleKeys);
    }

    /**
     * Installs a terminal module after the hard compatibility check.
     *
     * <p>Multiple identical modules are allowed up to {@link #SLOT_LIMIT}; installation
     * fails once the slot limit is reached or the module is incompatible with the bay's
     * cabinet class / voltage.
     *
     * @return true if the module was installed
     */
    public boolean installModule(TerminalModuleKind kind) {
        return installModuleWithResult(kind).isSuccess();
    }

    /**
     * Installs an open-registry terminal module by {@link Key}.
     * Named distinctly from {@link #installModule(TerminalModuleKind)} to keep {@code installModule(null)} unambiguous.
     */
    public boolean installModuleKey(Key moduleKey) {
        return installModuleWithResult(moduleKey).isSuccess();
    }

    /**
     * Installs a terminal module and reports the exact rejection reason.
     *
     * <p>Check order: slot limit first, then cabinet class mismatch (LV vs. HV),
     * then voltage-tier restriction for 230 V / 48 V only modules.
     */
    public InstallResult installModuleWithResult(TerminalModuleKind kind) {
        Objects.requireNonNull(kind, "kind");
        return installModuleWithResult(kind.moduleKey());
    }

    /**
     * Installs an open-registry terminal module by {@link Key} and reports the exact rejection reason.
     */
    public InstallResult installModuleWithResult(Key moduleKey) {
        Objects.requireNonNull(moduleKey, "moduleKey");
        if (moduleKeys.size() >= SLOT_LIMIT) {
            return InstallResult.MODULE_FULL;
        }
        Optional<ITerminalModuleDescriptor> descOpt = TerminalModuleRegistry.get(moduleKey);
        if (descOpt.isEmpty()) {
            return InstallResult.WRONG_CLASS;
        }
        ITerminalModuleDescriptor desc = descOpt.get();
        VoltageTier voltage = tier.defaultVoltage();
        CabinetClass targetClass = CabinetClass.of(voltage);
        boolean hvCabinet = targetClass == CabinetClass.FULL_BLOCK_HV;
        if (desc.isHvClass() != hvCabinet) {
            return InstallResult.WRONG_CLASS;
        }
        if (desc.isLv230Only() && voltage != VoltageTier.AC_230V && voltage != VoltageTier.EXOTIC_48V) {
            return InstallResult.WRONG_VOLTAGE;
        }
        if (!desc.canInstallIn(hvCabinet, voltage)) {
            return InstallResult.WRONG_CLASS;
        }
        moduleKeys.add(moduleKey);
        return InstallResult.OK;
    }

    /** Removes the first occurrence of a terminal module; returns true when it was present. */
    public boolean removeModule(TerminalModuleKind kind) {
        return kind != null && removeModule(kind.moduleKey());
    }

    /** Removes the first occurrence of a terminal module key; returns true when it was present. */
    public boolean removeModule(Key moduleKey) {
        return moduleKey != null && moduleKeys.remove(moduleKey);
    }

    /** Removes the terminal module at the given slot index, returning its key if valid. */
    public Optional<Key> removeModuleAt(int slotIndex) {
        if (slotIndex < 0 || slotIndex >= moduleKeys.size()) {
            return Optional.empty();
        }
        return Optional.of(moduleKeys.remove(slotIndex));
    }

    /** Removes all installed terminal modules. */
    public void clearModules() {
        moduleKeys.clear();
    }

    public boolean hasModule(TerminalModuleKind kind) {
        return kind != null && moduleKeys.contains(kind.moduleKey());
    }

    public boolean hasModule(Key moduleKey) {
        return moduleKey != null && moduleKeys.contains(moduleKey);
    }

    // ---- breaker ----

    public BreakerPosition breakerPosition() {
        return breakerPosition;
    }

    /**
     * Closes the breaker. Fails while LOTO-locked or locked out.
     *
     * @return true if the breaker is now closed
     */
    public boolean closeBreaker() {
        if (lotoLocked || lockoutReason != null) {
            return false;
        }
        breakerPosition = BreakerPosition.CLOSED;
        return true;
    }

    /** Opens the breaker; always allowed (also under LOTO for safety). */
    public void openBreaker() {
        breakerPosition = BreakerPosition.OPEN;
    }

    /** Trips the breaker (protection action); always allowed. */
    public void tripBreaker() {
        breakerPosition = BreakerPosition.TRIPPED;
    }

    /**
     * Resets a tripped breaker back to open. Fails while LOTO-locked.
     *
     * @return true if the reset succeeded
     */
    public boolean resetTrip() {
        if (lotoLocked) {
            return false;
        }
        if (breakerPosition != BreakerPosition.TRIPPED) {
            return false;
        }
        breakerPosition = BreakerPosition.OPEN;
        return true;
    }

    /**
     * True when the bay conducts power: breaker closed, no LOTO lock and no active lockout.
     */
    public boolean isConducting() {
        return !lotoLocked && lockoutReason == null && breakerPosition == BreakerPosition.CLOSED;
    }

    // ---- LOTO ----

    public boolean isLotoLocked() {
        return lotoLocked;
    }

    /**
     * Applies or releases the LOTO lock. Locking forces the breaker open.
     *
     * @return true if the lock state now equals {@code locked}
     */
    public boolean setLotoLocked(boolean locked, UUID actorId) {
        if (locked) {
            lotoLocked = true;
            lotoActorId = actorId;
            breakerPosition = BreakerPosition.OPEN;
        } else {
            lotoLocked = false;
            lotoActorId = null;
        }
        return lotoLocked == locked;
    }

    public UUID lotoActorId() {
        return lotoActorId;
    }

    // ---- protection configuration ----

    public long wattTripLimit() {
        return wattTripLimit;
    }

    public void setWattTripLimit(long wattTripLimit) {
        if (wattTripLimit <= 0) {
            throw new IllegalArgumentException("wattTripLimit must be > 0");
        }
        this.wattTripLimit = wattTripLimit;
    }

    public UflsPriority uflsPriority() {
        return uflsPriority;
    }

    public void setUflsPriority(UflsPriority uflsPriority) {
        this.uflsPriority = Objects.requireNonNull(uflsPriority, "uflsPriority");
    }

    public LockoutReason lockoutReason() {
        return lockoutReason;
    }

    /** Applies a lockout (trips the breaker). */
    public void applyLockout(LockoutReason reason) {
        this.lockoutReason = Objects.requireNonNull(reason, "reason");
        tripBreaker();
    }

    /** Clears the lockout; the breaker stays tripped until an explicit reset. */
    public void clearLockout() {
        this.lockoutReason = null;
    }

    // ---- door ----

    public DoorVariant doorVariant() {
        return doorVariant;
    }

    public void setDoorVariant(DoorVariant doorVariant) {
        this.doorVariant = Objects.requireNonNull(doorVariant, "doorVariant");
        if (doorVariant == DoorVariant.NONE) {
            this.doorOpen = false;
        }
    }

    public boolean isDoorOpen() {
        return doorOpen;
    }

    public void setDoorOpen(boolean doorOpen) {
        this.doorOpen = doorVariant != DoorVariant.NONE && doorOpen;
    }

    /** True when a closed door blocks manual switching. */
    public boolean isDoorBlocking() {
        return doorVariant != DoorVariant.NONE && !doorOpen;
    }

    /** Computes the visual state from the current bay state without live telemetry. */
    public PowerVisualState visualState() {
        if (lotoLocked || lockoutReason != null || breakerPosition == BreakerPosition.TRIPPED) {
            return PowerVisualState.LOCKOUT;
        }
        return breakerPosition == BreakerPosition.CLOSED ? PowerVisualState.ONLINE : PowerVisualState.OFF;
    }

    /**
     * Computes the visual state including live telemetry:
     * LOTO, lockout reason, or TRIPPED -> {@link PowerVisualState#LOCKOUT};
     * CLOSED with {@code currentWatts > wattTripLimit} -> {@link PowerVisualState#OVERLOAD};
     * CLOSED with {@code currentWatts <= 0 && currentVolts <= 0} -> {@link PowerVisualState#OFF} (blackout);
     * CLOSED with {@code currentWatts <= 0 && currentVolts > 0} -> {@link PowerVisualState#IDLE};
     * CLOSED otherwise -> {@link PowerVisualState#ONLINE};
     * OPEN -> {@link PowerVisualState#OFF}.
     */
    public PowerVisualState visualState(double currentWatts, double currentVolts) {
        if (lotoLocked || lockoutReason != null || breakerPosition == BreakerPosition.TRIPPED) {
            return PowerVisualState.LOCKOUT;
        }
        if (breakerPosition == BreakerPosition.CLOSED) {
            if (currentWatts > wattTripLimit) {
                return PowerVisualState.OVERLOAD;
            }
            if (currentWatts <= 0.0 && currentVolts <= 0.0) {
                return PowerVisualState.OFF;
            }
            if (currentWatts <= 0.0 && currentVolts > 0.0) {
                return PowerVisualState.IDLE;
            }
            return PowerVisualState.ONLINE;
        }
        return PowerVisualState.OFF;
    }
}