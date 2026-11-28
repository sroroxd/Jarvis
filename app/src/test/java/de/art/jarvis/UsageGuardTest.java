package de.art.jarvis;

import org.junit.Test;
import static org.junit.Assert.*;

public class UsageGuardTest {
    @Test public void grenzeNullIstAusUndErreichtHeisstStopp() {
        assertFalse(UsageGuard.over(0, 0));
        assertFalse(UsageGuard.over(9_999, 0));
        assertFalse(UsageGuard.over(199_999, UsageGuard.DEFAULT_OPENAI_TOKENS));
        assertTrue(UsageGuard.over(UsageGuard.DEFAULT_OPENAI_TOKENS, UsageGuard.DEFAULT_OPENAI_TOKENS));
        assertTrue(UsageGuard.over(UsageGuard.DEFAULT_ELEVEN_CHARS, UsageGuard.DEFAULT_ELEVEN_CHARS));
        assertFalse(UsageGuard.over(7_999, UsageGuard.DEFAULT_ELEVEN_CHARS));
        assertEquals(0, UsageGuard.nonNegative(-4));
        assertEquals(12, UsageGuard.nonNegative(12));
    }
}
