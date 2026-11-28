package com.skycontrol.exceptions;

/**
 * Manual control: the controller tried to clear an aircraft too soon behind the previous one.
 * Wake turbulence from the leader could flip the follower, so the clearance is refused.
 * Carries the minute when it becomes safe, so the screen can say "safe at 18:42".
 */
public class WakeSeparationException extends SkyControlException {

    private final long safeAt;

    public WakeSeparationException(String message, long safeAt) {
        super(message);
        this.safeAt = safeAt;
    }

    public long getSafeAt() {
        return safeAt;
    }
}
