package com.shield.displayswitcher;

/**
 * Tracks the prior display state for an active 10-second confirmation test so both timer expiration
 * and manual revert restore the exact prior state.
 */
public final class AutoRevertState {
    /** Snapshot of the overlay state active before a safety-timed test began. */
    public static final class PendingRevert {
        public final int priorModeId;
        public final String priorDescription;
        public final String priorSourcePkg;
        public final boolean silent;

        public PendingRevert(
                int priorModeId, String priorDescription, String priorSourcePkg, boolean silent) {
            this.priorModeId = priorModeId;
            this.priorDescription = priorDescription;
            this.priorSourcePkg = priorSourcePkg;
            this.silent = silent;
        }
    }

    private PendingRevert mPending;

    /**
     * Records a test mode switch. If an unconfirmed test is already pending, preserves the original
     * confirmed prior state so nested tests never overwrite the safe fallback target.
     */
    public PendingRevert onTestModeApplied(
            int priorModeId, String priorDescription, String priorSourcePkg, boolean silent) {
        if (mPending == null) {
            mPending =
                    new PendingRevert(
                            priorModeId,
                            priorDescription != null ? priorDescription : "",
                            priorSourcePkg != null ? priorSourcePkg : "",
                            silent);
        }
        return mPending;
    }

    public boolean hasPendingRevert() {
        return mPending != null;
    }

    /** Returns and clears the pending revert snapshot, or null if no safety test is active. */
    public PendingRevert consumePendingRevert() {
        PendingRevert revert = mPending;
        mPending = null;
        return revert;
    }

    public void clear() {
        mPending = null;
    }
}
