(() => {
    const state = {
        targets: [],
        selectedTargetIds: new Set(),
        lastReport: null,
        processes: [],
        powerPlans: [],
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

        // Bind copy-to-clipboard buttons
        document.querySelectorAll(".copy-cmd-btn").forEach((btn) => {
            btn.addEventListener("click", async () => {
                try {
                    await navigator.clipboard.writeText(btn.dataset.copy || "");
                    showToast("Setup command copied to clipboard.", "success");
                } catch {
                    showToast("Could not access clipboard — copy manually from README.", "info");
                }
            });
        });

        // Detect visitor OS from browser APIs (never reads Render server specs)
        let platformLabel = navigator.platform || "Desktop";
        let archLabel = "64-bit browser";
        const ua = navigator.userAgent || "";
        let osKey = "unknown";

        if (navigator.userAgentData && typeof navigator.userAgentData.getHighEntropyValues === "function") {
            try {
                const hints = await navigator.userAgentData.getHighEntropyValues(["platform", "platformVersion", "architecture", "bitness"]);
                if (hints.platform) {
                    platformLabel = hints.platform + (hints.platformVersion ? ` ${hints.platformVersion}` : "");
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

        // Logical CPU cores
        $("portalCoresVal").textContent = navigator.hardwareConcurrency
            ? `${navigator.hardwareConcurrency} cores`
            : "Unavailable";

        // Approximate RAM (Chromium exposes rounded GB via Device Memory API)
        if (navigator.deviceMemory) {
            $("portalRamVal").textContent = `~${navigator.deviceMemory} GB`;
            $("portalRamSub").textContent = "Browser-capped estimate (Device Memory API)";
        } else {
            $("portalRamVal").textContent = "Hidden by browser";
            $("portalRamSub").textContent = "Firefox/Safari restrict RAM exposure";
        }

        // Display & Network
        $("portalScreenVal").textContent = `${window.screen.width} × ${window.screen.height}`;
        const conn = navigator.connection || navigator.mozConnection || navigator.webkitConnection;
        const netLabel = navigator.onLine
            ? (conn && conn.effectiveType ? `Online (${conn.effectiveType.toUpperCase()})` : "Online")
            : "Offline";
        $("portalNetVal").textContent = netLabel;

        // Battery Status API (supported in Chromium browsers)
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
        positionTabGlider(true);
        initDashboard();
    });

    window.addEventListener("resize", () => {
        if (!document.body.classList.contains("mobile-blocked") && !document.body.classList.contains("portal-active")) {
            positionTabGlider(true);
        }
    });

    document.addEventListener("keydown", (e) => {
        if (e.key === "Escape" && $("modalBackdrop").classList.contains("is-open")) {
            closeModal();
        }
    });

    function bindEvents() {
        document.querySelectorAll(".tab-btn").forEach((btn) => {
            btn.addEventListener("click", () => switchTab(btn.dataset.tab));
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
            if (isTabActive("performance")) loadProcesses();
            if (isTabActive("startup")) loadStartupApps();
            if (isTabActive("history")) {
                loadHistory();
                loadAutomationPolicy();
            }
        });

        $("openTurboModalBtn").addEventListener("click", openTurboBoostModal);
        $("quickTrimRamBtn").addEventListener("click", runTrimMemory);
        $("selectSafeDefaultsBtn").addEventListener("click", selectDefaultTargets);
        $("scanCleanupBtn").addEventListener("click", runCleanupScan);
        $("executeCleanupBtn").addEventListener("click", confirmAndRunCleanup);

        $("flushDnsBtn").addEventListener("click", () => runFlushDns(false));
        $("trimMemoryBtn").addEventListener("click", runTrimMemory);
        $("applyPowerPlanBtn").addEventListener("click", applyPowerPlan);

        $("processSearchInput").addEventListener("input", renderProcessTable);
        $("processSortSelect").addEventListener("change", loadProcesses);
        $("refreshProcessesBtn").addEventListener("click", loadProcesses);
        $("refreshStartupBtn").addEventListener("click", loadStartupApps);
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
        positionTabGlider(true);
        startTelemetryLoop();
    }

    function positionTabGlider(instant = false) {
        const glider = $("tabGlider");
        const activeBtn = document.querySelector(".tab-btn.active");
        if (!glider || !activeBtn) return;

        if (instant) glider.style.transition = "none";
        glider.style.width = `${activeBtn.offsetWidth}px`;
        glider.style.height = `${activeBtn.offsetHeight}px`;
        glider.style.transform = `translate3d(${activeBtn.offsetLeft}px, ${activeBtn.offsetTop}px, 0)`;
        glider.style.opacity = "1";
        if (instant) {
            void glider.offsetWidth;
            glider.style.transition = "";
        }
    }

    function switchTab(tabName) {
        document.querySelectorAll(".tab-btn").forEach((b) => {
            const active = b.dataset.tab === tabName;
            b.classList.toggle("active", active);
            b.setAttribute("aria-selected", String(active));
        });
        positionTabGlider(false);

        document.querySelectorAll(".tab-panel").forEach((panel) => {
            const isTarget = panel.id === `tab-${tabName}`;
            if (isTarget) {
                panel.classList.remove("active");
                void panel.offsetWidth;
                panel.classList.add("active");
            } else {
                panel.classList.remove("active");
            }
        });

        if (tabName === "performance") {
            loadProcesses();
            loadPowerPlans();
        } else if (tabName === "startup") {
            loadStartupApps();
        } else if (tabName === "history") {
            loadHistory();
            loadAutomationPolicy();
        }
    }

    function isTabActive(tabName) {
        const panel = $(`tab-${tabName}`);
        return panel && panel.classList.contains("active");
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

    // Smooth Numeric Count-Up / Tween Helper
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
        const wrap = $("healthRingCircle")?.closest(".ring-wrap");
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

    async function loadTelemetry() {
        try {
            const t = await api("/api/telemetry");
            state.elevated = Boolean(t.elevated);
            $("hostPill").textContent = t.hostName || "Localhost";
            const privPill = $("privilegePill");
            if (state.elevated) {
                privPill.textContent = "Administrator";
                privPill.className = "privilege-pill admin";
                privPill.title = "Running elevated: direct DNS flush and C:\\Windows\\Temp access enabled.";
                $("dnsElevationHint").classList.add("hidden");
            } else {
                privPill.textContent = "Standard Mode";
                privPill.className = "privilege-pill standard";
                privPill.title = "DNS flush prompts Windows UAC; launch via run-as-admin.bat for full system access.";
                const hint = $("dnsElevationHint");
                hint.textContent = "Windows 11 requires Administrator UAC approval to flush the DNS cache.";
                hint.classList.remove("hidden");
            }
            $("osSubtitle").textContent = `${t.osName} (${t.architecture}) • Active Telemetry`;
            $("uptimeValue").textContent = t.uptimeFormatted || "--";
            $("powerPlanBadge").textContent = t.activePowerPlan || "--";
            $("batteryValue").textContent = t.batteryPercent != null
                ? `${t.batteryPercent}% • ${t.batteryStatus}`
                : (t.batteryStatus || "AC Power");

            // Health ring + animated counter
            const score = Math.max(0, Math.min(100, t.healthScore || 0));
            animateNumber("health", score, 650, (v) => {
                $("healthScoreValue").textContent = String(Math.round(v));
            });
            $("healthAdvice").textContent = t.healthAdvice || "";
            const badge = $("healthStatusBadge");
            badge.textContent = t.healthStatus || "--";
            badge.className = "status-badge" + (score < 65 ? " crit" : (score < 85 ? " warn" : ""));

            const circumference = 314.16;
            const ring = $("healthRingCircle");
            ring.style.strokeDashoffset = String(circumference * (1 - score / 100));
            const color = score >= 85 ? "var(--emerald)" : (score >= 65 ? "var(--amber)" : "var(--rose)");
            const glow = score >= 85
                ? "drop-shadow(0 0 7px rgba(16, 185, 129, 0.4))"
                : (score >= 65 ? "drop-shadow(0 0 7px rgba(245, 158, 11, 0.4))" : "drop-shadow(0 0 7px rgba(244, 63, 94, 0.45))");
            ring.style.stroke = color;
            ring.style.filter = glow;

            // CPU
            const cpu = Number(t.cpuLoadPercent || 0);
            animateNumber("cpu", cpu, 500, (v) => {
                $("cpuPercentValue").textContent = `${v.toFixed(1)}%`;
            });
            $("cpuCoresLabel").textContent = `${t.logicalCores} logical cores`;
            $("cpuArchLabel").textContent = t.architecture || "x64";
            setProgress("cpuProgressBar", cpu, "fill-cyan");
            pushSample(state.cpuHistory, cpu);
            renderSparkline("cpuSparkline", state.cpuHistory, "#06b6d4", "cpuGrad");

            // RAM
            const ram = Number(t.ramUsagePercent || 0);
            animateNumber("ram", ram, 500, (v) => {
                $("ramPercentValue").textContent = `${v.toFixed(1)}%`;
            });
            $("ramDetailLabel").textContent = `${formatBytes(t.usedRamBytes)} / ${formatBytes(t.totalRamBytes)} used`;
            setProgress("ramProgressBar", ram, "fill-emerald");
            pushSample(state.ramHistory, ram);
            renderSparkline("ramSparkline", state.ramHistory, "#10b981", "ramGrad");

            // Swap & Disks
            const swapUsed = Math.max(0, (t.totalSwapBytes || 0) - (t.freeSwapBytes || 0));
            $("swapSummaryLabel").textContent = `Pagefile: ${formatBytes(swapUsed)} / ${formatBytes(t.totalSwapBytes || 0)}`;
            renderDisks(t.disks || []);
        } catch (err) {
            console.error("Telemetry error:", err);
        }
    }

    function setProgress(id, pct, baseClass) {
        const el = $(id);
        el.style.width = `${Math.max(0, Math.min(100, pct))}%`;
        let tone = baseClass;
        if (pct >= 88) tone = "fill-rose";
        else if (pct >= 72) tone = "fill-amber";
        el.className = `progress-fill ${tone}`;
    }

    function pushSample(arr, val) {
        arr.push(val);
        if (arr.length > 24) arr.shift();
    }

    function renderSparkline(svgId, values, color, gradId) {
        const svg = $(svgId);
        if (!svg || values.length === 0) return;
        const w = 240, h = 48;
        const step = values.length > 1 ? w / (values.length - 1) : w;
        const coords = values.map((v, i) => ({
            x: i * step,
            y: h - 5 - (Math.max(0, Math.min(100, v)) / 100) * (h - 10)
        }));

        // Build smooth quadratic bezier path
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
                    <stop offset="0%" stop-color="${color}" stop-opacity="0.32"/>
                    <stop offset="100%" stop-color="${color}" stop-opacity="0.01"/>
                </linearGradient>
            </defs>
            <path d="${areaD}" fill="url(#${gradId})"></path>
            <path d="${lineD}" fill="none" stroke="${color}" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"></path>
            <circle class="spark-dot-halo" cx="${last.x.toFixed(1)}" cy="${last.y.toFixed(1)}" r="5" fill="${color}" fill-opacity="0.28"></circle>
            <circle cx="${last.x.toFixed(1)}" cy="${last.y.toFixed(1)}" r="2.6" fill="${color}"></circle>
        `;
    }

    function renderDisks(disks) {
        const container = $("diskListContainer");
        if (!disks.length) {
            container.innerHTML = `<div class="empty-muted">No fixed drives detected.</div>`;
            return;
        }
        container.innerHTML = disks.map((d) => {
            const tone = d.usagePercent >= 88 ? "fill-rose" : (d.usagePercent >= 75 ? "fill-amber" : "fill-cyan");
            return `
                <div>
                    <div class="disk-item-top">
                        <strong>${escapeHtml(d.mount)} ${d.label ? `(${escapeHtml(d.label)})` : ""}</strong>
                        <span>${formatBytes(d.freeBytes)} free / ${formatBytes(d.totalBytes)}</span>
                    </div>
                    <div class="progress-track">
                        <div class="progress-fill ${tone}" style="width:${d.usagePercent}%"></div>
                    </div>
                </div>
            `;
        }).join("");
    }

    // Cleanup Targets & Scan
    async function loadCleanupTargets() {
        try {
            state.targets = await api("/api/cleanup/targets");
            if (state.selectedTargetIds.size === 0) {
                state.targets.forEach((t) => {
                    if (t.selectedByDefault) state.selectedTargetIds.add(t.id);
                });
            }
            renderCleanupTargets(null);
        } catch (err) {
            showToast(err.message, "error");
        }
    }

    function selectDefaultTargets() {
        state.selectedTargetIds.clear();
        state.targets.forEach((t) => {
            if (t.selectedByDefault) state.selectedTargetIds.add(t.id);
        });
        renderCleanupTargets(state.lastReport);
        showToast("Selected recommended safe temp and browser cache targets.", "info");
    }

    function renderCleanupTargets(report) {
        const grid = $("cleanupTargetsGrid");
        const resultMap = new Map();
        if (report && report.targets) {
            report.targets.forEach((r) => resultMap.set(r.targetId, r));
        }

        grid.innerHTML = state.targets.map((t, idx) => {
            const res = resultMap.get(t.id);
            const checked = state.selectedTargetIds.has(t.id);
            const pathLabel = (t.resolvedPaths && t.resolvedPaths.length) ? t.resolvedPaths.join(" | ") : "";
            let statusBadge = `<span class="pill-tag">Not scanned</span>`;
            let sizeInfo = t.requiresConfirmation ? "Requires explicit opt-in" : "Ready to scan";

            if (res) {
                const pillCls = res.status === "READY" || res.status === "EMPTY"
                    ? "ready"
                    : (res.status === "PARTIAL_ACCESS" || res.status === "SPECIAL_SHELL" ? "partial" : "warn");
                statusBadge = `<span class="pill-tag ${pillCls}">${escapeHtml(res.status.replace("_", " "))}</span>`;
                sizeInfo = `${formatBytes(res.reclaimableBytes)} (${res.eligibleFiles} files)`;
            }

            const delay = Math.min(idx * 42, 320);
            return `
                <article class="target-card ${checked ? "selected" : ""}" style="animation-delay:${delay}ms">
                    <div class="target-top">
                        <label class="target-check-label">
                            <input type="checkbox" class="cleanup-target-cb" value="${escapeHtml(t.id)}" ${checked ? "checked" : ""}>
                            <div>
                                <div class="target-cat">${escapeHtml(t.category)}</div>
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
                e.target.closest(".target-card").classList.toggle("selected", e.target.checked);
            });
        });
        positionTabGlider(true);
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
        setButtonBusy(btn, true, "Scanning...");
        banner.classList.add("is-scanning");
        $("cleanupSummaryTitle").textContent = "Scanning temporary files and browser caches...";
        renderSkeletonRows("largestFilesBody", 5, 5);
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
            renderLargestFiles(state.lastReport?.largestFiles || []);
        } finally {
            banner.classList.remove("is-scanning");
            setButtonBusy(btn, false, "", "Scan Junk Files");
        }
    }

    function confirmAndRunCleanup() {
        const targetIds = Array.from(state.selectedTargetIds);
        if (!targetIds.length) {
            showToast("Please select at least one target to clean.", "error");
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
            "Confirm Temp & Cache Cleanup",
            `<p>PulseClean will safely remove eligible files (${minAgeHours === 0 ? "all unlocked ages" : `older than ${minAgeHours}h`}) across <strong>${targetIds.length}</strong> selected target(s).</p>
             ${includesRecycleBin ? `<p style="color: var(--amber);"><strong>Warning:</strong> Windows Recycle Bin is selected and will be permanently emptied.</p>` : ""}
             <p>Locked or in-use files are automatically skipped without disrupting active apps.</p>`,
            [
                { label: "Cancel", cls: "btn-secondary", onClick: closeModal },
                {
                    label: "Clean Now",
                    cls: "btn-danger",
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
            setButtonBusy(btn, false, "", "Clean Selected");
        }
    }

    function applyCleanupReport(report, fromScan) {
        state.lastReport = report;
        $("cleanupSummaryTitle").textContent = report.message;
        $("cleanupSummarySub").textContent = `Completed in ${report.durationMs} ms • Age filter: ${report.minAgeHours}h`;
        const bytesVal = fromScan || report.dryRun ? report.totalReclaimableBytes : report.totalReclaimedBytes;
        const filesVal = fromScan || report.dryRun ? report.totalEligibleFiles : report.totalDeletedFiles;
        $("bannerReclaimable").textContent = formatBytes(bytesVal);
        $("bannerFiles").textContent = String(filesVal);
        $("bannerSkipped").textContent = String(report.totalSkippedFiles);
        $("reclaimableBadge").textContent = formatBytes(bytesVal);
        pulseBadge($("reclaimableBadge"));

        renderCleanupTargets(report);
        renderLargestFiles(report.largestFiles || []);
    }

    function renderLargestFiles(files) {
        const tbody = $("largestFilesBody");
        if (!files.length) {
            tbody.innerHTML = `<tr><td colspan="5" class="empty-cell">No eligible temp files found for the selected filter.</td></tr>`;
            return;
        }
        tbody.innerHTML = files.map((f, idx) => `
            <tr class="row-enter" style="animation-delay:${Math.min(idx * 22, 260)}ms">
                <td><span class="pill-tag">${escapeHtml(f.targetId)}</span></td>
                <td><strong>${escapeHtml(f.fileName)}</strong></td>
                <td class="mono-cell" title="${escapeHtml(f.fullPath)}">${escapeHtml(f.fullPath)}</td>
                <td class="num">${f.ageHours}h</td>
                <td class="num"><strong>${formatBytes(f.sizeBytes)}</strong></td>
            </tr>
        `).join("");
    }

    // Performance Actions & Processes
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
                        { label: "Cancel", cls: "btn-secondary", onClick: closeModal },
                        {
                            label: "Flush with Windows UAC",
                            cls: "btn-primary",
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
        tbody.innerHTML = filtered.map((p, idx) => `
            <tr class="row-enter" style="animation-delay:${Math.min(idx * 14, 240)}ms">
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
                        ? `<button type="button" class="btn btn-danger kill-proc-btn" data-pid="${p.pid}" data-name="${escapeHtml(p.name)}" style="padding:5px 10px;font-size:0.75rem;">End Task</button>`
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
                { label: "Cancel", cls: "btn-secondary", onClick: closeModal },
                {
                    label: "End Process",
                    cls: "btn-danger",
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

    // Startup Analyzer
    async function loadStartupApps() {
        try {
            const apps = await api("/api/performance/startup");
            $("startupCountBadge").textContent = String(apps.length);
            pulseBadge($("startupCountBadge"));
            const tbody = $("startupTableBody");
            if (!apps.length) {
                tbody.innerHTML = `<tr><td colspan="5" class="empty-cell">No startup entries detected.</td></tr>`;
                return;
            }
            tbody.innerHTML = apps.map((a, idx) => {
                const badgeCls = a.impactLevel === "HIGH" ? "warn" : (a.impactLevel === "MEDIUM" ? "partial" : "ready");
                return `
                    <tr class="row-enter" style="animation-delay:${Math.min(idx * 24, 260)}ms">
                        <td><strong>${escapeHtml(a.name)}</strong></td>
                        <td><span class="pill-tag ${badgeCls}">${escapeHtml(a.impactLevel)}</span></td>
                        <td class="mono-cell">${escapeHtml(a.location)}</td>
                        <td class="mono-cell" title="${escapeHtml(a.command)}">${escapeHtml(a.command)}</td>
                        <td>${escapeHtml(a.recommendation)}</td>
                    </tr>
                `;
            }).join("");
            positionTabGlider(true);
        } catch (err) {
            console.error("Startup error:", err);
        }
    }

    // Turbo Boost Modal
    function openTurboBoostModal() {
        const planOptions = state.powerPlans.map((p) =>
            `<option value="${escapeHtml(p.guid)}">${escapeHtml(p.name)}${p.active ? " (Current)" : ""}</option>`
        ).join("");
        const dnsLabel = state.elevated
            ? "Flush Windows DNS resolver cache"
            : "Flush Windows DNS resolver cache (prompts Windows UAC)";
        openModal(
            "One-Click Turbo Boost",
            `<p>Run a coordinated cleanup and performance sweep across your selected temp folders, DNS cache, and idle RAM working sets.</p>
             <label class="toggle-chip"><input type="checkbox" id="tbCleanTemp" checked><span>Clean selected temp &amp; browser caches (>24h)</span></label>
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
                { label: "Cancel", cls: "btn-secondary", onClick: closeModal },
                { label: "Launch Turbo Boost", cls: "btn-turbo", onClick: executeTurboBoost }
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
        boostBtn.classList.add("is-busy");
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
            boostBtn.classList.remove("is-busy");
            setButtonBusy(boostBtn, false, "", `<span class="pulse-dot"></span><span class="btn-label">Turbo Boost</span>`);
        }
    }

    // History & Scheduled Policy
    async function loadHistory() {
        try {
            const overview = await api("/api/history");
            animateNumber("lifetimeBytes", overview.totalReclaimedBytes || 0, 550, (v) => {
                $("lifetimeReclaimed").textContent = formatBytes(v);
            });
            animateNumber("lifetimeFiles", overview.totalFilesDeleted || 0, 550, (v) => {
                $("lifetimeFiles").textContent = String(Math.round(v));
            });
            animateNumber("lifetimeBoosts", overview.totalBoostRuns || 0, 550, (v) => {
                $("lifetimeBoosts").textContent = String(Math.round(v));
            });

            const tbody = $("historyTableBody");
            const entries = overview.entries || [];
            if (!entries.length) {
                tbody.innerHTML = `<tr><td colspan="6" class="empty-cell">No operations logged yet.</td></tr>`;
                return;
            }
            tbody.innerHTML = entries.map((e, idx) => {
                const statusCls = e.status === "SUCCESS" ? "ready" : (e.status === "FAILED" ? "warn" : "partial");
                return `
                    <tr class="row-enter" style="animation-delay:${Math.min(idx * 20, 260)}ms">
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

    // Animated Modal & Toast helpers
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
        }, prefersReducedMotion ? 0 : 240);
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
            setTimeout(() => toast.remove(), prefersReducedMotion ? 0 : 280);
        };

        let timer = setTimeout(dismiss, 5400);
        toast.addEventListener("mouseenter", () => clearTimeout(timer));
        toast.addEventListener("mouseleave", () => {
            timer = setTimeout(dismiss, 2200);
        });
        toast.addEventListener("click", dismiss);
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
