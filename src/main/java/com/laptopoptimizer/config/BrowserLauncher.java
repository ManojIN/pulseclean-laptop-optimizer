package com.laptopoptimizer.config;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.awt.Desktop;
import java.net.URI;
import java.util.Locale;

/**
 * Optionally opens the default desktop browser to the local PulseClean dashboard when launched
 * from the standalone Windows installer (disabled on headless/cloud servers and tests).
 */
@Component
public class BrowserLauncher {

    private final OptimizerProperties properties;
    private final Environment environment;

    public BrowserLauncher(OptimizerProperties properties, Environment environment) {
        this.properties = properties;
        this.environment = environment;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        if (!properties.isAutoOpenBrowser() || properties.isPortalMode()) {
            return;
        }
        String port = environment.getProperty("local.server.port",
                environment.getProperty("server.port", "8090"));
        String url = "http://127.0.0.1:" + port;
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI.create(url));
                return;
            }
        } catch (Exception ignored) {
        }
        try {
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            if (os.contains("win")) {
                new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url).start();
            } else if (os.contains("mac")) {
                new ProcessBuilder("open", url).start();
            }
        } catch (Exception ignored) {
        }
    }
}
