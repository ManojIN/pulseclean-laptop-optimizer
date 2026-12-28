package com.laptopoptimizer;

import com.laptopoptimizer.config.BrowserLauncher;
import com.laptopoptimizer.config.OptimizerProperties;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

@SpringBootApplication
@EnableConfigurationProperties(OptimizerProperties.class)
public class LaptopOptimizerApplication {

    public static void main(String[] args) {
        boolean desktopMode = Boolean.parseBoolean(System.getProperty("optimizer.auto-open-browser", "false"));
        if (desktopMode) {
            int port = resolvePort(args);
            if (isLocalPortListening(port)) {
                // Single-instance behavior: focus/re-open the standalone app window and exit cleanly.
                BrowserLauncher.launchAppWindow("http://127.0.0.1:" + port);
                return;
            }
        }

        SpringApplicationBuilder builder = new SpringApplicationBuilder(LaptopOptimizerApplication.class);
        if (desktopMode) {
            builder.headless(false);
            if (!hasExplicitDatasourceUrl(args)) {
                Path dbFile = resolveDesktopDatabasePath();
                Map<String, Object> defaults = new HashMap<>();
                defaults.put("spring.datasource.url", "jdbc:h2:file:" + dbFile.toString().replace("\\", "/") + ";AUTO_SERVER=TRUE");
                builder.properties(defaults);
            }
        }
        builder.run(args);
    }

    private static int resolvePort(String[] args) {
        for (String arg : args) {
            if (arg.startsWith("--server.port=")) {
                try {
                    return Integer.parseInt(arg.substring("--server.port=".length()).trim());
                } catch (NumberFormatException ignored) {
                }
            }
        }
        String prop = System.getProperty("server.port");
        if (prop != null && !prop.isBlank()) {
            try {
                return Integer.parseInt(prop.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return 8090;
    }

    private static boolean isLocalPortListening(int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 250);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static boolean hasExplicitDatasourceUrl(String[] args) {
        if (System.getenv("SPRING_DATASOURCE_URL") != null && !System.getenv("SPRING_DATASOURCE_URL").isBlank()) {
            return true;
        }
        if (System.getProperty("spring.datasource.url") != null) {
            return true;
        }
        for (String arg : args) {
            if (arg.startsWith("--spring.datasource.url=")) {
                return true;
            }
        }
        return false;
    }

    private static Path resolveDesktopDatabasePath() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        Path dataDir;
        if (os.contains("win")) {
            String localAppData = System.getenv("LOCALAPPDATA");
            dataDir = (localAppData != null && !localAppData.isBlank())
                    ? Path.of(localAppData, "PulseClean", "data")
                    : Path.of(System.getProperty("user.home", "."), "PulseClean", "data");
        } else {
            dataDir = Path.of(System.getProperty("user.home", "."), ".pulseclean", "data");
        }
        try {
            Files.createDirectories(dataDir);
        } catch (Exception ignored) {
        }
        return dataDir.resolve("pulseclean-db");
    }
}
