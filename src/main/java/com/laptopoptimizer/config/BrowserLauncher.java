package com.laptopoptimizer.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Desktop;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.RenderingHints;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.GeneralPath;
import java.awt.image.BufferedImage;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Launches PulseClean in a dedicated standalone desktop app window (no address bar or browser tabs,
 * styled like CCleaner) with a Windows/macOS system tray icon when run from the packaged installer.
 */
@Component
public class BrowserLauncher {

    private final OptimizerProperties properties;
    private final Environment environment;
    private final ConfigurableApplicationContext context;
    private volatile TrayIcon trayIcon;

    public BrowserLauncher(
            OptimizerProperties properties,
            Environment environment,
            ConfigurableApplicationContext context
    ) {
        this.properties = properties;
        this.environment = environment;
        this.context = context;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        if (!properties.isAutoOpenBrowser() || properties.isPortalMode()) {
            return;
        }
        String port = environment.getProperty("local.server.port",
                environment.getProperty("server.port", "8090"));
        String url = "http://127.0.0.1:" + port;

        boolean hasTray = installSystemTray(url);
        Process appProcess = launchAppWindow(url);
        if (!hasTray && appProcess != null) {
            appProcess.onExit().thenRun(() -> {
                int code = SpringApplication.exit(context, () -> 0);
                System.exit(code);
            });
        }
    }

    public static Process launchAppWindow(String url) {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            List<String> exeCandidates = resolveWindowsAppBrowsers();
            Path profileDir = resolveAppWindowProfileDir();
            for (String exe : exeCandidates) {
                try {
                    List<String> cmd = buildAppWindowCommand(exe, url, profileDir);
                    return new ProcessBuilder(cmd).start();
                } catch (Exception ignored) {
                }
            }
        } else if (os.contains("mac")) {
            List<String> macBrowsers = List.of(
                    "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome",
                    "/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge"
            );
            Path profileDir = resolveAppWindowProfileDir();
            for (String exe : macBrowsers) {
                if (Files.isExecutable(Path.of(exe))) {
                    try {
                        List<String> cmd = buildAppWindowCommand(exe, url, profileDir);
                        return new ProcessBuilder(cmd).start();
                    } catch (Exception ignored) {
                    }
                }
            }
        }

        // Graceful fallback to default browser if neither Edge nor Chrome is installed
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI.create(url));
                return null;
            }
        } catch (Exception ignored) {
        }
        try {
            if (os.contains("win")) {
                new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url).start();
            } else if (os.contains("mac")) {
                new ProcessBuilder("open", url).start();
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    static List<String> buildAppWindowCommand(String browserExe, String url, Path profileDir) {
        List<String> cmd = new ArrayList<>();
        cmd.add(browserExe);
        cmd.add("--app=" + url);
        cmd.add("--window-size=1220,780");
        cmd.add("--window-position=120,70");
        cmd.add("--no-first-run");
        cmd.add("--no-default-browser-check");
        cmd.add("--disable-extensions");
        cmd.add("--disable-features=msEdgeSidebarV2,msHubApps");
        if (profileDir != null) {
            cmd.add("--user-data-dir=" + profileDir.toAbsolutePath().normalize());
        }
        return cmd;
    }

    private static List<String> resolveWindowsAppBrowsers() {
        String pf86 = System.getenv("ProgramFiles(x86)");
        String pf = System.getenv("ProgramFiles");
        String localApp = System.getenv("LOCALAPPDATA");
        List<String> candidates = new ArrayList<>();
        addIfExists(candidates, pf86, "Microsoft", "Edge", "Application", "msedge.exe");
        addIfExists(candidates, pf, "Microsoft", "Edge", "Application", "msedge.exe");
        addIfExists(candidates, pf, "Google", "Chrome", "Application", "chrome.exe");
        addIfExists(candidates, pf86, "Google", "Chrome", "Application", "chrome.exe");
        addIfExists(candidates, localApp, "Google", "Chrome", "Application", "chrome.exe");
        return candidates;
    }

    private static void addIfExists(List<String> list, String base, String... more) {
        if (base == null || base.isBlank()) {
            return;
        }
        Path candidate = Path.of(base, more);
        if (Files.isRegularFile(candidate)) {
            list.add(candidate.toString());
        }
    }

    private static Path resolveAppWindowProfileDir() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        Path dir;
        if (os.contains("win")) {
            String localApp = System.getenv("LOCALAPPDATA");
            dir = (localApp != null && !localApp.isBlank())
                    ? Path.of(localApp, "PulseClean", "AppWindow")
                    : Path.of(System.getProperty("user.home", "."), "PulseClean", "AppWindow");
        } else {
            dir = Path.of(System.getProperty("user.home", "."), ".pulseclean", "app-window");
        }
        try {
            Files.createDirectories(dir);
        } catch (Exception ignored) {
        }
        return dir;
    }

    private boolean installSystemTray(String url) {
        try {
            if (!SystemTray.isSupported()) {
                return false;
            }
            SystemTray tray = SystemTray.getSystemTray();
            PopupMenu menu = new PopupMenu();

            MenuItem openItem = new MenuItem("Open PulseClean");
            openItem.addActionListener(e -> launchAppWindow(url));
            menu.add(openItem);

            menu.addSeparator();

            MenuItem exitItem = new MenuItem("Exit PulseClean");
            exitItem.addActionListener(e -> {
                if (trayIcon != null) {
                    tray.remove(trayIcon);
                }
                int code = SpringApplication.exit(context, () -> 0);
                System.exit(code);
            });
            menu.add(exitItem);

            TrayIcon icon = new TrayIcon(createTrayIconImage(), "PulseClean — PC Optimizer", menu);
            icon.setImageAutoSize(true);
            icon.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (e.getButton() == MouseEvent.BUTTON1 && e.getClickCount() >= 2) {
                        launchAppWindow(url);
                    }
                }
            });
            tray.add(icon);
            this.trayIcon = icon;
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private Image createTrayIconImage() {
        int s = 32;
        BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(217, 48, 37));
        g.fillOval(1, 1, s - 2, s - 2);

        g.setColor(Color.WHITE);
        g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        GeneralPath shield = new GeneralPath();
        shield.moveTo(16, 5.5);
        shield.lineTo(7.5, 9.5);
        shield.lineTo(7.5, 16.5);
        shield.quadTo(8.5, 23.5, 16, 27);
        shield.quadTo(23.5, 23.5, 24.5, 16.5);
        shield.lineTo(24.5, 9.5);
        shield.closePath();
        g.draw(shield);

        g.setStroke(new BasicStroke(2.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        GeneralPath check = new GeneralPath();
        check.moveTo(11.8, 16.3);
        check.lineTo(14.8, 19.3);
        check.lineTo(20.6, 12.8);
        g.draw(check);

        g.dispose();
        return img;
    }
}
