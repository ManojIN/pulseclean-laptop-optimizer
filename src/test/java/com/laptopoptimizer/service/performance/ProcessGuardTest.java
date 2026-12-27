package com.laptopoptimizer.service.performance;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProcessGuardTest {

    private final ProcessGuard guard = new ProcessGuard();

    @Test
    void protectsCriticalSystemAndSelfProcesses() {
        assertFalse(guard.evaluate(0, "System Idle Process").killable());
        assertFalse(guard.evaluate(4, "System").killable());
        assertFalse(guard.evaluate(ProcessHandle.current().pid(), "java.exe").killable());
        assertFalse(guard.evaluate(1100, "svchost.exe").killable());
        assertFalse(guard.evaluate(1200, "lsass").killable());
        assertFalse(guard.evaluate(1300, "explorer.exe").killable());
    }

    @Test
    void allowsNormalUserSpaceApplications() {
        assertTrue(guard.evaluate(999999L, "notepad.exe").killable());
        assertTrue(guard.evaluate(888888L, "chrome").killable());
    }
}
