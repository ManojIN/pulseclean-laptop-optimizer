package com.laptopoptimizer.service.system;

import com.laptopoptimizer.config.OptimizerProperties;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Runs explicit command arrays via ProcessBuilder with strict timeouts and no shell interpolation.
 */
@Component
public class DefaultWindowsCommandExecutor implements WindowsCommandExecutor {

    private final OptimizerProperties properties;

    public DefaultWindowsCommandExecutor(OptimizerProperties properties) {
        this.properties = properties;
    }

    @Override
    public boolean isWindows() {
        return System.getProperty("os.name", "")
                .toLowerCase(Locale.ROOT)
                .contains("win");
    }

    @Override
    public boolean isMac() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        return os.contains("mac") || os.contains("darwin");
    }

    @Override
    public boolean isLinux() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        return os.contains("nux") || os.contains("nix") || os.contains("aix");
    }

    @Override
    public CommandResult executePowerShell(String script) {
        return executePowerShell(script, properties.getCommandTimeoutSeconds());
    }

    @Override
    public CommandResult executePowerShell(String script, int timeoutSeconds) {
        if (!isWindows()) {
            return new CommandResult(-1, "", "PowerShell is only available on Windows hosts", false);
        }
        String encoded = Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_16LE));
        return executeWithTimeout(List.of(
                "powershell.exe",
                "-NoProfile",
                "-NonInteractive",
                "-ExecutionPolicy", "Bypass",
                "-EncodedCommand", encoded
        ), Math.max(1, timeoutSeconds));
    }

    @Override
    public CommandResult execute(List<String> command) {
        return executeWithTimeout(command, Math.max(1, properties.getCommandTimeoutSeconds()));
    }

    private CommandResult executeWithTimeout(List<String> command, int timeoutSeconds) {
        ProcessBuilder builder = new ProcessBuilder(command);
        try {
            Process process = builder.start();
            ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
            ByteArrayOutputStream errBuf = new ByteArrayOutputStream();

            Thread outReader = startStreamReader(process.getInputStream(), outBuf);
            Thread errReader = startStreamReader(process.getErrorStream(), errBuf);

            boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                joinQuietly(outReader);
                joinQuietly(errReader);
                return new CommandResult(-1,
                        outBuf.toString(StandardCharsets.UTF_8).trim(),
                        "Command timed out after " + timeoutSeconds + "s",
                        true);
            }

            joinQuietly(outReader);
            joinQuietly(errReader);
            return new CommandResult(
                    process.exitValue(),
                    outBuf.toString(StandardCharsets.UTF_8).trim(),
                    errBuf.toString(StandardCharsets.UTF_8).trim(),
                    false
            );
        } catch (IOException e) {
            return new CommandResult(-1, "", e.getMessage(), false);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new CommandResult(-1, "", "Interrupted while executing command", false);
        }
    }

    private Thread startStreamReader(InputStream inputStream, ByteArrayOutputStream buffer) {
        Thread thread = new Thread(() -> {
            try (inputStream) {
                inputStream.transferTo(buffer);
            } catch (IOException ignored) {
            }
        });
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    private void joinQuietly(Thread thread) {
        try {
            thread.join(500);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
