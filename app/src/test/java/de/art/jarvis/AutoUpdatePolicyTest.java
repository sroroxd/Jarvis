package de.art.jarvis;

import org.junit.Test;
import static org.junit.Assert.*;

public class AutoUpdatePolicyTest {
    @Test public void automationRequiresAllConsentAndDeviceConditions() {
        assertTrue(AutoUpdatePolicy.allowed(true, true, false, true, true));
        assertFalse(AutoUpdatePolicy.allowed(false, true, false, true, true));
        assertFalse(AutoUpdatePolicy.allowed(true, false, false, true, true));
        assertFalse(AutoUpdatePolicy.allowed(true, true, true, true, true));
        assertFalse(AutoUpdatePolicy.allowed(true, true, false, false, true));
        assertFalse(AutoUpdatePolicy.allowed(true, true, false, true, false));
    }

    @Test public void neverAutomaticallyRetrySameBuildOrDowngrade() {
        assertTrue(AutoUpdatePolicy.newAttempt(204, 203, 0));
        assertFalse(AutoUpdatePolicy.newAttempt(204, 203, 204));
        assertTrue(AutoUpdatePolicy.newAttempt(205, 203, 204));
        assertFalse(AutoUpdatePolicy.newAttempt(203, 203, 0));
        assertFalse(AutoUpdatePolicy.newAttempt(202, 203, 0));
    }
}
