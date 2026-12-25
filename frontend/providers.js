/* CarbonWise External Data Providers SPA view (Grid, Weather, Renewables, Admin Console).
 * Connects directly to real Spring Boot endpoints — never fabricates live telemetry. */
(function () {
  const U = window.CarbonWiseProviderUtils;

  function apiBase() {
    if (typeof window.API_BASE_URL === "string" && window.API_BASE_URL.trim()) {
      return window.API_BASE_URL.replace(/\/+$/, "");
    }
    if (window.location && window.location.origin && window.location.origin.startsWith("http")) {
      return window.location.origin.replace(/\/+$/, "");
    }
    return "";
  }

  function storedUser() {
    try {
      return JSON.parse(localStorage.getItem("carbonwise_user") || "null");
    } catch (_) {
      return null;
    }
  }

  function esc(val) {
    return String(val ?? "")
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;");
  }

  async function safeFetchJson(path, opts = {}) {
    const resp = await fetch(`${apiBase()}${path}`, opts);
    let data = null;
    try {
      data = await resp.json();
    } catch (_) {
      data = null;
    }
    return { ok: resp.ok, status: resp.status, data };
  }

  function toneColor(tone) {
    if (tone === "ok") return "#00F576";
    if (tone === "info") return "#00F0FF";
    if (tone === "warn") return "#EAB308";
    if (tone === "err") return "#FF5A5A";
    return "#94A3B8";
  }

  function badgeHtml(badge) {
    const c = toneColor(badge.tone);
    return `<span class="badge" style="border:1px solid ${c};color:${c};padding:2px 8px;border-radius:10px;font-size:11px;font-weight:700;">${esc(badge.label)}</span>`;
  }

  function adminHeaders() {
    const user = storedUser();
    return {
      "Content-Type": "application/json",
      "Authorization": `Bearer ${user.token}`
    };
  }

  window.renderProvidersView = async function () {
    const container = document.getElementById("view-providers");
    if (!container) return;

    const user = storedUser();
    const isAdmin = U.hasRealAdminToken(user);

    container.innerHTML = `
      <div class="view-header">
        <div>
          <h1>Data Providers &amp; Grid Intelligence</h1>
          <p class="subtitle">Real-world grid carbon intensity, OpenWeatherMap conditions, renewables, and provider health</p>
        </div>
        <button class="btn-secondary" onclick="renderProvidersView()"><i class="fas fa-rotate"></i> Refresh</button>
      </div>
      <div class="card" style="padding:14px;margin-bottom:16px;">
        <div style="display:flex;gap:10px;flex-wrap:wrap;align-items:end;">
          <div class="form-group" style="margin:0;min-width:190px;">
            <label for="pv-region">Region / Zone</label>
            <input id="pv-region" value="IN_NATIONAL_GRID_PROXY" />
          </div>
          <div class="form-group" style="margin:0;width:130px;">
            <label for="pv-lat">Latitude</label>
            <input id="pv-lat" type="number" step="0.0001" value="13.0827" />
          </div>
          <div class="form-group" style="margin:0;width:130px;">
            <label for="pv-lng">Longitude</label>
            <input id="pv-lng" type="number" step="0.0001" value="80.2707" />
          </div>
          <button class="btn-primary" onclick="cwLoadProviderFeeds()">Query Feeds</button>
        </div>
      </div>
      <div id="pv-cards" style="display:grid;grid-template-columns:repeat(auto-fit,minmax(260px,1fr));gap:14px;margin-bottom:18px;">
        <div class="card" style="padding:18px;">Loading real-world feeds...</div>
      </div>
      <div class="card" style="padding:16px;margin-bottom:18px;">
        <h3 style="margin-top:0;">Provider Health &amp; Availability</h3>
        <div id="pv-status-table">Loading provider status...</div>
      </div>
      ${isAdmin ? `
      <div class="card" style="padding:16px;">
        <h3 style="margin-top:0;">Admin Provider Controls (SYSTEM_ADMIN)</h3>
        <p style="font-size:12px;opacity:.75;">Secrets are encrypted server-side (AES-256-GCM when PROVIDER_ENCRYPTION_KEY is set) and are never echoed back or logged.</p>
        <div id="pv-admin-panel"></div>
      </div>` : ""}
    `;

    await window.cwLoadProviderFeeds();
  };

  window.cwLoadProviderFeeds = async function () {
    const region = (document.getElementById("pv-region")?.value || "IN_NATIONAL_GRID_PROXY").trim();
    const lat = (document.getElementById("pv-lat")?.value || "13.0827").trim();
    const lng = (document.getElementById("pv-lng")?.value || "80.2707").trim();
    const cardsEl = document.getElementById("pv-cards");
    const statusEl = document.getElementById("pv-status-table");
    if (!cardsEl || !statusEl) return;

    try {
      const [gridRes, weatherRes, renRes, statusRes] = await Promise.all([
        safeFetchJson(`/api/grid/current?region=${encodeURIComponent(region)}&lat=${encodeURIComponent(lat)}&lng=${encodeURIComponent(lng)}`),
        safeFetchJson(`/api/weather/current?region=${encodeURIComponent(region)}&lat=${encodeURIComponent(lat)}&lng=${encodeURIComponent(lng)}`),
        safeFetchJson(`/api/renewable/current?region=${encodeURIComponent(region)}&lat=${encodeURIComponent(lat)}&lng=${encodeURIComponent(lng)}`),
        safeFetchJson(`/api/providers/status`)
      ]);

      const g = gridRes.data || {};
      const w = weatherRes.data || {};
      const r = renRes.data || {};

      cardsEl.innerHTML = `
        <div class="card" style="padding:16px;">
          <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:8px;">
            <strong>Grid Carbon Intensity</strong>
            ${badgeHtml(U.classifyBadge(g.classification, g.stale))}
          </div>
          <div style="font-size:26px;font-weight:800;">${esc(U.formatMetric(g.intensityGco2ePerKwh, "gCO₂e/kWh", 1))}</div>
          <div style="font-size:12px;opacity:.75;margin-top:6px;">
            Source: ${esc(g.provider || "NONE")} • Region: ${esc(g.region || region)}<br/>
            Updated: ${esc(U.formatUtc(g.observedAt))}
          </div>
          ${g.limitation ? `<p style="font-size:11px;color:#EAB308;margin-top:8px;">${esc(g.limitation)}</p>` : ""}
        </div>

        <div class="card" style="padding:16px;">
          <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:8px;">
            <strong>Weather Intelligence</strong>
            ${badgeHtml(U.classifyBadge(w.classification, w.stale))}
          </div>
          <div style="font-size:26px;font-weight:800;">${esc(U.formatMetric(w.temperatureC, "°C", 1))}</div>
          <div style="font-size:12px;opacity:.75;margin-top:6px;">
            Humidity: ${esc(U.formatMetric(w.humidityPercent, "%", 0))} • Wind: ${esc(U.formatMetric(w.windSpeedMs, "m/s", 1))} • Clouds: ${esc(U.formatMetric(w.cloudCoveragePercent, "%", 0))}<br/>
            Condition: ${esc(w.weatherDescription || w.weatherCondition || "Unavailable")}<br/>
            Source: ${esc(w.provider || "NONE")} • ${esc(U.formatUtc(w.observedAt))}
          </div>
          ${w.limitation ? `<p style="font-size:11px;color:#EAB308;margin-top:8px;">${esc(w.limitation)}</p>` : ""}
        </div>

        <div class="card" style="padding:16px;">
          <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:8px;">
            <strong>Renewable Energy Mix</strong>
            ${badgeHtml(U.classifyBadge(r.classification, r.stale))}
          </div>
          <div style="font-size:26px;font-weight:800;">${esc(U.formatMetric(r.renewablePercent, "%", 1))}</div>
          <div style="font-size:12px;opacity:.75;margin-top:6px;">
            Solar: ${esc(U.formatMetric(r.solarPercent, "%", 1))} • Wind: ${esc(U.formatMetric(r.windPercent, "%", 1))} • Hydro: ${esc(U.formatMetric(r.hydroPercent, "%", 1))}<br/>
            Source: ${esc(r.provider || "NONE")} • ${esc(U.formatUtc(r.observedAt))}
          </div>
          ${r.limitation ? `<p style="font-size:11px;color:#EAB308;margin-top:8px;">${esc(r.limitation)}</p>` : ""}
        </div>
      `;

      const list = Array.isArray(statusRes.data) ? statusRes.data : [];
      if (!list.length) {
        statusEl.innerHTML = `<p style="opacity:.7;">Provider status unavailable (backend offline or empty).</p>`;
      } else {
        statusEl.innerHTML = `
          <div style="overflow-x:auto;">
            <table style="width:100%;border-collapse:collapse;font-size:13px;">
              <thead>
                <tr style="text-align:left;border-bottom:1px solid rgba(255,255,255,.12);">
                  <th style="padding:8px;">Provider</th>
                  <th style="padding:8px;">Category</th>
                  <th style="padding:8px;">Status</th>
                  <th style="padding:8px;">Credentials</th>
                  <th style="padding:8px;">Last Success</th>
                  <th style="padding:8px;">Errors</th>
                </tr>
              </thead>
              <tbody>
                ${list.map((p) => `
                  <tr style="border-bottom:1px solid rgba(255,255,255,.06);">
                    <td style="padding:8px;"><strong>${esc(p.displayName)}</strong><br/><small style="opacity:.6;">${esc(p.providerKey)}${p.preferred ? " • PREFERRED" : ""}</small></td>
                    <td style="padding:8px;">${esc(p.category)}</td>
                    <td style="padding:8px;">${badgeHtml(U.healthBadge(p.status))}</td>
                    <td style="padding:8px;">${p.credentialConfigured ? `Configured (${esc(p.credentialSource)})` : "Missing"}</td>
                    <td style="padding:8px;">${esc(U.formatUtc(p.lastSuccessAt))}</td>
                    <td style="padding:8px;max-width:240px;font-size:11px;opacity:.8;">${esc(p.lastErrorMessage || "—")}</td>
                  </tr>`).join("")}
              </tbody>
            </table>
          </div>
        `;
      }

      const adminEl = document.getElementById("pv-admin-panel");
      if (adminEl && U.hasRealAdminToken(storedUser())) {
        adminEl.innerHTML = list.map((p) => `
          <div style="border:1px solid rgba(255,255,255,.1);border-radius:10px;padding:12px;margin-bottom:10px;display:flex;gap:8px;flex-wrap:wrap;align-items:center;justify-content:space-between;">
            <div>
              <strong>${esc(p.displayName)}</strong> (${esc(p.providerKey)}) — ${p.enabled ? "Enabled" : "Disabled"}${p.preferred ? " • Preferred" : ""}
            </div>
            <div style="display:flex;gap:6px;flex-wrap:wrap;">
              <button class="btn-secondary" onclick="cwAdminToggleProvider('${esc(p.providerKey)}', ${!p.enabled})">${p.enabled ? "Disable" : "Enable"}</button>
              <button class="btn-secondary" onclick="cwAdminPreferProvider('${esc(p.providerKey)}')">Set Preferred</button>
              <button class="btn-primary" onclick="cwAdminSyncProvider('${esc(p.providerKey)}')">Sync Now</button>
            </div>
          </div>
        `).join("");
      }
    } catch (_) {
      cardsEl.innerHTML = `<div class="card" style="padding:18px;color:#FF5A5A;">Backend offline or unreachable. Unable to retrieve real-world provider feeds.</div>`;
      statusEl.innerHTML = `<p style="color:#FF5A5A;">Offline — cannot load provider status.</p>`;
    }
  };

  window.cwAdminToggleProvider = async function (key, enabled) {
    const res = await safeFetchJson(`/api/admin/providers/${encodeURIComponent(key)}`, {
      method: "PUT",
      headers: adminHeaders(),
      body: JSON.stringify({ enabled })
    });
    if (!res.ok) alert(res.data?.message || `Failed (${res.status})`);
    await window.cwLoadProviderFeeds();
  };

  window.cwAdminPreferProvider = async function (key) {
    const res = await safeFetchJson(`/api/admin/providers/${encodeURIComponent(key)}`, {
      method: "PUT",
      headers: adminHeaders(),
      body: JSON.stringify({ preferred: true })
    });
    if (!res.ok) alert(res.data?.message || `Failed (${res.status})`);
    await window.cwLoadProviderFeeds();
  };

  window.cwAdminSyncProvider = async function (key) {
    const region = (document.getElementById("pv-region")?.value || "").trim();
    const res = await safeFetchJson(`/api/admin/providers/${encodeURIComponent(key)}/sync?region=${encodeURIComponent(region)}`, {
      method: "POST",
      headers: adminHeaders()
    });
    if (!res.ok) alert(res.data?.message || `Sync failed (${res.status})`);
    await window.cwLoadProviderFeeds();
  };
})();
