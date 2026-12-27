package com.laptopoptimizer.service.system;

import java.util.List;

/**
 * Abstraction for executing OS-level commands safely with timeout protection.
 */
public interface WindowsCommandExecutor {

    CommandResult execute(List<String> command);

    CommandResult executePowerShell(String script);

    CommandResult executePowerShell(String script, int timeoutSeconds);

    boolean isWindows();

    default boolean isMac() {
        return false;
    }

    default boolean isLinux() {
        return false;
    }

    record CommandResult(int exitCode, String stdout, String stderr, boolean timedOut) {
        public boolean isSuccess() {
            return !timedOut && exitCode == 0;
        }
    }
}
