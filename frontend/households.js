/* CarbonWise Web Frontend — Household Management, Home Location Map, Electricity Consumption & Carbon Summary.
 * Connected strictly to the real Spring Boot API (zero fake persistence or fabricated live telemetry).
 */
(function () {
  const U = window.CarbonWiseHouseholdUtils;
  let hhList = [];
  let selectedHouseholdId = null;
  let editingHouseholdId = null;
  let hhMap = null;
  let hhMarker = null;
  let activeSubView = "list"; // list | form | detail

  function getAuthToken() {
    try {
      const raw = localStorage.getItem("carbonwise_user");
      if (raw) {
        const parsed = JSON.parse(raw);
        if (parsed && parsed.token && !String(parsed.token).startsWith("mock-")) {
          return parsed.token;
        }
      }
    } catch (_) {}
    return null;
  }

  function getApiBase() {
    const base = (typeof API_BASE !== "undefined" && API_BASE)
      ? API_BASE
      : "https://carbonwise-application.onrender.com/api";
    return base.replace(/\/$/, "");
  }

  async function apiFetch(path, options = {}) {
    const token = getAuthToken();
    if (!token) {
      const err = new Error("Sign in with a real CarbonWise backend account to manage households and electricity data.");
      err.status = 401;
      throw err;
    }
    const headers = Object.assign(
      { "Content-Type": "application/json", Accept: "application/json", Authorization: `Bearer ${token}` },
      options.headers || {}
    );
    const resp = await fetch(`${getApiBase()}${path}`, Object.assign({}, options, { headers }));
    if (resp.status === 204) return null;
    let body = null;
    try { body = await resp.json(); } catch (_) {}
    if (!resp.ok) {
      const msg = (body && (body.message || body.error)) || `Request failed (HTTP ${resp.status}).`;
      const err = new Error(msg);
      err.status = resp.status;
      throw err;
    }
    return body;
  }

  function esc(val) {
    return String(val == null ? "" : val)
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;");
  }

  window.renderHouseholdsView = async function () {
    const container = document.getElementById("view-households");
    if (!container) return;

    if (!getAuthToken()) {
      container.innerHTML = `
        <div class="view-header">
          <div><h1>Households &amp; Carbon Calculator</h1><p class="subtitle">Location-aware electricity tracking &amp; emissions accounting</p></div>
        </div>
        <div class="card" style="padding:24px;border:1px solid rgba(234,179,8,0.4);">
          <h3 style="margin-bottom:8px;"><i class="fas fa-lock text-yellow"></i> Backend Account Required</h3>
          <p style="opacity:0.8;">Demo/Guest tokens cannot read or persist households. Sign in with a real registered CarbonWise account to create households, pin your home location, log electricity consumption, and calculate emissions.</p>
        </div>`;
      return;
    }

    container.innerHTML = `<div class="card" style="padding:24px;"><i class="fas fa-spinner fa-spin"></i> Loading households...</div>`;
    try {
      hhList = (await apiFetch("/households")) || [];
      if (activeSubView === "detail" && selectedHouseholdId && hhList.some((h) => h.id === selectedHouseholdId)) {
        await renderDetailView(container, selectedHouseholdId);
      } else if (activeSubView === "form") {
        renderFormView(container, hhList.find((h) => h.id === editingHouseholdId) || null);
      } else {
        activeSubView = "list";
        renderListView(container);
      }
    } catch (err) {
      container.innerHTML = `
        <div class="view-header"><div><h1>Households &amp; Carbon Calculator</h1></div></div>
        <div class="card" style="padding:24px;border:1px solid rgba(255,56,56,0.4);">
          <h3 style="color:#ff6b6b;"><i class="fas fa-triangle-exclamation"></i> Unable to Load Households</h3>
          <p style="margin:8px 0 16px;">${esc(err.message)}</p>
          <button class="btn-primary" onclick="renderHouseholdsView()"><i class="fas fa-rotate-right"></i> Retry</button>
        </div>`;
    }
  };

  function renderListView(container) {
    const cards = hhList.length === 0
      ? `<div class="card" style="padding:28px;text-align:center;">
           <p style="opacity:0.75;margin-bottom:14px;">No households added yet. Create your first household to pin its location and start logging electricity usage.</p>
           <button class="btn-primary" onclick="cwOpenHouseholdForm(null)"><i class="fas fa-plus"></i> Create Household</button>
         </div>`
      : `<div style="display:grid;grid-template-columns:repeat(auto-fill,minmax(290px,1fr));gap:16px;">
           ${hhList.map((h) => `
             <div class="card" style="padding:18px;display:flex;flex-direction:column;gap:10px;">
               <div style="display:flex;justify-content:space-between;align-items:start;gap:8px;">
                 <div>
                   <h3 style="margin:0;">${esc(h.name)} ${h.isPrimary ? '<span class="badge clean" style="font-size:10px;">PRIMARY</span>' : ""}</h3>
                   <small style="opacity:0.7;">${esc([h.address, h.city, h.state].filter(Boolean).join(", ") || "No address saved")}</small>
                 </div>
                 <span class="badge ${h.gridRegionSupported ? "clean" : "red"}" style="font-size:10px;">${esc(h.gridRegion)}</span>
               </div>
               <div style="font-size:12px;opacity:0.8;">
                 <div><i class="fas fa-location-dot"></i> ${h.latitude != null ? `${Number(h.latitude).toFixed(4)}, ${Number(h.longitude).toFixed(4)} (${esc(h.locationSource)})` : "No coordinates set"}</div>
                 ${h.meterNumber ? `<div><i class="fas fa-gauge"></i> Meter: ${esc(h.meterNumber)}</div>` : ""}
               </div>
               <div style="display:flex;gap:8px;flex-wrap:wrap;margin-top:auto;">
                 <button class="btn-primary" style="flex:1;" onclick="cwOpenHouseholdDetail('${esc(h.id)}')">Details &amp; Energy</button>
                 <button class="btn-secondary" onclick="cwOpenHouseholdForm('${esc(h.id)}')"><i class="fas fa-pen"></i></button>
                 <button class="btn-secondary" style="color:#ff6b6b;" onclick="cwDeleteHousehold('${esc(h.id)}', '${esc(h.name)}')"><i class="fas fa-trash"></i></button>
               </div>
             </div>`).join("")}
         </div>`;

    container.innerHTML = `
      <div class="view-header">
        <div>
          <h1>Households &amp; Carbon Calculator</h1>
          <p class="subtitle">GPS identifies supported grid regions only — electricity consumption is never inferred from location.</p>
        </div>
        <button class="btn-primary" onclick="cwOpenHouseholdForm(null)"><i class="fas fa-plus"></i> Add Household</button>
      </div>
      ${cards}`;
  }

  window.cwOpenHouseholdForm = function (id) {
    editingHouseholdId = id;
    activeSubView = "form";
    const container = document.getElementById("view-households");
    const existing = hhList.find((h) => h.id === id) || null;
    renderFormView(container, existing);
  };

  window.cwBackToHouseholds = function () {
    activeSubView = "list";
    selectedHouseholdId = null;
    editingHouseholdId = null;
    window.renderHouseholdsView();
  };

  window.cwOpenHouseholdDetail = async function (id) {
    selectedHouseholdId = id;
    activeSubView = "detail";
    const container = document.getElementById("view-households");
    await renderDetailView(container, id);
  };

  function renderFormView(container, hh) {
    const isEdit = !!hh;
    const lat = hh && hh.latitude != null ? hh.latitude : 13.0827;
    const lng = hh && hh.longitude != null ? hh.longitude : 80.2707;
    const region = U.resolveGridRegion(hh ? hh.latitude : null, hh ? hh.longitude : null, (hh && hh.country) || "India");

    container.innerHTML = `
      <div class="view-header">
        <div>
          <h1>${isEdit ? "Edit Household" : "Create Household"}</h1>
          <p class="subtitle">Search or click/drag the pin to save home coordinates and identify the grid region.</p>
        </div>
        <button class="btn-secondary" onclick="cwBackToHouseholds()"><i class="fas fa-arrow-left"></i> Back</button>
      </div>
      <div class="card" style="padding:20px;">
        <div id="hh-form-error" style="display:none;margin-bottom:12px;padding:10px;border-radius:8px;background:rgba(255,56,56,0.12);color:#ff6b6b;"></div>
        <form onsubmit="cwSubmitHousehold(event)">
          <div style="display:grid;grid-template-columns:repeat(auto-fit,minmax(220px,1fr));gap:12px;">
            <div class="form-group"><label>Household Name *</label><input id="hh-name" required value="${esc(hh ? hh.name : "")}" placeholder="e.g. Chennai Family Home"></div>
            <div class="form-group"><label>City</label><input id="hh-city" value="${esc(hh ? hh.city : "")}" placeholder="Chennai"></div>
            <div class="form-group"><label>State</label><input id="hh-state" value="${esc(hh ? hh.state : "")}" placeholder="Tamil Nadu"></div>
            <div class="form-group"><label>Country</label><input id="hh-country" value="${esc(hh ? hh.country : "India")}"></div>
            <div class="form-group"><label>Meter Number (future smart meter)</label><input id="hh-meter" value="${esc(hh ? hh.meterNumber : "")}" placeholder="Optional"></div>
            <div class="form-group"><label>Occupants</label><input id="hh-occupants" type="number" min="1" value="${esc(hh && hh.occupants != null ? hh.occupants : "")}"></div>
            <div class="form-group"><label>Floor Area (m²)</label><input id="hh-area" type="number" step="0.1" min="0.1" value="${esc(hh && hh.areaSqm != null ? hh.areaSqm : "")}"></div>
            <div class="form-group" style="display:flex;align-items:center;gap:8px;padding-top:24px;">
              <input id="hh-primary" type="checkbox" style="width:auto;" ${hh && hh.isPrimary ? "checked" : ""}>
              <label for="hh-primary" style="margin:0;">Set as primary household</label>
            </div>
          </div>

          <hr style="border-color:rgba(255,255,255,0.08);margin:16px 0;">
          <h3 style="margin-bottom:8px;"><i class="fas fa-map-pin text-green"></i> Home Location Picker</h3>
          <div style="display:flex;gap:8px;flex-wrap:wrap;margin-bottom:10px;">
            <input id="hh-address" style="flex:1;min-width:220px;" value="${esc(hh ? hh.address : "")}" placeholder="Search address or landmark (manual fallback allowed)">
            <button type="button" class="btn-secondary" onclick="cwSearchHouseholdAddress()"><i class="fas fa-search"></i> Search</button>
            <button type="button" class="btn-secondary" onclick="cwUseBrowserGps()"><i class="fas fa-crosshairs"></i> Use GPS</button>
          </div>
          <div id="hh-picker-map" style="height:280px;border-radius:12px;overflow:hidden;border:1px solid rgba(255,255,255,0.1);margin-bottom:10px;"></div>
          <div style="display:grid;grid-template-columns:repeat(auto-fit,minmax(160px,1fr));gap:10px;align-items:end;">
            <div class="form-group"><label>Latitude (-90..90)</label><input id="hh-lat" type="number" step="any" value="${hh && hh.latitude != null ? hh.latitude : ""}"></div>
            <div class="form-group"><label>Longitude (-180..180)</label><input id="hh-lng" type="number" step="any" value="${hh && hh.longitude != null ? hh.longitude : ""}"></div>
            <div class="form-group"><label>Location Source</label>
              <select id="hh-loc-source">
                ${["MANUAL", "MAP_PIN", "SEARCH", "GPS"].map((s) => `<option value="${s}" ${hh && hh.locationSource === s ? "selected" : ""}>${s}</option>`).join("")}
              </select>
            </div>
            <div class="form-group"><label>Detected Grid Region</label><div id="hh-region-preview" class="badge clean">${esc(region)}</div></div>
          </div>

          <div style="display:flex;gap:10px;margin-top:18px;">
            <button type="submit" class="btn-primary"><i class="fas fa-save"></i> ${isEdit ? "Save Changes" : "Create Household"}</button>
            <button type="button" class="btn-secondary" onclick="cwBackToHouseholds()">Cancel</button>
          </div>
        </form>
      </div>`;

    setTimeout(() => initPickerMap(lat, lng, !!(hh && hh.latitude != null)), 50);
  }

  function initPickerMap(lat, lng, hasCoords) {
    const el = document.getElementById("hh-picker-map");
    if (!el || typeof L === "undefined") return;
    if (hhMap) { hhMap.remove(); hhMap = null; }
    hhMap = L.map(el).setView([lat, lng], hasCoords ? 14 : 11);
    L.tileLayer("https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png", { attribution: "&copy; OpenStreetMap" }).addTo(hhMap);
    hhMarker = L.marker([lat, lng], { draggable: true }).addTo(hhMap);

    const syncPin = (pLat, pLng, source) => {
      const latEl = document.getElementById("hh-lat");
      const lngEl = document.getElementById("hh-lng");
      const srcEl = document.getElementById("hh-loc-source");
      const regEl = document.getElementById("hh-region-preview");
      if (latEl) latEl.value = pLat.toFixed(6);
      if (lngEl) lngEl.value = pLng.toFixed(6);
      if (srcEl && source) srcEl.value = source;
      if (regEl) regEl.innerText = U.resolveGridRegion(pLat, pLng, (document.getElementById("hh-country") || {}).value);
    };

    hhMarker.on("dragend", () => {
      const p = hhMarker.getLatLng();
      syncPin(p.lat, p.lng, "MAP_PIN");
    });
    hhMap.on("click", (e) => {
      hhMarker.setLatLng(e.latlng);
      syncPin(e.latlng.lat, e.latlng.lng, "MAP_PIN");
    });
  }

  window.cwSearchHouseholdAddress = async function () {
    const q = (document.getElementById("hh-address") || {}).value || "";
    if (!q.trim()) return;
    try {
      const resp = await fetch(`https://nominatim.openstreetmap.org/search?format=json&limit=1&q=${encodeURIComponent(q)}`);
      const results = await resp.json();
      if (Array.isArray(results) && results.length > 0) {
        const lat = Number(results[0].lat);
        const lng = Number(results[0].lon);
        document.getElementById("hh-lat").value = lat.toFixed(6);
        document.getElementById("hh-lng").value = lng.toFixed(6);
        document.getElementById("hh-loc-source").value = "SEARCH";
        document.getElementById("hh-region-preview").innerText = U.resolveGridRegion(lat, lng, (document.getElementById("hh-country") || {}).value);
        if (hhMap && hhMarker) { hhMarker.setLatLng([lat, lng]); hhMap.setView([lat, lng], 14); }
      } else {
        showToast("Address not found — place pin or enter coordinates manually.", "warning");
      }
    } catch (_) {
      showToast("Address search unavailable — use manual pin or coordinates.", "warning");
    }
  };

  window.cwUseBrowserGps = function () {
    if (!navigator.geolocation) {
      showToast("GPS unavailable — select location manually on the map.", "warning");
      return;
    }
    navigator.geolocation.getCurrentPosition(
      (pos) => {
        const lat = pos.coords.latitude;
        const lng = pos.coords.longitude;
        document.getElementById("hh-lat").value = lat.toFixed(6);
        document.getElementById("hh-lng").value = lng.toFixed(6);
        document.getElementById("hh-loc-source").value = "GPS";
        document.getElementById("hh-region-preview").innerText = U.resolveGridRegion(lat, lng, (document.getElementById("hh-country") || {}).value);
        if (hhMap && hhMarker) { hhMarker.setLatLng([lat, lng]); hhMap.setView([lat, lng], 15); }
      },
      () => showToast("GPS permission denied — place marker or enter address manually.", "warning"),
      { timeout: 10000 }
    );
  };

  window.cwSubmitHousehold = async function (event) {
    event.preventDefault();
    const errBox = document.getElementById("hh-form-error");
    const raw = {
      name: document.getElementById("hh-name").value.trim(),
      address: document.getElementById("hh-address").value.trim() || null,
      city: document.getElementById("hh-city").value.trim() || null,
      state: document.getElementById("hh-state").value.trim() || null,
      country: document.getElementById("hh-country").value.trim() || "India",
      meterNumber: document.getElementById("hh-meter").value.trim() || null,
      occupants: document.getElementById("hh-occupants").value,
      areaSqm: document.getElementById("hh-area").value,
      latitude: document.getElementById("hh-lat").value,
      longitude: document.getElementById("hh-lng").value,
      locationSource: document.getElementById("hh-loc-source").value,
      isPrimary: document.getElementById("hh-primary").checked,
    };
    const errors = U.validateHouseholdInput(raw);
    if (errors.length > 0) {
      errBox.style.display = "block";
      errBox.textContent = errors.join(" ");
      return;
    }
    const payload = {
      name: raw.name,
      address: raw.address,
      city: raw.city,
      state: raw.state,
      country: raw.country,
      meterNumber: raw.meterNumber,
      occupants: raw.occupants ? Number(raw.occupants) : null,
      areaSqm: raw.areaSqm ? Number(raw.areaSqm) : null,
      latitude: raw.latitude !== "" ? Number(raw.latitude) : null,
      longitude: raw.longitude !== "" ? Number(raw.longitude) : null,
      locationSource: raw.locationSource,
      isPrimary: raw.isPrimary,
    };
    try {
      errBox.style.display = "none";
      const saved = editingHouseholdId
        ? await apiFetch(`/households/${editingHouseholdId}`, { method: "PUT", body: JSON.stringify(payload) })
        : await apiFetch("/households", { method: "POST", body: JSON.stringify(payload) });
      showToast(editingHouseholdId ? "Household updated" : "Household created", "success");
      selectedHouseholdId = saved.id;
      activeSubView = "detail";
      await window.renderHouseholdsView();
    } catch (err) {
      errBox.style.display = "block";
      errBox.textContent = err.message;
    }
  };

  window.cwDeleteHousehold = async function (id, name) {
    if (!confirm(`Delete household "${name}" and all its electricity readings?`)) return;
    try {
      await apiFetch(`/households/${id}`, { method: "DELETE" });
      showToast("Household deleted", "success");
      activeSubView = "list";
      await window.renderHouseholdsView();
    } catch (err) {
      showToast(err.message, "error");
    }
  };

  async function renderDetailView(container, id) {
    container.innerHTML = `<div class="card" style="padding:24px;"><i class="fas fa-spinner fa-spin"></i> Loading household emissions...</div>`;
    try {
      const [hh, readings, summary] = await Promise.all([
        apiFetch(`/households/${id}`),
        apiFetch(`/households/${id}/electricity`),
        apiFetch(`/households/${id}/emissions`),
      ]);
      const today = new Date().toISOString().slice(0, 10);
      const rowsHtml = readings.length === 0
        ? `<tr><td colspan="6" style="text-align:center;opacity:0.7;padding:16px;">No electricity readings logged yet.</td></tr>`
        : readings.map((r) => {
            const em = r.emission || {};
            const cls = U.classifyBadgeClass(em.classification);
            return `<tr>
              <td>${esc(r.entryType)}</td>
              <td>${esc((r.periodStart || "").replace("T", " "))} → ${esc((r.periodEnd || "").replace("T", " "))}</td>
              <td><strong>${Number(r.consumptionKwh).toFixed(2)} kWh</strong><br><small style="opacity:0.65;">${esc(r.readingSource)}</small></td>
              <td>${em.carbonIntensityGco2ePerKwh != null ? `${em.carbonIntensityGco2ePerKwh} gCO₂e/kWh` : "N/A"}<br><small style="opacity:0.65;">${esc(em.intensitySource || "")}</small></td>
              <td>${em.emissionKgCo2e != null ? `<strong>${Number(em.emissionKgCo2e).toFixed(3)} kgCO₂e</strong>` : "N/A"} <span class="badge ${cls}" style="font-size:10px;">${esc(em.classification || "UNAVAILABLE")}</span></td>
              <td><button class="btn-secondary" style="color:#ff6b6b;" onclick="cwDeleteReading('${esc(hh.id)}','${esc(r.id)}')"><i class="fas fa-trash"></i></button></td>
            </tr>`;
          }).join("");

      container.innerHTML = `
        <div class="view-header">
          <div>
            <h1>${esc(hh.name)} ${hh.isPrimary ? '<span class="badge clean" style="font-size:11px;">PRIMARY</span>' : ""}</h1>
            <p class="subtitle">${esc([hh.address, hh.city, hh.state, hh.country].filter(Boolean).join(", "))} • Grid Region: <strong>${esc(hh.gridRegion)}</strong></p>
          </div>
          <div style="display:flex;gap:8px;">
            <button class="btn-secondary" onclick="cwOpenHouseholdForm('${esc(hh.id)}')"><i class="fas fa-pen"></i> Edit</button>
            <button class="btn-secondary" onclick="cwBackToHouseholds()"><i class="fas fa-arrow-left"></i> Back</button>
          </div>
        </div>

        <div class="card" style="padding:18px;margin-bottom:16px;border-left:4px solid #eab308;">
          <div style="font-size:12px;opacity:0.85;"><strong>Formula:</strong> ${esc(summary.formula || U.FORMULA)}</div>
          <div style="font-size:12px;opacity:0.8;margin-top:4px;"><strong>Disclosure:</strong> ${esc(summary.limitation)}</div>
          <div style="display:grid;grid-template-columns:repeat(auto-fit,minmax(150px,1fr));gap:12px;margin-top:14px;">
            <div class="stat-card"><div><div class="stat-value">${Number(summary.totalConsumptionKwh || 0).toFixed(2)} <small>kWh</small></div><div class="stat-label">Total Consumption</div></div></div>
            <div class="stat-card"><div><div class="stat-value">${Number(summary.totalEmissionKgCo2e || 0).toFixed(3)} <small>kgCO₂e</small></div><div class="stat-label">Total Emissions</div></div></div>
            <div class="stat-card"><div><div class="stat-value">${Number(summary.measuredEmissionKgCo2e || 0).toFixed(3)} <small>kg</small></div><div class="stat-label">Measured</div></div></div>
            <div class="stat-card"><div><div class="stat-value">${Number(summary.estimatedEmissionKgCo2e || 0).toFixed(3)} <small>kg</small></div><div class="stat-label">Estimated</div></div></div>
            <div class="stat-card"><div><div class="stat-value">${Number(summary.predictedEmissionKgCo2e || 0).toFixed(3)} <small>kg</small></div><div class="stat-label">Predicted (Proxy)</div></div></div>
          </div>
        </div>

        <div class="card" style="padding:18px;margin-bottom:16px;">
          <h3 style="margin-bottom:10px;"><i class="fas fa-bolt text-green"></i> Log Electricity Consumption</h3>
          <div id="elec-form-error" style="display:none;margin-bottom:10px;padding:10px;border-radius:8px;background:rgba(255,56,56,0.12);color:#ff6b6b;"></div>
          <form onsubmit="cwSubmitReading(event, '${esc(hh.id)}')">
            <div style="display:grid;grid-template-columns:repeat(auto-fit,minmax(170px,1fr));gap:10px;">
              <div class="form-group"><label>Entry Type</label><select id="el-type"><option value="DAILY">DAILY</option><option value="MONTHLY">MONTHLY</option></select></div>
              <div class="form-group"><label>Source</label><select id="el-source"><option value="MANUAL">MANUAL</option><option value="UTILITY_BILL">UTILITY_BILL</option><option value="SMART_METER">SMART_METER</option></select></div>
              <div class="form-group"><label>Consumption (kWh)</label><input id="el-kwh" type="number" step="0.01" min="0" placeholder="Optional if meters set"></div>
              <div class="form-group"><label>Prev Meter Reading</label><input id="el-prev" type="number" step="0.01" min="0"></div>
              <div class="form-group"><label>Current Meter Reading</label><input id="el-curr" type="number" step="0.01" min="0"></div>
              <div class="form-group"><label>Period Start *</label><input id="el-start" type="datetime-local" required value="${today}T00:00"></div>
              <div class="form-group"><label>Period End *</label><input id="el-end" type="datetime-local" required value="${today}T23:59"></div>
              <div class="form-group"><label>Notes</label><input id="el-notes" placeholder="Optional note"></div>
            </div>
            <button type="submit" class="btn-primary" style="margin-top:10px;"><i class="fas fa-plus"></i> Save Reading</button>
          </form>
        </div>

        <div class="card" style="padding:18px;overflow-x:auto;">
          <h3 style="margin-bottom:10px;"><i class="fas fa-clock-rotate-left"></i> Consumption &amp; Emission History (${readings.length})</h3>
          <table style="width:100%;border-collapse:collapse;font-size:13px;">
            <thead><tr style="text-align:left;opacity:0.7;"><th>Type</th><th>Period</th><th>Consumption</th><th>Intensity</th><th>Emissions</th><th></th></tr></thead>
            <tbody>${rowsHtml}</tbody>
          </table>
        </div>`;
    } catch (err) {
      container.innerHTML = `<div class="card" style="padding:24px;"><p style="color:#ff6b6b;">${esc(err.message)}</p><button class="btn-secondary" onclick="cwBackToHouseholds()">Back</button></div>`;
    }
  }

  window.cwSubmitReading = async function (event, householdId) {
    event.preventDefault();
    const errBox = document.getElementById("elec-form-error");
    const normTs = (val) => (val && val.length === 16 ? `${val}:00` : val);
    const raw = {
      entryType: document.getElementById("el-type").value,
      readingSource: document.getElementById("el-source").value,
      consumptionKwh: document.getElementById("el-kwh").value,
      previousMeterReading: document.getElementById("el-prev").value,
      meterReading: document.getElementById("el-curr").value,
      periodStart: normTs(document.getElementById("el-start").value),
      periodEnd: normTs(document.getElementById("el-end").value),
      notes: document.getElementById("el-notes").value.trim() || null,
    };
    const errors = U.validateElectricityInput(raw);
    if (errors.length > 0) {
      errBox.style.display = "block";
      errBox.textContent = errors.join(" ");
      return;
    }
    const payload = {
      entryType: raw.entryType,
      readingSource: raw.readingSource,
      consumptionKwh: raw.consumptionKwh !== "" ? Number(raw.consumptionKwh) : null,
      previousMeterReading: raw.previousMeterReading !== "" ? Number(raw.previousMeterReading) : null,
      meterReading: raw.meterReading !== "" ? Number(raw.meterReading) : null,
      periodStart: raw.periodStart,
      periodEnd: raw.periodEnd,
      notes: raw.notes,
    };
    try {
      errBox.style.display = "none";
      await apiFetch(`/households/${householdId}/electricity`, { method: "POST", body: JSON.stringify(payload) });
      showToast("Electricity reading saved", "success");
      await renderDetailView(document.getElementById("view-households"), householdId);
    } catch (err) {
      errBox.style.display = "block";
      errBox.textContent = err.message;
    }
  };

  window.cwDeleteReading = async function (householdId, entryId) {
    if (!confirm("Delete this electricity reading?")) return;
    try {
      await apiFetch(`/households/${householdId}/electricity/${entryId}`, { method: "DELETE" });
      showToast("Reading deleted", "success");
      await renderDetailView(document.getElementById("view-households"), householdId);
    } catch (err) {
      showToast(err.message, "error");
    }
  };
})();
