(() => {
    const VIEW_TITLES = {
        health: "Health Check",
        cleanup: "Custom Clean",
        performance: "Performance Optimizer",
        startup: "Startup",
        uninstall: "Uninstall",
        analyzer: "Disk Analyzer",
        duplicates: "Duplicate Finder",
        history: "Options & History"
    };

    const SYSTEM_CATEGORIES = ["SYSTEM_TEMP", "DIAGNOSTICS", "RECYCLE_BIN"];
    const APP_CATEGORIES = ["BROWSER_CACHE", "DEV_CACHE"];
    const CATEGORY_LABELS = {
        SYSTEM_TEMP: "System Temp",
        BROWSER_CACHE: "Browser Caches",
        DIAGNOSTICS: "Crash & Error Logs",
        DEV_CACHE: "Developer Tool Temp",
        RECYCLE_BIN: "Recycle Bin"
    };

    const state = {
        activeTab: "health",
        cleanSubTab: "system",
        cleanPaneView: "summary",
        targets: [],
        selectedTargetIds: new Set(),
        collapsedCategories: new Set(),
        lastReport: null,
        lastReportFromScan: true,
        processes: [],
        startupApps: [],
        installedApps: [],
        appsLoaded: false,
        powerPlans: [],
        lastAnalysis: null,
        lastDupReport: null,
        selectedDupPaths: new Set(),
        cpuHistory: [],
        ramHistory: [],
        telemetryTimer: null,
        elevated: false,
        displayed: {
            health: 0,
            cpu: 0,
            ram: 0,
            lifetimeBytes: 0,
            lifetimeFiles: 0,
            lifetimeBoosts: 0
        },
        activeTweens: new Map(),
        modalCloseTimer: null
    };

    const $ = (id) => document.getElementById(id);
    const prefersReducedMotion = window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches;

    function isMobileDevice() {
        if (navigator.userAgentData && typeof navigator.userAgentData.mobile === "boolean" && navigator.userAgentData.mobile) {
            return true;
        }
        const ua = navigator.userAgent || "";
        const mobileUa = /Android|webOS|iPhone|iPad|iPod|BlackBerry|IEMobile|Opera Mini|Mobile/i.test(ua);
        const iPadDesktopUa = navigator.platform === "MacIntel" && navigator.maxTouchPoints > 1;
        const smallTouchScreen = window.matchMedia
            && window.matchMedia("(pointer: coarse)").matches
            && Math.min(window.screen.width || 9999, window.screen.height || 9999) < 600;
        return mobileUa || iPadDesktopUa || smallTouchScreen;
    }

    function activateMobileGate() {
        document.body.classList.add("mobile-blocked");
        const gate = $("mobileGate");
        if (gate) gate.setAttribute("aria-hidden", "false");
    }

    function isPortalMode() {
        return document.body && document.body.dataset.portalMode === "true";
    }

    async function activateCloudPortal() {
        document.body.classList.add("portal-active");
        const portal = $("cloudPortal");
        if (portal) portal.setAttribute("aria-hidden", "false");

        document.querySelectorAll(".copy-cmd-btn").forEach((btn) => {
            btn.addEventListener("click", async () => {
                try {
                    await navigator.clipboard.writeText(btn.dataset.copy || "");
                    showToast("Setup command copied to clipboard.", "success");
                } catch {
                    showToast("Could not access clipboard — copy manually.", "info");
                }
            });
        });

        let platformLabel = navigator.platform || "Desktop";
        let archLabel = "64-bit browser";
        const ua = navigator.userAgent || "";
        let osKey = "unknown";

        if (navigator.userAgentData && typeof navigator.userAgentData.getHighEntropyValues === "function") {
            try {
                const hints = await navigator.userAgentData.getHighEntropyValues(["platform", "platformVersion", "architecture", "bitness"]);
                if (hints.platform) {
                    if (hints.platform.toLowerCase() === "windows" && hints.platformVersion) {
                        const major = parseInt(String(hints.platformVersion).split(".")[0], 10);
                        platformLabel = !Number.isNaN(major) && major >= 13 ? "Windows 11" : `Windows ${hints.platformVersion}`;
                    } else {
                        platformLabel = hints.platform + (hints.platformVersion ? ` ${hints.platformVersion}` : "");
                    }
                }
                if (hints.architecture) {
                    archLabel = `${hints.architecture}${hints.bitness ? ` (${hints.bitness}-bit)` : ""}`;
                }
            } catch {
                // Keep fallback
            }
        }

        const lower = (platformLabel + " " + ua).toLowerCase();
        if (lower.includes("win")) {
            osKey = "windows";
            if (platformLabel === "Win32") platformLabel = "Windows";
        } else if (lower.includes("mac") || lower.includes("darwin")) {
            osKey = "mac";
            if (platformLabel === "MacIntel") platformLabel = "macOS";
        } else if (lower.includes("linux") || lower.includes("x11")) {
            osKey = "linux";
        }

        $("portalOsVal").textContent = platformLabel;
        $("portalArchVal").textContent = archLabel;
        $("portalDetectedBadge").textContent = osKey === "unknown" ? "Browser Device" : `Detected: ${osKey.toUpperCase()}`;

        const cardMap = {
            windows: ["portalCardWindows", "portalBadgeWindows"],
            mac: ["portalCardMac", "portalBadgeMac"],
            linux: ["portalCardLinux", "portalBadgeLinux"]
        };
        if (cardMap[osKey]) {
            $(cardMap[osKey][0])?.classList.add("recommended");
            $(cardMap[osKey][1])?.classList.remove("hidden");
        }

        $("portalCoresVal").textContent = navigator.hardwareConcurrency
            ? `${navigator.hardwareConcurrency} cores`
            : "Unavailable";

        if (navigator.deviceMemory) {
            $("portalRamVal").textContent = `~${navigator.deviceMemory} GB`;
            $("portalRamSub").textContent = "Browser-capped estimate (Device Memory API)";
        } else {
            $("portalRamVal").textContent = "Hidden by browser";
            $("portalRamSub").textContent = "Firefox/Safari restrict RAM exposure";
        }

        $("portalScreenVal").textContent = `${window.screen.width} × ${window.screen.height}`;
        const conn = navigator.connection || navigator.mozConnection || navigator.webkitConnection;
        const netLabel = navigator.onLine
            ? (conn && conn.effectiveType ? `Online (${conn.effectiveType.toUpperCase()})` : "Online")
            : "Offline";
        $("portalNetVal").textContent = netLabel;

        if (typeof navigator.getBattery === "function") {
            try {
                const bat = await navigator.getBattery();
                const updateBat = () => {
                    const pct = Math.round((bat.level || 0) * 100);
                    $("portalBatteryVal").textContent = `${pct}%`;
                    $("portalBatterySub").textContent = bat.charging ? "Charging / AC" : "On Battery";
                };
                updateBat();
                bat.addEventListener("levelchange", updateBat);
                bat.addEventListener("chargingchange", updateBat);
            } catch {
                $("portalBatteryVal").textContent = "Unavailable";
                $("portalBatterySub").textContent = "Blocked by browser policy";
            }
        } else {
            $("portalBatteryVal").textContent = "Hidden by browser";
            $("portalBatterySub").textContent = "Battery API not supported here";
        }
    }

    document.addEventListener("DOMContentLoaded", () => {
        if (isMobileDevice()) {
            activateMobileGate();
            return;
        }
        if (isPortalMode()) {
            activateCloudPortal();
            return;
        }
        bindEvents();
        positionNavRail(true);
        initDashboard();
    });

    window.addEventListener("resize", () => {
        if (!document.body.classList.contains("mobile-blocked") && !document.body.classList.contains("portal-active")) {
            positionNavRail(true);
        }
    });

    document.addEventListener("keydown", (e) => {
        if (e.key === "Escape" && $("modalBackdrop").classList.contains("is-open")) {
            closeModal();
        }
    });

    function bindEvents() {
        document.querySelectorAll(".cc-nav-item").forEach((btn) => {
            btn.addEventListener("click", () => switchTab(btn.dataset.tab));
        });

        document.querySelectorAll("[data-goto-tab]").forEach((el) => {
            el.addEventListener("click", () => switchTab(el.dataset.gotoTab));
        });

        // Custom Clean System / Applications sub-tabs
        document.querySelectorAll("[data-clean-tab]").forEach((btn) => {
            btn.addEventListener("click", () => {
                state.cleanSubTab = btn.dataset.cleanTab;
                document.querySelectorAll("[data-clean-tab]").forEach((b) => {
                    const active = b.dataset.cleanTab === state.cleanSubTab;
                    b.classList.toggle("active", active);
                    b.setAttribute("aria-selected", String(active));
                });
                renderCleanupTree(state.lastReport);
            });
        });

        // Custom Clean Summary / Largest Files / Target Details tabs
        document.querySelectorAll("[data-clean-view]").forEach((btn) => {
            btn.addEventListener("click", () => {
                state.cleanPaneView = btn.dataset.cleanView;
                document.querySelectorAll("[data-clean-view]").forEach((b) => {
                    b.classList.toggle("active", b.dataset.cleanView === state.cleanPaneView);
                });
                $("cleanViewSummary").classList.toggle("hidden", state.cleanPaneView !== "summary");
                $("cleanViewFiles").classList.toggle("hidden", state.cleanPaneView !== "files");
                $("cleanViewDetails").classList.toggle("hidden", state.cleanPaneView !== "details");
            });
        });

        $("autoRefreshToggle").addEventListener("change", (e) => {
            const dot = $("liveStatusDot");
            if (e.target.checked) {
                dot.classList.remove("paused");
                startTelemetryLoop();
            } else {
                dot.classList.add("paused");
                stopTelemetryLoop();
            }
        });

        $("refreshAllBtn").addEventListener("click", () => {
            const icon = $("refreshAllBtn").querySelector(".spin-target");
            if (icon) {
                icon.classList.remove("is-spinning");
                void icon.offsetWidth;
                icon.classList.add("is-spinning");
            }
            loadTelemetry();
            if (state.activeTab === "performance") loadProcesses();
            if (state.activeTab === "startup") loadStartupApps();
            if (state.activeTab === "uninstall") loadInstalledApps(true);
            if (state.activeTab === "history") {
                loadHistory();
                loadAutomationPolicy();
            }
        });

        $("openTurboModalBtn").addEventListener("click", openTurboBoostModal);
        $("quickTrimRamBtn").addEventListener("click", runTrimMemory);

        // Health Check actions
        $("hcScanBtn").addEventListener("click", runHealthCheckScan);
        $("hcFixBtn").addEventListener("click", runMakeItBetter);

        // Custom Clean actions
        $("selectSafeDefaultsBtn").addEventListener("click", selectDefaultTargets);
        $("selectAllTargetsBtn").addEventListener("click", selectAllTargets);
        $("clearAllTargetsBtn").addEventListener("click", clearAllTargets);
        $("scanCleanupBtn").addEventListener("click", runCleanupScan);
        $("executeCleanupBtn").addEventListener("click", confirmAndRunCleanup);

        // Performance actions
        $("flushDnsBtn").addEventListener("click", () => runFlushDns(false));
        $("trimMemoryBtn").addEventListener("click", runTrimMemory);
        $("applyPowerPlanBtn").addEventListener("click", applyPowerPlan);
        $("processSearchInput").addEventListener("input", renderProcessTable);
        $("processSortSelect").addEventListener("change", loadProcesses);
        $("refreshProcessesBtn").addEventListener("click", loadProcesses);

        // Startup actions
        $("startupSearchInput").addEventListener("input", renderStartupTable);
        $("refreshStartupBtn").addEventListener("click", loadStartupApps);

        // Uninstall actions
        $("appSearchInput").addEventListener("input", renderInstalledAppsTable);
        $("appScopeFilter").addEventListener("change", renderInstalledAppsTable);
        $("appSortSelect").addEventListener("change", renderInstalledAppsTable);
        $("refreshAppsBtn").addEventListener("click", () => loadInstalledApps(true));

        // Uninstall Apps (CCleaner Tools > Uninstall)
    async function loadInstalledApps(forceRefresh = false) {
        const btn = $("refreshAppsBtn");
        setButtonBusy(btn, true, "Scanning...");
        if (!state.appsLoaded) {
            renderSkeletonRows("appsTableBody", 7, 6);
        }
        try {
            const apps = await api(`/api/tools/apps?refresh=${forceRefresh ? "true" : "false"}`);
            state.installedApps = Array.isArray(apps) ? apps : [];
            state.appsLoaded = true;

            const removable = state.installedApps.filter((a) => a.uninstallSupported).length;
            const totalSize = state.installedApps.reduce((sum, a) => sum + Number(a.estimatedSizeBytes || 0), 0);

            $("appsTotalStat").textContent = String(state.installedApps.length);
            $("appsRemovableStat").textContent = String(removable);
            $("appsTotalSizeStat").textContent = totalSize > 0 ? formatBytes(totalSize) : "--";

            const badge = $("appsCountBadge");
            badge.textContent = String(state.installedApps.length);
            badge.classList.toggle("hidden", state.installedApps.length === 0);
            pulseBadge(badge);

            renderInstalledAppsTable();
        } catch (err) {
            showToast(err.message, "error");
            $("appsTableBody").innerHTML = `<tr><td colspan="7" class="empty-cell">Could not load installed programs: ${escapeHtml(err.message)}</td></tr>`;
        } finally {
            setButtonBusy(btn, false, "", "Refresh List");
        }
    }

    function renderInstalledAppsTable() {
        const tbody = $("appsTableBody");
        const query = ($("appSearchInput")?.value || "").trim().toLowerCase();
        const scopeFilter = $("appScopeFilter")?.value || "ALL";
        const sortBy = $("appSortSelect")?.value || "name";

        let list = state.installedApps.filter((a) => {
            if (scopeFilter !== "ALL" && (a.scope || "") !== scopeFilter) return false;
            if (!query) return true;
            return (a.name || "").toLowerCase().includes(query)
                || (a.publisher || "").toLowerCase().includes(query);
        });

        list = list.slice().sort((a, b) => {
            if (sortBy === "size") {
                return Number(b.estimatedSizeBytes || 0) - Number(a.estimatedSizeBytes || 0);
            }
            return (a.name || "").localeCompare(b.name || "");
        });

        if (!list.length) {
            tbody.innerHTML = `<tr><td colspan="7" class="empty-cell">No matching installed programs found.</td></tr>`;
            return;
        }

        tbody.innerHTML = list.map((a) => `
            <tr>
                <td><strong>${escapeHtml(a.name)}</strong></td>
                <td>${escapeHtml(a.publisher || "Unknown")}</td>
                <td class="mono-cell">${escapeHtml(a.version || "--")}</td>
                <td class="mono-cell">${escapeHtml(a.installDate || "--")}</td>
                <td class="num">${a.estimatedSizeBytes > 0 ? formatBytes(a.estimatedSizeBytes) : "--"}</td>
                <td><span class="pill-tag ${a.scope === "User" ? "ready" : "partial"}">${escapeHtml(a.scope || "System")}</span></td>
                <td class="num">
                    ${a.uninstallSupported
                        ? `<button type="button" class="btn btn-cc-danger btn-sm uninstall-app-btn" data-id="${escapeHtml(a.id)}" data-name="${escapeHtml(a.name)}" title="${escapeHtml(a.note || "")}">Uninstall</button>`
                        : `<span class="pill-tag" title="${escapeHtml(a.note || "")}">Protected / OS</span>`}
                </td>
            </tr>
        `).join("");

        tbody.querySelectorAll(".uninstall-app-btn").forEach((btn) => {
            btn.addEventListener("click", () => confirmUninstallApp(btn.dataset.id, btn.dataset.name));
        });
    }

    function confirmUninstallApp(appId, appName) {
        openModal(
            `Uninstall "${appName}"?`,
            `<p>PulseClean will launch the official native uninstaller for <strong>${escapeHtml(appName)}</strong>.</p>
             <p>Windows may ask for Administrator approval (UAC) depending on where the program is installed. After the wizard finishes, click <strong>Refresh List</strong>.</p>`,
            [
                { label: "Cancel", cls: "btn-cc-outline", onClick: closeModal },
                {
                    label: "Launch Uninstaller",
                    cls: "btn-cc-danger",
                    onClick: async () => {
                        closeModal();
                        try {
                            const res = await api(`/api/tools/apps/${encodeURIComponent(appId)}/uninstall`, { method: "POST" });
                            showToast(res.message, res.success ? "success" : "info");
                            loadHistory();
                        } catch (err) {
                            showToast(err.message, "error");
                        }
                    }
                }
            ]
        );
    }

    // Disk Analyzer actions
        $("runAnalyzerBtn").addEventListener("click", runDiskAnalysis);

        // Duplicate Finder actions
        $("runDupScanBtn").addEventListener("click", runDuplicateScan);
        $("dupAutoSelectBtn").addEventListener("click", autoSelectDuplicateExtras);
        $("deleteDupsBtn").addEventListener("click", confirmDeleteDuplicates);

        // History & Options actions
        $("clearHistoryBtn").addEventListener("click", clearHistoryLog);
        $("automationForm").addEventListener("submit", saveAutomationPolicy);

        $("modalCloseBtn").addEventListener("click", closeModal);
        $("modalBackdrop").addEventListener("click", (e) => {
            if (e.target === $("modalBackdrop")) closeModal();
        });
    }

    async function initDashboard() {
        await Promise.all([
            loadTelemetry(),
            loadCleanupTargets(),
            loadPowerPlans(),
            loadStartupApps(),
            loadHistory(),
            loadAutomationPolicy()
        ]);
        positionNavRail(true);
        startTelemetryLoop();
    }

    function positionNavRail(instant = false) {
        const rail = $("navRail");
        const activeBtn = document.querySelector(".cc-nav-item.active");
        if (!rail || !activeBtn) return;

        if (instant) rail.style.transition = "none";
        rail.style.height = `${activeBtn.offsetHeight}px`;
        rail.style.transform = `translate3d(0, ${activeBtn.offsetTop}px, 0)`;
        rail.style.opacity = "1";
        if (instant) {
            void rail.offsetWidth;
            rail.style.transition = "";
        }
    }

    function switchTab(tabName) {
        state.activeTab = tabName;
        $("viewTitle").textContent = VIEW_TITLES[tabName] || "PulseClean";

        document.querySelectorAll(".cc-nav-item").forEach((b) => {
            const active = b.dataset.tab === tabName;
            b.classList.toggle("active", active);
            b.setAttribute("aria-selected", String(active));
        });
        positionNavRail(false);

        document.querySelectorAll(".tab-panel").forEach((panel) => {
            const isTarget = panel.id === `tab-${tabName}`;
            panel.classList.toggle("active", isTarget);
        });

        if (tabName === "performance") {
            loadProcesses();
            loadPowerPlans();
        } else if (tabName === "startup") {
            loadStartupApps();
        } else if (tabName === "uninstall") {
            loadInstalledApps(!state.appsLoaded);
        } else if (tabName === "history") {
            loadHistory();
            loadAutomationPolicy();
        }
    }

    function startTelemetryLoop() {
        stopTelemetryLoop();
        state.telemetryTimer = setInterval(loadTelemetry, 3000);
    }

    function stopTelemetryLoop() {
        if (state.telemetryTimer) {
            clearInterval(state.telemetryTimer);
            state.telemetryTimer = null;
        }
    }

    async function api(url, options = {}) {
        const res = await fetch(url, {
            headers: { "Content-Type": "application/json", ...(options.headers || {}) },
            ...options
        });
        const text = await res.text();
        let data = null;
        if (text) {
            try { data = JSON.parse(text); } catch { data = text; }
        }
        if (!res.ok) {
            const msg = (data && data.message) ? data.message : `Request failed (${res.status})`;
            throw new Error(msg);
        }
        return data;
    }

    function animateNumber(key, targetValue, durationMs, formatter) {
        const from = Number(state.displayed[key] ?? 0);
        const to = Number(targetValue ?? 0);
        const prevRaf = state.activeTweens.get(key);
        if (prevRaf) cancelAnimationFrame(prevRaf);

        if (prefersReducedMotion || Math.abs(to - from) < 0.05) {
            state.displayed[key] = to;
            formatter(to);
            return;
        }

        const start = performance.now();
        const tick = (now) => {
            const p = Math.min(1, (now - start) / durationMs);
            const eased = 1 - Math.pow(1 - p, 3);
            const current = from + (to - from) * eased;
            state.displayed[key] = current;
            formatter(current);
            if (p < 1) {
                state.activeTweens.set(key, requestAnimationFrame(tick));
            } else {
                state.displayed[key] = to;
                state.activeTweens.delete(key);
            }
        };
        state.activeTweens.set(key, requestAnimationFrame(tick));
    }

    function pulseBadge(el) {
        if (!el || prefersReducedMotion) return;
        el.classList.remove("pop");
        void el.offsetWidth;
        el.classList.add("pop");
    }

    function triggerHealthFlash() {
        const wrap = $("hcShieldWrap");
        if (!wrap || prefersReducedMotion) return;
        wrap.classList.remove("boost-flash");
        void wrap.offsetWidth;
        wrap.classList.add("boost-flash");
    }

    function setButtonBusy(btn, busy, busyText, idleHtml) {
        if (!btn) return;
        btn.disabled = busy;
        if (busy) {
            btn.dataset.idleHtml = btn.innerHTML;
            btn.innerHTML = `<span class="btn-spinner" aria-hidden="true"></span><span>${escapeHtml(busyText)}</span>`;
        } else {
            btn.innerHTML = idleHtml || btn.dataset.idleHtml || btn.textContent;
        }
    }

    // Telemetry
    async function loadTelemetry() {
        try {
            const t = await api("/api/telemetry");
            state.elevated = Boolean(t.elevated);
            $("hostPill").textContent = t.hostName || "Localhost";
            const privPill = $("privilegePill");
            if (state.elevated) {
                privPill.textContent = "Admin";
                privPill.className = "cc-priv-badge admin";
                privPill.title = "Running elevated: direct DNS flush and system temp access enabled.";
                $("dnsElevationHint").classList.add("hidden");
            } else {
                privPill.textContent = "Standard";
                privPill.className = "cc-priv-badge standard";
                privPill.title = "DNS flush prompts Windows UAC; launch via run-as-admin.bat for full system access.";
                const hint = $("dnsElevationHint");
                hint.textContent = "Windows 11 requires Administrator UAC approval to flush the DNS cache.";
                hint.classList.remove("hidden");
            }

            $("sidebarOsTag").textContent = t.osName || "PC Utility";
            $("osSubtitle").textContent = `${t.osName} (${t.architecture})`;
            $("uptimeValue").textContent = t.uptimeFormatted || "--";
            $("powerPlanBadge").textContent = t.activePowerPlan || "--";
            $("batteryValue").textContent = t.batteryPercent != null
                ? `${t.batteryPercent}% (${t.batteryStatus})`
                : (t.batteryStatus || "AC Power");

            const score = Math.max(0, Math.min(100, t.healthScore || 0));
            animateNumber("health", score, 500, (v) => {
                $("healthScoreValue").textContent = String(Math.round(v));
            });
            $("healthAdvice").textContent = t.healthAdvice || "";
            if (!state.lastReport) {
                $("hcHeadline").textContent = score >= 85
                    ? "Your PC feels like a superstar!"
                    : (score >= 65 ? "Your PC could use a quick tune-up" : "Your PC feels under the weather");
            }

            const badge = $("healthStatusBadge");
            badge.textContent = t.healthStatus || "Score";
            badge.className = "ring-unit" + (score < 65 ? " crit" : (score < 85 ? " warn" : ""));

            const circumference = 326.73;
            const ring = $("healthRingCircle");
            ring.style.strokeDashoffset = String(circumference * (1 - score / 100));
            ring.style.stroke = score >= 85 ? "var(--cc-green)" : (score >= 65 ? "var(--cc-amber)" : "var(--cc-red)");

            // CPU
            const cpu = Number(t.cpuLoadPercent || 0);
            animateNumber("cpu", cpu, 450, (v) => {
                $("cpuPercentValue").textContent = `${v.toFixed(1)}%`;
                $("sidebarCpuVal").textContent = `${v.toFixed(0)}%`;
            });
            $("cpuCoresLabel").textContent = `${t.logicalCores} cores`;
            $("cpuArchLabel").textContent = t.architecture || "x64";
            setProgress("cpuProgressBar", cpu, "cc-progress-fill", "fill-blue");
            setProgress("sidebarCpuBar", cpu, "cc-rail-bar-fill", "fill-blue");
            pushSample(state.cpuHistory, cpu);
            renderSparkline("cpuSparkline", state.cpuHistory, "#1d70d8", "cpuGrad");

            // RAM
            const ram = Number(t.ramUsagePercent || 0);
            animateNumber("ram", ram, 450, (v) => {
                $("ramPercentValue").textContent = `${v.toFixed(1)}%`;
                $("sidebarRamVal").textContent = `${v.toFixed(0)}%`;
            });
            $("ramDetailLabel").textContent = `${formatBytes(t.usedRamBytes)} / ${formatBytes(t.totalRamBytes)}`;
            setProgress("ramProgressBar", ram, "cc-progress-fill", "fill-green");
            setProgress("sidebarRamBar", ram, "cc-rail-bar-fill", "fill-green");
            pushSample(state.ramHistory, ram);
            renderSparkline("ramSparkline", state.ramHistory, "#1f9d55", "ramGrad");

            $("pillarRamValue").textContent = `${ram.toFixed(0)}% RAM used`;
            const ramBadge = $("pillarRamStatus");
            ramBadge.textContent = ram >= 85 ? "High" : (ram >= 72 ? "Moderate" : "Good");
            ramBadge.className = "pill-tag " + (ram >= 85 ? "warn" : (ram >= 72 ? "partial" : "ready"));

            // Disks
            const swapUsed = Math.max(0, (t.totalSwapBytes || 0) - (t.freeSwapBytes || 0));
            $("swapSummaryLabel").textContent = `Swap: ${formatBytes(swapUsed)} / ${formatBytes(t.totalSwapBytes || 0)}`;
            renderDisks(t.disks || []);
        } catch (err) {
            console.error("Telemetry error:", err);
        }
    }

    function setProgress(id, pct, baseCls, toneCls) {
        const el = $(id);
        if (!el) return;
        el.style.width = `${Math.max(0, Math.min(100, pct))}%`;
        let tone = toneCls;
        if (pct >= 88) tone = "fill-rose";
        else if (pct >= 74) tone = "fill-amber";
        el.className = `${baseCls} ${tone}`;
    }

    function pushSample(arr, val) {
        arr.push(val);
        if (arr.length > 24) arr.shift();
    }

    function renderSparkline(svgId, values, color, gradId) {
        const svg = $(svgId);
        if (!svg || values.length === 0) return;
        const w = 240, h = 38;
        const step = values.length > 1 ? w / (values.length - 1) : w;
        const coords = values.map((v, i) => ({
            x: i * step,
            y: h - 4 - (Math.max(0, Math.min(100, v)) / 100) * (h - 8)
        }));

        let lineD = `M ${coords[0].x.toFixed(1)},${coords[0].y.toFixed(1)}`;
        for (let i = 1; i < coords.length; i++) {
            const prev = coords[i - 1];
            const curr = coords[i];
            const midX = ((prev.x + curr.x) / 2).toFixed(1);
            lineD += ` C ${midX},${prev.y.toFixed(1)} ${midX},${curr.y.toFixed(1)} ${curr.x.toFixed(1)},${curr.y.toFixed(1)}`;
        }
        const last = coords[coords.length - 1];
        const areaD = `${lineD} L ${last.x.toFixed(1)},${h} L 0,${h} Z`;

        svg.innerHTML = `
            <defs>
                <linearGradient id="${gradId}" x1="0" y1="0" x2="0" y2="1">
                    <stop offset="0%" stop-color="${color}" stop-opacity="0.22"/>
                    <stop offset="100%" stop-color="${color}" stop-opacity="0.02"/>
                </linearGradient>
            </defs>
            <path d="${areaD}" fill="url(#${gradId})"></path>
            <path d="${lineD}" fill="none" stroke="${color}" stroke-width="1.8" stroke-linecap="round"></path>
            <circle cx="${last.x.toFixed(1)}" cy="${last.y.toFixed(1)}" r="2.4" fill="${color}"></circle>
        `;
    }

    function renderDisks(disks) {
        const container = $("diskListContainer");
        if (!disks.length) {
            container.innerHTML = `<div class="empty-muted">No fixed drives detected.</div>`;
            return;
        }
        container.innerHTML = disks.map((d) => {
            const tone = d.usagePercent >= 88 ? "fill-rose" : (d.usagePercent >= 75 ? "fill-amber" : "fill-blue");
            return `
                <div>
                    <div class="disk-item-top">
                        <strong>${escapeHtml(d.mount)} ${d.label ? `(${escapeHtml(d.label)})` : ""}</strong>
                        <span>${formatBytes(d.freeBytes)} free / ${formatBytes(d.totalBytes)}</span>
                    </div>
                    <div class="cc-progress-track">
                        <div class="cc-progress-fill ${tone}" style="width:${d.usagePercent}%"></div>
                    </div>
                </div>
            `;
        }).join("");
    }

    // Health Check Wizard
    async function runHealthCheckScan() {
        const btn = $("hcScanBtn");
        const hero = $("hcHeroCard");
        setButtonBusy(btn, true, "Scanning...");
        hero.classList.add("is-scanning");
        $("hcHeadline").textContent = "Checking your PC's health...";
        try {
            const minAgeHours = Number($("minAgeSelect").value || 24);
            const [report] = await Promise.all([
                api("/api/cleanup/scan", {
                    method: "POST",
                    body: JSON.stringify({ targetIds: [], minAgeHours })
                }),
                loadStartupApps(),
                loadTelemetry()
            ]);
            applyCleanupReport(report, true);
            const totalJunk = Number(report.totalReclaimableBytes || 0);
            $("hcHeadline").textContent = totalJunk > 0
                ? `${formatBytes(totalJunk)} of junk & cache found`
                : "Your PC looks clean and healthy!";
            showToast(`Health Check complete: ${formatBytes(totalJunk)} reclaimable across ${report.totalEligibleFiles} ${plural(report.totalEligibleFiles, "file")}.`, "info");
            loadHistory();
        } catch (err) {
            showToast(err.message, "error");
        } finally {
            hero.classList.remove("is-scanning");
            setButtonBusy(btn, false, "", `<svg class="btn-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" aria-hidden="true"><circle cx="11" cy="11" r="7"/><line x1="21" y1="21" x2="16.65" y2="16.65"/></svg><span>Scan PC</span>`);
        }
    }

    async function runMakeItBetter() {
        if (state.selectedTargetIds.size === 0) {
            selectDefaultTargets();
        }
        const safeIds = Array.from(state.selectedTargetIds);
        const btn = $("hcFixBtn");
        const hero = $("hcHeroCard");
        setButtonBusy(btn, true, "Fixing...");
        hero.classList.add("is-scanning");
        try {
            const payload = {
                cleanupTargetIds: safeIds,
                minAgeHours: Number($("minAgeSelect").value || 24),
                cleanTemp: true,
                flushDns: true,
                elevateDns: false,
                trimMemory: true,
                powerPlanGuid: null
            };
            const report = await api("/api/performance/boost", {
                method: "POST",
                body: JSON.stringify(payload)
            });
            triggerHealthFlash();
            const freedBytes = Number(report.diskReclaimedBytes || 0);
            const deletedFiles = Number(report.filesDeleted || 0);
            $("hcHeadline").textContent = freedBytes > 0
                ? `Cleaned ${formatBytes(freedBytes)} — your PC feels like a superstar!`
                : "Your PC feels like a superstar!";
            $("pillarJunkValue").textContent = deletedFiles > 0 ? `${formatBytes(freedBytes)} freed` : "Clean";
            $("pillarJunkStatus").textContent = "Optimized";
            $("pillarJunkStatus").className = "pill-tag ready";
            $("pillarBrowserStatus").textContent = "Optimized";
            $("pillarBrowserStatus").className = "pill-tag ready";
            $("reclaimableBadge").textContent = formatBytes(freedBytes);
            pulseBadge($("reclaimableBadge"));
            showToast(report.summary, report.overallSuccess ? "success" : "info");
            await Promise.all([loadTelemetry(), loadHistory(), loadPowerPlans()]);
        } catch (err) {
            showToast(err.message, "error");
        } finally {
            hero.classList.remove("is-scanning");
            setButtonBusy(btn, false, "", `<span>Make it better</span>`);
        }
    }

    function updateHealthPillarsFromReport(report, fromScan) {
        if (!report || !report.targets) return;
        const targetMap = new Map(state.targets.map((t) => [t.id, t]));
        let junkBytes = 0, junkFiles = 0;
        let browserBytes = 0, browserFiles = 0;

        report.targets.forEach((r) => {
            const info = targetMap.get(r.targetId);
            const bytes = fromScan || report.dryRun ? (r.reclaimableBytes || 0) : (r.reclaimedBytes || 0);
            const files = fromScan || report.dryRun ? (r.eligibleFiles || 0) : (r.deletedFiles || 0);
            if (info && info.category === "BROWSER_CACHE") {
                browserBytes += bytes;
                browserFiles += files;
            } else {
                junkBytes += bytes;
                junkFiles += files;
            }
        });

        $("pillarJunkValue").textContent = fromScan
            ? `${formatBytes(junkBytes)} (${junkFiles} ${plural(junkFiles, "file")})`
            : `${formatBytes(junkBytes)} freed`;
        $("pillarJunkStatus").textContent = fromScan ? (junkFiles > 0 ? "Needs clean" : "Clean") : "Cleaned";
        $("pillarJunkStatus").className = "pill-tag " + (fromScan && junkFiles > 0 ? "partial" : "ready");

        $("pillarBrowserValue").textContent = fromScan
            ? `${formatBytes(browserBytes)} (${browserFiles} ${plural(browserFiles, "file")})`
            : `${formatBytes(browserBytes)} freed`;
        $("pillarBrowserStatus").textContent = fromScan ? (browserFiles > 0 ? "Needs clean" : "Clean") : "Cleaned";
        $("pillarBrowserStatus").className = "pill-tag " + (fromScan && browserFiles > 0 ? "partial" : "ready");
    }

    // Custom Clean Category Tree & Summary Table
    async function loadCleanupTargets() {
        try {
            state.targets = await api("/api/cleanup/targets");
            if (state.selectedTargetIds.size === 0) {
                state.targets.forEach((t) => {
                    if (t.selectedByDefault) state.selectedTargetIds.add(t.id);
                });
            }
            renderCleanupTargets(state.lastReport, state.lastReportFromScan);
        } catch (err) {
            showToast(err.message, "error");
        }
    }

    function selectDefaultTargets() {
        state.selectedTargetIds.clear();
        state.targets.forEach((t) => {
            if (t.selectedByDefault) state.selectedTargetIds.add(t.id);
        });
        renderCleanupTargets(state.lastReport, state.lastReportFromScan);
        showToast("Selected recommended safe temp and browser cache targets.", "info");
    }

    function selectAllTargets() {
        state.targets.forEach((t) => state.selectedTargetIds.add(t.id));
        renderCleanupTargets(state.lastReport, state.lastReportFromScan);
    }

    function clearAllTargets() {
        state.selectedTargetIds.clear();
        renderCleanupTargets(state.lastReport, state.lastReportFromScan);
    }

    function renderCleanupTree(report) {
        const container = $("cleanupCategoryTree");
        if (!container) return;

        const visibleCats = state.cleanSubTab === "applications" ? APP_CATEGORIES : SYSTEM_CATEGORIES;
        const resultMap = new Map();
        if (report && report.targets) {
            report.targets.forEach((r) => resultMap.set(r.targetId, r));
        }

        const groups = new Map();
        visibleCats.forEach((cat) => groups.set(cat, []));
        state.targets.forEach((t) => {
            if (groups.has(t.category)) {
                groups.get(t.category).push(t);
            }
        });

        let html = "";
        groups.forEach((items, cat) => {
            if (!items.length) return;
            const collapsed = state.collapsedCategories.has(cat);
            const selectedCount = items.filter((i) => state.selectedTargetIds.has(i.id)).length;
            const groupBytes = items.reduce((acc, item) => {
                const res = resultMap.get(item.id);
                if (!res) return acc;
                return acc + (report && !report.dryRun && res.reclaimedBytes > 0 ? res.reclaimedBytes : (res.reclaimableBytes || 0));
            }, 0);

            html += `
                <div class="tree-group ${collapsed ? "collapsed" : ""}" data-cat="${escapeHtml(cat)}">
                    <div class="tree-group-header">
                        <button type="button" class="tree-group-toggle" data-toggle-cat="${escapeHtml(cat)}" aria-label="Toggle ${escapeHtml(CATEGORY_LABELS[cat] || cat)}">▾</button>
                        <input type="checkbox" class="tree-cat-cb" data-cat="${escapeHtml(cat)}" ${selectedCount === items.length ? "checked" : ""}>
                        <span class="tree-group-title">${escapeHtml(CATEGORY_LABELS[cat] || cat)}</span>
                        <span class="tree-group-size">${report ? formatBytes(groupBytes) : `${selectedCount}/${items.length}`}</span>
                    </div>
                    <div class="tree-items">
                        ${items.map((t) => {
                            const res = resultMap.get(t.id);
                            const sizeText = res ? formatBytes(report && !report.dryRun && res.reclaimedBytes > 0 ? res.reclaimedBytes : res.reclaimableBytes) : "";
                            return `
                                <label class="tree-item" title="${escapeHtml(t.description)}">
                                    <span class="tree-item-left">
                                        <input type="checkbox" class="tree-target-cb" value="${escapeHtml(t.id)}" ${state.selectedTargetIds.has(t.id) ? "checked" : ""}>
                                        <span class="tree-item-name">${escapeHtml(t.name)}</span>
                                    </span>
                                    <span class="tree-item-size">${escapeHtml(sizeText)}</span>
                                </label>
                            `;
                        }).join("")}
                    </div>
                </div>
            `;
        });

        container.innerHTML = html || `<div class="empty-muted">No items in this category.</div>`;

        container.querySelectorAll(".tree-cat-cb").forEach((cb) => {
            const cat = cb.dataset.cat;
            const items = groups.get(cat) || [];
            const selectedCount = items.filter((i) => state.selectedTargetIds.has(i.id)).length;
            cb.indeterminate = selectedCount > 0 && selectedCount < items.length;
            cb.addEventListener("change", (e) => {
                e.stopPropagation();
                items.forEach((i) => {
                    if (cb.checked) state.selectedTargetIds.add(i.id);
                    else state.selectedTargetIds.delete(i.id);
                });
                renderCleanupTargets(state.lastReport, state.lastReportFromScan);
            });
        });

        container.querySelectorAll(".tree-target-cb").forEach((cb) => {
            cb.addEventListener("change", () => {
                if (cb.checked) state.selectedTargetIds.add(cb.value);
                else state.selectedTargetIds.delete(cb.value);
                renderCleanupTargets(state.lastReport, state.lastReportFromScan);
            });
        });

        container.querySelectorAll("[data-toggle-cat]").forEach((btn) => {
            btn.addEventListener("click", (e) => {
                e.stopPropagation();
                const cat = btn.dataset.toggleCat;
                if (state.collapsedCategories.has(cat)) state.collapsedCategories.delete(cat);
                else state.collapsedCategories.add(cat);
                btn.closest(".tree-group")?.classList.toggle("collapsed");
            });
        });
    }

    function renderCleanupSummaryTable(report, fromScan) {
        const tbody = $("cleanupSummaryBody");
        if (!tbody) return;
        const resultMap = new Map();
        if (report && report.targets) {
            report.targets.forEach((r) => resultMap.set(r.targetId, r));
        }

        const rows = state.targets.map((t) => {
            const res = resultMap.get(t.id);
            const selected = state.selectedTargetIds.has(t.id);
            if (!res) {
                return `
                    <tr>
                        <td><strong>${escapeHtml(t.name)}</strong></td>
                        <td>${escapeHtml(CATEGORY_LABELS[t.category] || t.category)}</td>
                        <td><span class="pill-tag">${selected ? "Selected" : "Unchecked"}</span></td>
                        <td class="num">--</td>
                        <td class="num">--</td>
                    </tr>
                `;
            }
            const pillCls = res.status === "READY" || res.status === "EMPTY"
                ? "ready"
                : (res.status === "PARTIAL_ACCESS" || res.status === "SPECIAL_SHELL" ? "partial" : "warn");
            const filesVal = fromScan || report.dryRun ? res.eligibleFiles : res.deletedFiles;
            const bytesVal = fromScan || report.dryRun ? res.reclaimableBytes : res.reclaimedBytes;
            return `
                <tr>
                    <td><strong>${escapeHtml(t.name)}</strong></td>
                    <td>${escapeHtml(CATEGORY_LABELS[t.category] || t.category)}</td>
                    <td><span class="pill-tag ${pillCls}">${escapeHtml(res.status.replace("_", " "))}</span></td>
                    <td class="num">${filesVal}</td>
                    <td class="num"><strong>${formatBytes(bytesVal)}</strong></td>
                </tr>
            `;
        }).join("");

        tbody.innerHTML = rows || `<tr><td colspan="5" class="empty-cell">No cleanup targets available.</td></tr>`;
    }

    function renderCleanupTargets(report, fromScan = true) {
        renderCleanupTree(report);
        renderCleanupSummaryTable(report, fromScan);

        const grid = $("cleanupTargetsGrid");
        const resultMap = new Map();
        if (report && report.targets) {
            report.targets.forEach((r) => resultMap.set(r.targetId, r));
        }

        grid.innerHTML = state.targets.map((t) => {
            const res = resultMap.get(t.id);
            const checked = state.selectedTargetIds.has(t.id);
            const pathLabel = (t.resolvedPaths && t.resolvedPaths.length) ? t.resolvedPaths.join(" | ") : "";
            let statusBadge = `<span class="pill-tag">Not scanned</span>`;
            let sizeInfo = t.requiresConfirmation ? "Requires opt-in" : "Ready";

            if (res) {
                const pillCls = res.status === "READY" || res.status === "EMPTY"
                    ? "ready"
                    : (res.status === "PARTIAL_ACCESS" || res.status === "SPECIAL_SHELL" ? "partial" : "warn");
                statusBadge = `<span class="pill-tag ${pillCls}">${escapeHtml(res.status.replace("_", " "))}</span>`;
                sizeInfo = `${formatBytes(res.reclaimableBytes)} (${res.eligibleFiles} ${plural(res.eligibleFiles, "file")})`;
            }

            return `
                <article class="target-card ${checked ? "selected" : ""}">
                    <div class="target-top">
                        <label class="target-check-label">
                            <input type="checkbox" class="cleanup-target-cb" value="${escapeHtml(t.id)}" ${checked ? "checked" : ""}>
                            <div>
                                <div class="target-cat">${escapeHtml(CATEGORY_LABELS[t.category] || t.category)}</div>
                                <div class="target-title">${escapeHtml(t.name)}</div>
                            </div>
                        </label>
                        ${statusBadge}
                    </div>
                    <p class="target-desc">${escapeHtml(t.description)}</p>
                    <div class="target-path" title="${escapeHtml(pathLabel)}">${escapeHtml(pathLabel)}</div>
                    <div class="target-footer">
                        <span>${escapeHtml(res ? res.note : (t.requiresConfirmation ? "Confirmation required" : "Safe temp target"))}</span>
                        <strong>${escapeHtml(sizeInfo)}</strong>
                    </div>
                </article>
            `;
        }).join("");

        grid.querySelectorAll(".cleanup-target-cb").forEach((cb) => {
            cb.addEventListener("change", (e) => {
                if (e.target.checked) state.selectedTargetIds.add(e.target.value);
                else state.selectedTargetIds.delete(e.target.value);
                renderCleanupTargets(state.lastReport, state.lastReportFromScan);
            });
        });
    }

    function renderSkeletonRows(tbodyId, cols, count = 4) {
        const tbody = $(tbodyId);
        if (!tbody) return;
        tbody.innerHTML = Array.from({ length: count }, () => `
            <tr>${Array.from({ length: cols }, () => `<td><div class="skeleton-bar"></div></td>`).join("")}</tr>
        `).join("");
    }

    async function runCleanupScan() {
        const btn = $("scanCleanupBtn");
        const banner = $("cleanupSummaryBanner");
        setButtonBusy(btn, true, "Analyzing...");
        banner.classList.add("is-scanning");
        banner.classList.remove("is-cleaned");
        $("cleanupSummaryTitle").textContent = "ANALYZING...";
        renderSkeletonRows("cleanupSummaryBody", 5, 6);
        try {
            const minAgeHours = Number($("minAgeSelect").value || 24);
            const report = await api("/api/cleanup/scan", {
                method: "POST",
                body: JSON.stringify({ targetIds: [], minAgeHours })
            });
            applyCleanupReport(report, true);
            showToast(report.message, "info");
            loadHistory();
        } catch (err) {
            showToast(err.message, "error");
            renderCleanupSummaryTable(state.lastReport, state.lastReportFromScan);
        } finally {
            banner.classList.remove("is-scanning");
            setButtonBusy(btn, false, "", "Analyze");
        }
    }

    function confirmAndRunCleanup() {
        const targetIds = Array.from(state.selectedTargetIds);
        if (!targetIds.length) {
            showToast("Please select at least one item to clean.", "error");
            return;
        }
        const minAgeHours = Number($("minAgeSelect").value || 24);
        const dryRun = $("dryRunToggle").checked;
        const includesRecycleBin = targetIds.includes("RECYCLE_BIN");

        if (dryRun) {
            executeCleanup(targetIds, minAgeHours, true);
            return;
        }

        openModal(
            "Confirm Custom Clean",
            `<p>PulseClean will permanently delete eligible files (${minAgeHours === 0 ? "all unlocked ages" : `older than ${minAgeHours}h`}) across <strong>${targetIds.length}</strong> selected item(s).</p>
             ${includesRecycleBin ? `<p style="color: var(--cc-amber);"><strong>Warning:</strong> Recycle Bin / Trash is selected and will be permanently emptied.</p>` : ""}
             <p>Locked or in-use OS files are automatically skipped safely.</p>`,
            [
                { label: "Cancel", cls: "btn-cc-outline", onClick: closeModal },
                {
                    label: "Continue",
                    cls: "btn-cc-green",
                    onClick: () => {
                        closeModal();
                        executeCleanup(targetIds, minAgeHours, false);
                    }
                }
            ]
        );
    }

    async function executeCleanup(targetIds, minAgeHours, dryRun) {
        const btn = $("executeCleanupBtn");
        const banner = $("cleanupSummaryBanner");
        setButtonBusy(btn, true, dryRun ? "Simulating..." : "Cleaning...");
        banner.classList.add("is-scanning");
        $("cleanupSummaryTitle").textContent = dryRun ? "SIMULATING CLEANUP..." : "CLEANING...";
        try {
            const report = await api("/api/cleanup/execute", {
                method: "POST",
                body: JSON.stringify({ targetIds, minAgeHours, dryRun })
            });
            applyCleanupReport(report, false);
            if (!dryRun) triggerHealthFlash();
            showToast(report.message, "success");
            await Promise.all([loadTelemetry(), loadHistory()]);
        } catch (err) {
            showToast(err.message, "error");
        } finally {
            banner.classList.remove("is-scanning");
            setButtonBusy(btn, false, "", "Run Cleaner");
        }
    }

    function applyCleanupReport(report, fromScan) {
        state.lastReport = report;
        state.lastReportFromScan = fromScan;
        const secs = ((report.durationMs || 0) / 1000).toFixed(3);
        const banner = $("cleanupSummaryBanner");
        banner.classList.toggle("is-cleaned", !fromScan && !report.dryRun);

        const statusPrefix = fromScan
            ? "ANALYSIS COMPLETE"
            : (report.dryRun ? "DRY-RUN SIMULATION COMPLETE" : "CLEANING COMPLETE");
        $("cleanupSummaryTitle").textContent = `${statusPrefix} - (${secs} secs)`;
        const bytesVal = fromScan || report.dryRun ? report.totalReclaimableBytes : report.totalReclaimedBytes;
        const filesVal = fromScan || report.dryRun ? report.totalEligibleFiles : report.totalDeletedFiles;
        $("cleanupSummarySub").textContent = fromScan
            ? `${formatBytes(bytesVal)} to be removed. (Approximate size) • Age filter: ${report.minAgeHours}h`
            : `${formatBytes(bytesVal)} removed across ${filesVal} ${plural(filesVal, "file")}.`;

        $("bannerReclaimable").textContent = formatBytes(bytesVal);
        $("bannerFiles").textContent = String(filesVal);
        $("bannerSkipped").textContent = String(report.totalSkippedFiles);
        $("reclaimableBadge").textContent = formatBytes(bytesVal);
        pulseBadge($("reclaimableBadge"));

        const bar = $("cleanupProgressBar");
        if (bar) bar.style.width = "100%";

        updateHealthPillarsFromReport(report, fromScan);
        renderCleanupTargets(report, fromScan);
        renderLargestFiles(report.largestFiles || []);
    }

    function renderLargestFiles(files) {
        const tbody = $("largestFilesBody");
        if (!files.length) {
            tbody.innerHTML = `<tr><td colspan="5" class="empty-cell">No eligible temp files found for the selected filter.</td></tr>`;
            return;
        }
        tbody.innerHTML = files.map((f) => `
            <tr>
                <td><span class="pill-tag">${escapeHtml(f.targetId)}</span></td>
                <td><strong>${escapeHtml(f.fileName)}</strong></td>
                <td class="mono-cell" title="${escapeHtml(f.fullPath)}">${escapeHtml(f.fullPath)}</td>
                <td class="num">${f.ageHours}h</td>
                <td class="num"><strong>${formatBytes(f.sizeBytes)}</strong></td>
            </tr>
        `).join("");
    }

    // Performance Optimizer
    async function runFlushDns(elevate = false) {
        const btn = $("flushDnsBtn");
        setButtonBusy(btn, true, elevate ? "Waiting for UAC..." : "Flushing DNS...");
        try {
            const res = await api(`/api/performance/flush-dns?elevate=${elevate ? "true" : "false"}`, { method: "POST" });
            if (!res.success && res.requiresElevation && !elevate) {
                openModal(
                    "Administrator Permission Required",
                    `<p>Windows 11 requires Administrator privileges to clear the system DNS resolver cache.</p>
                     <p>Click <strong>Flush with Windows UAC</strong> below to approve a one-time elevation prompt, or restart PulseClean using <code>run-as-admin.bat</code>.</p>`,
                    [
                        { label: "Cancel", cls: "btn-cc-outline", onClick: closeModal },
                        {
                            label: "Flush with Windows UAC",
                            cls: "btn-cc-blue",
                            onClick: () => {
                                closeModal();
                                runFlushDns(true);
                            }
                        }
                    ]
                );
            } else {
                showToast(res.summary, res.success ? "success" : "error");
            }
            loadHistory();
        } catch (err) {
            showToast(err.message, "error");
        } finally {
            setButtonBusy(btn, false, "", "Flush DNS Now");
        }
    }

    async function runTrimMemory() {
        const btn = $("trimMemoryBtn");
        const quickBtn = $("quickTrimRamBtn");
        setButtonBusy(btn, true, "Optimizing...");
        setButtonBusy(quickBtn, true, "Trimming...");
        try {
            const res = await api("/api/performance/trim-memory", { method: "POST" });
            if (res.success) triggerHealthFlash();
            showToast(res.summary, res.success ? "success" : "error");
            await Promise.all([loadTelemetry(), loadHistory()]);
        } catch (err) {
            showToast(err.message, "error");
        } finally {
            setButtonBusy(btn, false, "", "Optimize Memory");
            setButtonBusy(quickBtn, false, "", "Trim RAM");
        }
    }

    async function loadPowerPlans() {
        try {
            state.powerPlans = await api("/api/performance/power-plans");
            const sel = $("powerPlanSelect");
            sel.innerHTML = state.powerPlans.map((p) =>
                `<option value="${escapeHtml(p.guid)}" ${p.active ? "selected" : ""}>${escapeHtml(p.name)}${p.active ? " (Active)" : ""}</option>`
            ).join("");
        } catch (err) {
            console.error("Power plan error:", err);
        }
    }

    async function applyPowerPlan() {
        const guid = $("powerPlanSelect").value;
        if (!guid) return;
        const btn = $("applyPowerPlanBtn");
        setButtonBusy(btn, true, "Applying...");
        try {
            const res = await api("/api/performance/power-plans/activate", {
                method: "POST",
                body: JSON.stringify({ guid })
            });
            showToast(res.summary, res.success ? "success" : "error");
            await Promise.all([loadPowerPlans(), loadTelemetry(), loadHistory()]);
        } catch (err) {
            showToast(err.message, "error");
        } finally {
            setButtonBusy(btn, false, "", "Apply");
        }
    }

    async function loadProcesses() {
        const sort = $("processSortSelect").value || "memory";
        try {
            state.processes = await api(`/api/performance/processes?sort=${encodeURIComponent(sort)}&limit=35`);
            renderProcessTable();
        } catch (err) {
            showToast(err.message, "error");
        }
    }

    function renderProcessTable() {
        const tbody = $("processesTableBody");
        const query = ($("processSearchInput").value || "").trim().toLowerCase();
        const filtered = state.processes.filter((p) =>
            !query || p.name.toLowerCase().includes(query) || String(p.pid).includes(query)
        );
        if (!filtered.length) {
            tbody.innerHTML = `<tr><td colspan="6" class="empty-cell">No matching processes found.</td></tr>`;
            return;
        }
        tbody.innerHTML = filtered.map((p) => `
            <tr>
                <td class="num"><span class="mono-pill">${p.pid}</span></td>
                <td>
                    <strong>${escapeHtml(p.name)}</strong>
                    ${p.executablePath ? `<div class="mono-cell" title="${escapeHtml(p.executablePath)}">${escapeHtml(p.executablePath)}</div>` : ""}
                </td>
                <td class="num"><strong>${Number(p.memoryMb).toFixed(1)} MB</strong></td>
                <td class="num">${Number(p.cpuSeconds).toFixed(1)}s</td>
                <td><span class="pill-tag ${p.killable ? "ready" : "partial"}">${escapeHtml(p.protectionReason)}</span></td>
                <td class="num">
                    ${p.killable
                        ? `<button type="button" class="btn btn-cc-danger btn-sm kill-proc-btn" data-pid="${p.pid}" data-name="${escapeHtml(p.name)}">End Task</button>`
                        : `<span class="pill-tag">Protected</span>`}
                </td>
            </tr>
        `).join("");

        tbody.querySelectorAll(".kill-proc-btn").forEach((btn) => {
            btn.addEventListener("click", () => confirmKillProcess(btn.dataset.pid, btn.dataset.name));
        });
    }

    function confirmKillProcess(pid, name) {
        openModal(
            `End Process "${name}"?`,
            `<p>Terminating <strong>${escapeHtml(name)}</strong> (PID ${pid}) may discard unsaved work in that application.</p>`,
            [
                { label: "Cancel", cls: "btn-cc-outline", onClick: closeModal },
                {
                    label: "End Process",
                    cls: "btn-cc-danger",
                    onClick: async () => {
                        closeModal();
                        try {
                            const res = await api(`/api/performance/processes/${pid}/terminate`, { method: "POST" });
                            showToast(res.summary, res.success ? "success" : "error");
                            await Promise.all([loadProcesses(), loadTelemetry(), loadHistory()]);
                        } catch (err) {
                            showToast(err.message, "error");
                        }
                    }
                }
            ]
        );
    }

    // Startup
    async function loadStartupApps() {
        try {
            state.startupApps = await api("/api/performance/startup");
            const highCount = state.startupApps.filter((a) => a.impactLevel === "HIGH").length;
            const otherCount = state.startupApps.length - highCount;

            $("startupCountBadge").textContent = String(state.startupApps.length);
            pulseBadge($("startupCountBadge"));
            $("startupTotalStat").textContent = String(state.startupApps.length);
            $("startupHighStat").textContent = String(highCount);
            $("startupOtherStat").textContent = String(otherCount);

            $("pillarStartupValue").textContent = `${state.startupApps.length} ${plural(state.startupApps.length, "app")}`;
            const sBadge = $("pillarStartupStatus");
            sBadge.textContent = highCount > 2 ? `${highCount} high impact` : (highCount > 0 ? `${highCount} high` : "Good");
            sBadge.className = "pill-tag " + (highCount > 2 ? "warn" : (highCount > 0 ? "partial" : "ready"));

            renderStartupTable();
        } catch (err) {
            console.error("Startup error:", err);
        }
    }

    function renderStartupTable() {
        const tbody = $("startupTableBody");
        const query = ($("startupSearchInput")?.value || "").trim().toLowerCase();
        const filtered = state.startupApps.filter((a) =>
            !query || (a.name || "").toLowerCase().includes(query) || (a.command || "").toLowerCase().includes(query)
        );
        if (!filtered.length) {
            tbody.innerHTML = `<tr><td colspan="5" class="empty-cell">No matching startup entries detected.</td></tr>`;
            return;
        }
        tbody.innerHTML = filtered.map((a) => {
            const badgeCls = a.impactLevel === "HIGH" ? "warn" : (a.impactLevel === "MEDIUM" ? "partial" : "ready");
            return `
                <tr>
                    <td><strong>${escapeHtml(a.name)}</strong></td>
                    <td><span class="pill-tag ${badgeCls}">${escapeHtml(a.impactLevel)}</span></td>
                    <td class="mono-cell">${escapeHtml(a.location)}</td>
                    <td class="mono-cell" title="${escapeHtml(a.command)}">${escapeHtml(a.command)}</td>
                    <td>${escapeHtml(a.recommendation)}</td>
                </tr>
            `;
        }).join("");
    }

    // Uninstall Apps (CCleaner Tools > Uninstall)
    async function loadInstalledApps(forceRefresh = false) {
        const btn = $("refreshAppsBtn");
        setButtonBusy(btn, true, "Scanning...");
        if (!state.appsLoaded) {
            renderSkeletonRows("appsTableBody", 7, 6);
        }
        try {
            const apps = await api(`/api/tools/apps?refresh=${forceRefresh ? "true" : "false"}`);
            state.installedApps = Array.isArray(apps) ? apps : [];
            state.appsLoaded = true;

            const removable = state.installedApps.filter((a) => a.uninstallSupported).length;
            const totalSize = state.installedApps.reduce((sum, a) => sum + Number(a.estimatedSizeBytes || 0), 0);

            $("appsTotalStat").textContent = String(state.installedApps.length);
            $("appsRemovableStat").textContent = String(removable);
            $("appsTotalSizeStat").textContent = totalSize > 0 ? formatBytes(totalSize) : "--";

            const badge = $("appsCountBadge");
            badge.textContent = String(state.installedApps.length);
            badge.classList.toggle("hidden", state.installedApps.length === 0);
            pulseBadge(badge);

            renderInstalledAppsTable();
        } catch (err) {
            showToast(err.message, "error");
            $("appsTableBody").innerHTML = `<tr><td colspan="7" class="empty-cell">Could not load installed programs: ${escapeHtml(err.message)}</td></tr>`;
        } finally {
            setButtonBusy(btn, false, "", "Refresh List");
        }
    }

    function renderInstalledAppsTable() {
        const tbody = $("appsTableBody");
        const query = ($("appSearchInput")?.value || "").trim().toLowerCase();
        const scopeFilter = $("appScopeFilter")?.value || "ALL";
        const sortBy = $("appSortSelect")?.value || "name";

        let list = state.installedApps.filter((a) => {
            if (scopeFilter !== "ALL" && (a.scope || "") !== scopeFilter) return false;
            if (!query) return true;
            return (a.name || "").toLowerCase().includes(query)
                || (a.publisher || "").toLowerCase().includes(query);
        });

        list = list.slice().sort((a, b) => {
            if (sortBy === "size") {
                return Number(b.estimatedSizeBytes || 0) - Number(a.estimatedSizeBytes || 0);
            }
            return (a.name || "").localeCompare(b.name || "");
        });

        if (!list.length) {
            tbody.innerHTML = `<tr><td colspan="7" class="empty-cell">No matching installed programs found.</td></tr>`;
            return;
        }

        tbody.innerHTML = list.map((a) => `
            <tr>
                <td><strong>${escapeHtml(a.name)}</strong></td>
                <td>${escapeHtml(a.publisher || "Unknown")}</td>
                <td class="mono-cell">${escapeHtml(a.version || "--")}</td>
                <td class="mono-cell">${escapeHtml(a.installDate || "--")}</td>
                <td class="num">${a.estimatedSizeBytes > 0 ? formatBytes(a.estimatedSizeBytes) : "--"}</td>
                <td><span class="pill-tag ${a.scope === "User" ? "ready" : "partial"}">${escapeHtml(a.scope || "System")}</span></td>
                <td class="num">
                    ${a.uninstallSupported
                        ? `<button type="button" class="btn btn-cc-danger btn-sm uninstall-app-btn" data-id="${escapeHtml(a.id)}" data-name="${escapeHtml(a.name)}" title="${escapeHtml(a.note || "")}">Uninstall</button>`
                        : `<span class="pill-tag" title="${escapeHtml(a.note || "")}">Protected / OS</span>`}
                </td>
            </tr>
        `).join("");

        tbody.querySelectorAll(".uninstall-app-btn").forEach((btn) => {
            btn.addEventListener("click", () => confirmUninstallApp(btn.dataset.id, btn.dataset.name));
        });
    }

    function confirmUninstallApp(appId, appName) {
        openModal(
            `Uninstall "${appName}"?`,
            `<p>PulseClean will launch the official native uninstaller for <strong>${escapeHtml(appName)}</strong>.</p>
             <p>Windows may ask for Administrator approval (UAC) depending on where the program is installed. After the wizard finishes, click <strong>Refresh List</strong>.</p>`,
            [
                { label: "Cancel", cls: "btn-cc-outline", onClick: closeModal },
                {
                    label: "Launch Uninstaller",
                    cls: "btn-cc-danger",
                    onClick: async () => {
                        closeModal();
                        try {
                            const res = await api(`/api/tools/apps/${encodeURIComponent(appId)}/uninstall`, { method: "POST" });
                            showToast(res.message, res.success ? "success" : "info");
                            loadHistory();
                        } catch (err) {
                            showToast(err.message, "error");
                        }
                    }
                }
            ]
        );
    }

    // Disk Analyzer
    async function runDiskAnalysis() {
        const scope = $("analyzerScopeSelect").value || "DOWNLOADS";
        const btn = $("runAnalyzerBtn");
        const banner = $("analyzerSummaryBanner");
        setButtonBusy(btn, true, "Analyzing...");
        banner.classList.add("is-scanning");
        renderSkeletonRows("analyzerFilesBody", 5, 5);
        try {
            const report = await api(`/api/tools/disk-analyzer?scope=${encodeURIComponent(scope)}`);
            state.lastAnalysis = report;
            $("analyzerSummaryTitle").textContent = report.truncated
                ? `Analyzed first ${report.totalFiles.toLocaleString()} files in ${scope} (cap reached)`
                : `Analysis complete for ${scope}`;
            $("analyzerSummarySub").textContent = `Scanned ${report.scannedPath} in ${report.durationMs} ms (read-only)`;
            $("analyzerScannedPath").textContent = report.scannedPath;
            $("analyzerTotalSize").textContent = formatBytes(report.totalBytes);
            $("analyzerTotalFiles").textContent = report.totalFiles.toLocaleString();
            $("analyzerDuration").textContent = `${report.durationMs} ms`;
            renderAnalyzerCategories(report.categories || []);
            renderAnalyzerFiles(report.largestFiles || []);
            showToast(`Disk Analyzer found ${formatBytes(report.totalBytes)} across ${report.totalFiles.toLocaleString()} ${plural(report.totalFiles, "file")}.`, "info");
        } catch (err) {
            showToast(err.message, "error");
            renderAnalyzerFiles([]);
        } finally {
            banner.classList.remove("is-scanning");
            setButtonBusy(btn, false, "", "Analyze Folder");
        }
    }

    function categoryColorClass(name) {
        const lower = (name || "").toLowerCase();
        if (lower.includes("video")) return "cat-videos";
        if (lower.includes("archive")) return "cat-archives";
        if (lower.includes("image")) return "cat-images";
        if (lower.includes("document")) return "cat-documents";
        if (lower.includes("audio")) return "cat-audio";
        if (lower.includes("temp")) return "cat-temp";
        return "cat-other";
    }

    function renderAnalyzerCategories(categories) {
        const list = $("analyzerCategoriesList");
        if (!categories.length) {
            list.innerHTML = `<div class="empty-muted">No readable files found in this scope.</div>`;
            return;
        }
        list.innerHTML = categories.map((c) => `
            <div class="analyzer-bar-row">
                <div class="analyzer-bar-top">
                    <strong>${escapeHtml(c.name)}</strong>
                    <div class="analyzer-bar-meta">
                        <span>${c.fileCount.toLocaleString()} ${plural(c.fileCount, "file")}</span>
                        <span>${Number(c.percent).toFixed(1)}%</span>
                        <strong>${formatBytes(c.totalBytes)}</strong>
                    </div>
                </div>
                <div class="analyzer-bar-track">
                    <div class="analyzer-bar-fill ${categoryColorClass(c.name)}" style="width:${Math.max(1.2, Math.min(100, c.percent))}%"></div>
                </div>
            </div>
        `).join("");
    }

    function renderAnalyzerFiles(files) {
        const tbody = $("analyzerFilesBody");
        if (!files.length) {
            tbody.innerHTML = `<tr><td colspan="5" class="empty-cell">No files found in this scope.</td></tr>`;
            return;
        }
        tbody.innerHTML = files.map((f) => `
            <tr>
                <td><span class="pill-tag">${escapeHtml(f.category)}</span></td>
                <td><strong>${escapeHtml(f.fileName)}</strong></td>
                <td class="mono-cell" title="${escapeHtml(f.fullPath)}">${escapeHtml(f.fullPath)}</td>
                <td class="num">${f.ageHours}h</td>
                <td class="num"><strong>${formatBytes(f.sizeBytes)}</strong></td>
            </tr>
        `).join("");
    }

    // Duplicate Finder
    async function runDuplicateScan() {
        const scope = $("dupScopeSelect").value || "DOWNLOADS";
        const minSizeBytes = Number($("dupMinSizeSelect").value || 102400);
        const btn = $("runDupScanBtn");
        const banner = $("dupSummaryBanner");
        setButtonBusy(btn, true, "Hashing...");
        banner.classList.add("is-scanning");
        state.selectedDupPaths.clear();
        updateDupActionButtons();
        $("dupGroupsContainer").innerHTML = `<div class="cc-panel empty-muted">Scanning sizes &amp; computing SHA-256 digests safely...</div>`;

        try {
            const report = await api("/api/tools/duplicates/scan", {
                method: "POST",
                body: JSON.stringify({ scope, minSizeBytes })
            });
            state.lastDupReport = report;
            $("dupSummaryTitle").textContent = report.duplicateGroupsCount > 0
                ? `Found ${report.duplicateGroupsCount} duplicate ${plural(report.duplicateGroupsCount, "group")} wasting ${formatBytes(report.wastedBytes)}`
                : `No duplicate files found in ${scope}`;
            $("dupSummarySub").textContent = `Scanned ${report.scannedFiles.toLocaleString()} ${plural(report.scannedFiles, "file")} in ${report.durationMs} ms${report.truncated ? " (scan limit reached)" : ""} • ${report.scannedPath}`;
            $("dupWastedBytes").textContent = formatBytes(report.wastedBytes);
            $("dupGroupsCount").textContent = String(report.duplicateGroupsCount);
            $("dupExtraFiles").textContent = String(report.duplicateFilesCount);

            const badge = $("duplicateCountBadge");
            badge.textContent = String(report.duplicateFilesCount);
            badge.classList.toggle("hidden", report.duplicateFilesCount === 0);
            pulseBadge(badge);

            renderDuplicateGroups();
            updateDupActionButtons();
            showToast(`Duplicate Finder scanned ${report.scannedFiles.toLocaleString()} ${plural(report.scannedFiles, "file")} (${report.duplicateGroupsCount} ${plural(report.duplicateGroupsCount, "group")}).`, "info");
        } catch (err) {
            showToast(err.message, "error");
            $("dupGroupsContainer").innerHTML = `<div class="cc-panel empty-muted">Scan failed: ${escapeHtml(err.message)}</div>`;
        } finally {
            banner.classList.remove("is-scanning");
            setButtonBusy(btn, false, "", "Find Duplicates");
        }
    }

    function renderDuplicateGroups() {
        const container = $("dupGroupsContainer");
        const groups = state.lastDupReport?.groups || [];
        if (!groups.length) {
            container.innerHTML = `<div class="cc-panel empty-muted">No exact duplicates found for the selected folder and minimum size.</div>`;
            return;
        }

        container.innerHTML = groups.map((g, gi) => {
            const shortHash = (g.sha256 || "").slice(0, 12);
            const selectedInGroup = g.files.filter((f) => state.selectedDupPaths.has(f.path)).length;
            return `
                <article class="cc-panel dup-group-card">
                    <div class="dup-group-header">
                        <div class="dup-group-title">
                            <span class="pill-tag partial">${g.files.length} identical copies</span>
                            <span class="dup-group-hash" title="${escapeHtml(g.sha256)}">SHA-256: ${escapeHtml(shortHash)}…</span>
                        </div>
                        <div class="dup-group-stats">
                            <span>Each: <strong>${formatBytes(g.sizeBytes)}</strong></span>
                            <span class="red-text">Wasted: <strong>${formatBytes(g.wastedBytes)}</strong></span>
                        </div>
                    </div>
                    <div class="dup-files-list">
                        ${g.files.map((f, fi) => {
                            const checked = state.selectedDupPaths.has(f.path);
                            const isLastUnchecked = !checked && selectedInGroup >= g.files.length - 1;
                            return `
                                <div class="dup-file-row ${checked ? "checked" : ""}">
                                    <label class="dup-file-check">
                                        <input type="checkbox" class="dup-file-cb" data-group="${gi}" data-path="${escapeHtml(f.path)}" ${checked ? "checked" : ""} ${isLastUnchecked ? "disabled" : ""}>
                                        <div class="dup-file-info">
                                            <strong>${escapeHtml(f.fileName)}</strong>
                                            <span class="dup-file-path" title="${escapeHtml(f.path)}">${escapeHtml(f.path)}</span>
                                        </div>
                                    </label>
                                    <span class="pill-tag dup-keep-badge ${checked ? "warn" : (isLastUnchecked || (fi === 0 && selectedInGroup === 0) ? "ready" : "")}">
                                        ${checked ? "Delete" : (isLastUnchecked ? "Kept Safe" : (fi === 0 ? "Oldest" : "Copy"))}
                                    </span>
                                </div>
                            `;
                        }).join("")}
                    </div>
                </article>
            `;
        }).join("");

        container.querySelectorAll(".dup-file-cb").forEach((cb) => {
            cb.addEventListener("change", () => {
                const path = cb.dataset.path;
                const gi = Number(cb.dataset.group);
                const group = state.lastDupReport.groups[gi];
                if (cb.checked) {
                    const currentSelected = group.files.filter((f) => state.selectedDupPaths.has(f.path)).length;
                    if (currentSelected >= group.files.length - 1) {
                        cb.checked = false;
                        showToast("At least 1 identical copy must remain unchecked in every group.", "info");
                        return;
                    }
                    state.selectedDupPaths.add(path);
                } else {
                    state.selectedDupPaths.delete(path);
                }
                renderDuplicateGroups();
                updateDupActionButtons();
            });
        });
    }

    function autoSelectDuplicateExtras() {
        const groups = state.lastDupReport?.groups || [];
        state.selectedDupPaths.clear();
        groups.forEach((g) => {
            g.files.slice(1).forEach((f) => state.selectedDupPaths.add(f.path));
        });
        renderDuplicateGroups();
        updateDupActionButtons();
        showToast(`Selected ${state.selectedDupPaths.size} extra ${plural(state.selectedDupPaths.size, "copy", "copies")} while keeping the oldest file in each group.`, "info");
    }

    function updateDupActionButtons() {
        const hasGroups = Boolean(state.lastDupReport && state.lastDupReport.groups && state.lastDupReport.groups.length > 0);
        const autoBtn = $("dupAutoSelectBtn");
        const delBtn = $("deleteDupsBtn");
        if (autoBtn) autoBtn.disabled = !hasGroups;
        if (delBtn) {
            delBtn.disabled = state.selectedDupPaths.size === 0;
            delBtn.textContent = `Delete Selected (${state.selectedDupPaths.size})`;
        }
    }

    function confirmDeleteDuplicates() {
        const paths = Array.from(state.selectedDupPaths);
        if (!paths.length) return;
        const scope = state.lastDupReport?.scope || $("dupScopeSelect").value || "DOWNLOADS";

        openModal(
            "Confirm Duplicate File Deletion",
            `<p>PulseClean will permanently delete <strong>${paths.length}</strong> selected duplicate ${plural(paths.length, "file")} inside <strong>${escapeHtml(scope)}</strong>.</p>
             <p>The server re-verifies every SHA-256 hash on disk before deleting and guarantees at least <strong>1 identical copy</strong> stays untouched per group.</p>`,
            [
                { label: "Cancel", cls: "btn-cc-outline", onClick: closeModal },
                {
                    label: "Delete Duplicates",
                    cls: "btn-cc-danger",
                    onClick: async () => {
                        closeModal();
                        await executeDuplicateDelete(scope, paths);
                    }
                }
            ]
        );
    }

    async function executeDuplicateDelete(scope, pathsToDelete) {
        const btn = $("deleteDupsBtn");
        setButtonBusy(btn, true, "Deleting...");
        try {
            const res = await api("/api/tools/duplicates/delete", {
                method: "POST",
                body: JSON.stringify({ scope, pathsToDelete })
            });
            showToast(`${res.message} Reclaimed ${formatBytes(res.reclaimedBytes)}.`, res.deletedCount > 0 ? "success" : "info");
            state.selectedDupPaths.clear();
            await Promise.all([runDuplicateScan(), loadHistory(), loadTelemetry()]);
        } catch (err) {
            showToast(err.message, "error");
        } finally {
            setButtonBusy(btn, false, "", `Delete Selected (${state.selectedDupPaths.size})`);
            updateDupActionButtons();
        }
    }

    // Turbo Boost Modal
    function openTurboBoostModal() {
        const planOptions = state.powerPlans.map((p) =>
            `<option value="${escapeHtml(p.guid)}">${escapeHtml(p.name)}${p.active ? " (Current)" : ""}</option>`
        ).join("");
        const dnsLabel = state.elevated
            ? "Flush DNS resolver cache"
            : "Flush DNS resolver cache (prompts Windows UAC)";
        openModal(
            "One-Click Turbo Boost",
            `<p>Run a coordinated cleanup and performance sweep across your selected temp folders, DNS cache, and idle RAM working sets.</p>
             <label class="toggle-chip"><input type="checkbox" id="tbCleanTemp" checked><span>Clean selected temp &amp; browser caches (&gt;24h)</span></label>
             <label class="toggle-chip"><input type="checkbox" id="tbFlushDns" checked><span>${dnsLabel}</span></label>
             <label class="toggle-chip"><input type="checkbox" id="tbTrimMemory" checked><span>Optimize idle process memory working sets</span></label>
             <div class="control-group">
                 <label for="tbPowerPlan">Power Plan (Optional)</label>
                 <select id="tbPowerPlan" class="select-input">
                     <option value="">Keep current power plan</option>
                     ${planOptions}
                 </select>
             </div>`,
            [
                { label: "Cancel", cls: "btn-cc-outline", onClick: closeModal },
                { label: "Launch Turbo Boost", cls: "btn-cc-green", onClick: executeTurboBoost }
            ]
        );
    }

    async function executeTurboBoost() {
        const flushDnsChecked = $("tbFlushDns").checked;
        const payload = {
            cleanupTargetIds: Array.from(state.selectedTargetIds),
            minAgeHours: Number($("minAgeSelect").value || 24),
            cleanTemp: $("tbCleanTemp").checked,
            flushDns: flushDnsChecked,
            elevateDns: !state.elevated && flushDnsChecked,
            trimMemory: $("tbTrimMemory").checked,
            powerPlanGuid: $("tbPowerPlan").value || null
        };
        closeModal();
        const boostBtn = $("openTurboModalBtn");
        setButtonBusy(boostBtn, true, "Boosting...");
        try {
            const report = await api("/api/performance/boost", {
                method: "POST",
                body: JSON.stringify(payload)
            });
            triggerHealthFlash();
            showToast(report.summary, report.overallSuccess ? "success" : "info");
            await Promise.all([loadTelemetry(), loadHistory(), loadPowerPlans()]);
        } catch (err) {
            showToast(err.message, "error");
        } finally {
            setButtonBusy(boostBtn, false, "", `<span class="btn-label">Turbo Boost</span>`);
        }
    }

    // History & Scheduled Policy
    async function loadHistory() {
        try {
            const overview = await api("/api/history");
            animateNumber("lifetimeBytes", overview.totalReclaimedBytes || 0, 450, (v) => {
                $("lifetimeReclaimed").textContent = formatBytes(v);
            });
            animateNumber("lifetimeFiles", overview.totalFilesDeleted || 0, 450, (v) => {
                $("lifetimeFiles").textContent = String(Math.round(v));
            });
            animateNumber("lifetimeBoosts", overview.totalBoostRuns || 0, 450, (v) => {
                $("lifetimeBoosts").textContent = String(Math.round(v));
            });

            const tbody = $("historyTableBody");
            const entries = overview.entries || [];
            if (!entries.length) {
                tbody.innerHTML = `<tr><td colspan="6" class="empty-cell">No operations logged yet.</td></tr>`;
                return;
            }
            tbody.innerHTML = entries.map((e) => {
                const statusCls = e.status === "SUCCESS" ? "ready" : (e.status === "FAILED" ? "warn" : "partial");
                return `
                    <tr>
                        <td class="mono-cell">${formatTime(e.executedAt)}</td>
                        <td><strong>${escapeHtml(e.operationType)}</strong></td>
                        <td><span class="pill-tag ${statusCls}">${escapeHtml(e.status)}</span></td>
                        <td>${escapeHtml(e.summary)}</td>
                        <td class="num">${formatBytes(e.bytesReclaimed || 0)}</td>
                        <td class="num">${Number(e.memoryFreedMb || 0).toFixed(1)} MB</td>
                    </tr>
                `;
            }).join("");
        } catch (err) {
            console.error("History error:", err);
        }
    }

    async function clearHistoryLog() {
        try {
            await api("/api/history", { method: "DELETE" });
            showToast("Audit history log cleared.", "info");
            loadHistory();
        } catch (err) {
            showToast(err.message, "error");
        }
    }

    async function loadAutomationPolicy() {
        try {
            const policy = await api("/api/automation");
            $("policyEnabled").checked = Boolean(policy.enabled);
            $("policyInterval").value = String(policy.intervalMinutes || 360);
            $("policyMinAge").value = String(policy.minAgeHours || 24);
            $("policyFlushDns").checked = Boolean(policy.flushDnsOnSchedule);
            $("policyLastRun").textContent = policy.lastRunAt ? formatTime(policy.lastRunAt) : "Never";
            $("policyNextRun").textContent = policy.nextRunAt ? formatTime(policy.nextRunAt) : "Disabled";

            const selectedSet = new Set(policy.targetIds || []);
            const box = $("policyTargetsBox");
            box.innerHTML = state.targets.map((t) => `
                <label>
                    <input type="checkbox" class="policy-target-cb" value="${escapeHtml(t.id)}" ${selectedSet.has(t.id) ? "checked" : ""}>
                    <span>${escapeHtml(t.name)}</span>
                </label>
            `).join("");
        } catch (err) {
            console.error("Automation policy load error:", err);
        }
    }

    async function saveAutomationPolicy(e) {
        e.preventDefault();
        const targetIds = Array.from(document.querySelectorAll(".policy-target-cb:checked")).map((cb) => cb.value);
        if (!targetIds.length) {
            showToast("Select at least one target for scheduled cleanup.", "error");
            return;
        }
        try {
            const updated = await api("/api/automation", {
                method: "PUT",
                body: JSON.stringify({
                    enabled: $("policyEnabled").checked,
                    intervalMinutes: Number($("policyInterval").value),
                    minAgeHours: Number($("policyMinAge").value),
                    targetIds,
                    flushDnsOnSchedule: $("policyFlushDns").checked
                })
            });
            $("policyLastRun").textContent = updated.lastRunAt ? formatTime(updated.lastRunAt) : "Never";
            $("policyNextRun").textContent = updated.nextRunAt ? formatTime(updated.nextRunAt) : "Disabled";
            showToast(updated.enabled ? "Scheduled cleanup policy enabled & saved." : "Scheduled cleanup paused & saved.", "success");
        } catch (err) {
            showToast(err.message, "error");
        }
    }

    // Modal & Toast helpers
    function openModal(title, bodyHtml, buttons) {
        if (state.modalCloseTimer) {
            clearTimeout(state.modalCloseTimer);
            state.modalCloseTimer = null;
        }
        $("modalTitle").textContent = title;
        $("modalBody").innerHTML = bodyHtml;
        const footer = $("modalFooter");
        footer.innerHTML = "";
        buttons.forEach((b) => {
            const btn = document.createElement("button");
            btn.type = "button";
            btn.className = `btn ${b.cls}`;
            btn.textContent = b.label;
            btn.addEventListener("click", b.onClick);
            footer.appendChild(btn);
        });
        const backdrop = $("modalBackdrop");
        backdrop.classList.remove("hidden");
        void backdrop.offsetWidth;
        backdrop.classList.add("is-open");
    }

    function closeModal() {
        const backdrop = $("modalBackdrop");
        backdrop.classList.remove("is-open");
        if (state.modalCloseTimer) clearTimeout(state.modalCloseTimer);
        state.modalCloseTimer = setTimeout(() => {
            backdrop.classList.add("hidden");
            state.modalCloseTimer = null;
        }, prefersReducedMotion ? 0 : 180);
    }

    function showToast(message, type = "info") {
        const region = $("toastRegion");
        const toast = document.createElement("div");
        toast.className = `toast ${type}`;
        const glyph = type === "success" ? "✓" : (type === "error" ? "!" : "i");

        const icon = document.createElement("span");
        icon.className = "toast-icon";
        icon.setAttribute("aria-hidden", "true");
        icon.textContent = glyph;

        const text = document.createElement("span");
        text.textContent = message;

        const bar = document.createElement("span");
        bar.className = "toast-progress";
        bar.setAttribute("aria-hidden", "true");

        toast.appendChild(icon);
        toast.appendChild(text);
        toast.appendChild(bar);
        region.appendChild(toast);

        const dismiss = () => {
            if (toast.dataset.dismissing) return;
            toast.dataset.dismissing = "1";
            toast.classList.add("is-leaving");
            setTimeout(() => toast.remove(), prefersReducedMotion ? 0 : 220);
        };

        let timer = setTimeout(dismiss, 5400);
        toast.addEventListener("mouseenter", () => clearTimeout(timer));
        toast.addEventListener("mouseleave", () => {
            timer = setTimeout(dismiss, 2200);
        });
        toast.addEventListener("click", dismiss);
    }

    function plural(count, singular, pluralForm) {
        return Number(count) === 1 ? singular : (pluralForm || `${singular}s`);
    }

    function formatBytes(bytes) {
        const n = Number(bytes || 0);
        if (n < 1024) return `${n} B`;
        const kb = n / 1024;
        if (kb < 1024) return `${kb.toFixed(1)} KB`;
        const mb = kb / 1024;
        if (mb < 1024) return `${mb.toFixed(1)} MB`;
        return `${(mb / 1024).toFixed(2)} GB`;
    }

    function formatTime(iso) {
        if (!iso) return "--";
        return new Date(iso).toLocaleString();
    }

    function escapeHtml(str) {
        return String(str ?? "")
            .replaceAll("&", "&amp;")
            .replaceAll("<", "&lt;")
            .replaceAll(">", "&gt;")
            .replaceAll('"', "&quot;")
            .replaceAll("'", "&#39;");
    }
})();
