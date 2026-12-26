/* Real-account workspace. Demo mode remains deliberately separate. */
(function () {
  const demoSwitch = window.switchView;
  const demoEnter = window.enterApp;
  const demoLogin = window.loginAsDemo;
  const demoKey = "carbonwise_demo_used_v1";
  let demoUsedThisPage = false;
  function demoConsumed() {
    try { return demoUsedThisPage || localStorage.getItem(demoKey) === "1"; }
    catch (_) { return demoUsedThisPage; }
  }
  function updateDemoAccess() {
    const element = document.getElementById("demo-access");
    if (element) element.hidden = demoConsumed();
  }
  function consumeDemo() {
    demoUsedThisPage = true;
    try { localStorage.setItem(demoKey,"1"); } catch (_) { /* session fallback */ }
    updateDemoAccess();
  }
  window.markCarbonWiseDemoConsumed = consumeDemo;
  window.loginAsDemo = function(role) {
    if (demoConsumed()) { showToast("Your demo has already been used. Sign in or create an account to continue.","info"); return; }
    consumeDemo();
    demoLogin(role);
  };
  document.addEventListener("DOMContentLoaded", updateDemoAccess);
  updateDemoAccess();
  const esc = v => String(v ?? "").replace(/&/g,"&amp;").replace(/</g,"&lt;").replace(/>/g,"&gt;").replace(/"/g,"&quot;").replace(/'/g,"&#39;");
  const fmt = (v, unit = "") => v === null || v === undefined || !Number.isFinite(Number(v)) ? "—" : Number(v).toLocaleString(undefined,{maximumFractionDigits:1}) + (unit ? " " + unit : "");
  const live = () => currentUser && !currentUser.demo;
  const items = [["dashboard","fa-gauge","Overview"],["households","fa-house","Sites & energy"],["providers","fa-bolt","Grid data"],["appliances","fa-microchip","Devices"],["predictions","fa-chart-line","Forecasts"],["reports","fa-file-lines","Reports"],["notifications","fa-bell","Notifications"],["profile","fa-user","Account"]];
  let generation = 0;

  async function api(path, options = {}) {
    const res = await fetch(API_BASE + path, {...options, headers:{"Content-Type":"application/json","Authorization":"Bearer "+currentUser.token,...options.headers}});
    if (res.status === 401) { logout(); throw new Error("Please sign in again."); }
    if (res.status === 404) return null;
    if (!res.ok) throw new Error("Data is currently unavailable.");
    if (res.status === 204 || res.headers.get("content-length") === "0") return null;
    return res.json();
  }

  function nav() {
    const links = items.map(([id,icon,label])=>`<button class="side-link" data-view="${id}" onclick="switchView('${id}')"><i class="fas ${icon}"></i><span>${label}</span></button>`).join("");
    document.getElementById("app-sidebar").innerHTML = '<div class="workspace-label">WORKSPACE</div>' + links;
    document.getElementById("bottom-nav").innerHTML = items.filter(x=>["dashboard","households","providers","profile"].includes(x[0])).map(([id,icon,label])=>`<button data-view="${id}" onclick="switchView('${id}')"><i class="fas ${icon}"></i>${label}</button>`).join("");
  }

  window.enterApp = function() {
    const app = document.getElementById("app");
    app.classList.toggle("real-workspace", Boolean(live()));
    if (!live()) {
      document.querySelector(".eco-points-badge")?.classList.remove("hidden");
      document.getElementById("notif-badge-count")?.classList.remove("hidden");
      document.getElementById("live-status-text").textContent="Demo dashboard";
      demoEnter(); return;
    }
    consumeDemo();
    document.getElementById("auth-screen").classList.add("hidden");
    app.classList.remove("hidden");
    document.getElementById("nav-user-name").textContent=currentUser.name;
    const roleLabel = {USER:"Individual",CONSUMER:"Household",INDUSTRIAL:"Industry",CITY_ADMIN:"Area manager",SYSTEM_ADMIN:"Administrator"}[currentUser.role] || "Account";
    document.getElementById("nav-user-role").textContent=roleLabel;
    document.querySelector(".brand-tag").textContent=roleLabel;
    document.getElementById("live-status-text").textContent="Connected account";
    document.querySelector(".eco-points-badge").classList.add("hidden");
    document.getElementById("notif-badge-count").classList.add("hidden");
    document.getElementById("nav-tabs").innerHTML="";
    nav(); window.switchView("dashboard");
  };

  function shell(title, intro, content) {
    return `<div class="workspace-heading"><div><p class="eyebrow">CARBONWISE / WORKSPACE</p><h1>${esc(title)}</h1><p>${esc(intro)}</p></div><button class="btn-secondary" onclick="switchView('${currentView}')"><i class="fas fa-rotate"></i> Refresh</button></div>${content}`;
  }
  const empty = (title, body, action="") => `<div class="workspace-empty"><div class="empty-symbol"><i class="fas fa-leaf"></i></div><h3>${esc(title)}</h3><p>${esc(body)}</p>${action}</div>`;
  const metric = (label,number,caption) => `<div class="workspace-metric"><span>${esc(label)}</span><strong>${esc(number)}</strong><small>${esc(caption)}</small></div>`;
  const panel=(title,body)=>`<section class="workspace-panel"><h2>${esc(title)}</h2>${body}</section>`;

  async function dashboard(root, still) {
    const account = currentUser.role==="INDUSTRIAL"?"facility":currentUser.role==="CONSUMER"?"household":"personal";
    const title = "Your " + account + " overview";
    root.innerHTML=shell(title,"Track real energy activity, grid conditions and carbon impact.",`<div class="workspace-loading">Loading your account data…</div>`);
    let data;
    try {data=await api("/consumer/dashboard");} catch (_) {if(still()) root.innerHTML=shell(title,"Your account is ready. The data service is not responding.",empty("Unable to load your dashboard","Refresh when the backend is reachable."));return;}
    if(!still())return;
    const d=data||{}, carbon=d.liveCarbon||{};
    const status=carbon.timestamp?"Last recorded: "+carbon.timestamp.replace("T"," ").slice(0,16):"No recorded reading";
    const next= d.bestApplianceTime || d.bestChargingTime;
    root.innerHTML=shell(title,"Welcome, "+currentUser.name.split(" ")[0]+". Here is what your account has recorded.",`
      <div class="workspace-metrics">
        ${metric("Monthly energy",fmt(d.totalElectricityUsed,"kWh"),"From saved monthly report")}
        ${metric("Carbon saved",fmt(d.totalCarbonSaved,"kg CO₂"),"From saved monthly report")}
        ${metric("Grid intensity",fmt(carbon.intensity,"gCO₂/kWh"),status)}
        ${metric("Active devices",fmt(d.activeDevices),"Registered to this account")}
      </div>
      <div class="workspace-grid">
        ${panel("Your next step", empty(next?"Plan a lower-carbon window":"Build your energy baseline",next?"A forecast suggests "+next+". Check forecast source before scheduling.":"Add a site and record electricity use. CarbonWise can calculate impact from your actual readings.",'<button class="btn-primary" onclick="switchView(\'households\')">Open sites & energy</button>'))}
        ${panel("Grid conditions",`<div class="workspace-detail"><p>Renewable share <strong>${esc(fmt(d.renewablePercentage,"%"))}</strong></p><p>Data status <strong>${esc(String(d.dataStatus||"No data").replace(/_/g," ").toLowerCase())}</strong></p><p>Scope <strong>${esc(d.gridScope||"Not supplied")}</strong></p></div><button class="btn-secondary" onclick="switchView('providers')">Explore data sources</button>`)}
      </div>`);
  }

  async function devices(root,still) {
    const title="Devices", intro="Manage the equipment registered to your account.";
    root.innerHTML=shell(title,intro,'<div class="workspace-loading">Loading devices…</div>');
    try {const list=await api("/device")||[];if(!still())return;
      const rows=list.map(d=>`<tr><td>${esc(d.name)}</td><td>${esc(d.type)}</td><td>${esc(fmt(d.powerRating,"kW"))}</td><td>${d.isActive?"Active":"Inactive"}</td></tr>`).join("");
      root.innerHTML=shell(title,intro, panel("Registered equipment", list.length?`<div class="workspace-table"><table><thead><tr><th>Device</th><th>Type</th><th>Power</th><th>Status</th></tr></thead><tbody>${rows}</tbody></table></div>`:empty("No devices yet","Add your equipment below."))+
      panel("Add a device", '<form id="live-device-form" class="workspace-form"><label>Name<input name="name" required maxlength="100"></label><label>Type<select name="type" required><option value="SMART_PLUG">Smart plug</option><option value="EV_CHARGER">EV charger</option><option value="AIR_CONDITIONER">Air conditioner</option><option value="WASHING_MACHINE">Washing machine</option><option value="WATER_HEATER">Water heater</option></select></label><label>Power (kW)<input name="power" type="number" min="0.001" step="any" required></label><button class="btn-primary">Add device</button></form>'));
      document.getElementById("live-device-form").onsubmit=async e=>{e.preventDefault();const f=new FormData(e.target);const b=e.target.querySelector("button");b.disabled=true;try{await api("/device",{method:"POST",body:JSON.stringify({name:f.get("name"),type:f.get("type"),powerRating:Number(f.get("power")),isActive:false})});showToast("Device added.");window.switchView("appliances");}catch(_){showToast("Unable to add device. Check the device type and power.","error");b.disabled=false;}};
    }catch(_){if(still())root.innerHTML=shell(title,intro,empty("Devices unavailable","Refresh to retry."));}
  }

  async function reports(root,still) {
    root.innerHTML=shell("Reports","Review your saved monthly energy and carbon report.",'<div class="workspace-loading">Loading report…</div>');
    try{const r=await api("/reports/monthly");if(!still())return;root.innerHTML=shell("Reports","Review verified records from your account.",r?`<div class="workspace-metrics">${metric("Electricity used",fmt(r.totalElectricityUsed,"kWh"),"Monthly report")}${metric("Carbon used",fmt(r.totalCarbonUsed,"kg CO₂"),"Monthly report")}${metric("Carbon saved",fmt(r.totalCarbonSaved,"kg CO₂"),"Monthly report")}</div>${panel("Reporting period",`<p>${esc(r.startDate||"—")} to ${esc(r.endDate||"—")}</p>`)}`:empty("No monthly report yet","Record electricity use to establish a baseline. Reports appear when generated."));}
    catch(_){if(still())root.innerHTML=shell("Reports","Review verified records.",empty("Report unavailable","Refresh to try again."));}
  }

  async function forecasts(root,still) {
    root.innerHTML=shell("Forecasts","Plan around predicted grid carbon intensity.",'<div class="workspace-loading">Loading forecast…</div>');
    try{const d=await api("/prediction/24h");if(!still())return;const points=d?.dataPoints||[];
      root.innerHTML=shell("Forecasts","Forecasts are estimates, not guaranteed live readings.",d&&points.length?panel("24-hour forecast",`<p class="workspace-source">${esc(d.dataSource||"Source not supplied")} · ${d.isLive?"Live input":"Historical or non-live input"}</p><div class="workspace-table"><table><thead><tr><th>Time</th><th>Predicted intensity</th></tr></thead><tbody>${points.map(p=>`<tr><td>${esc(p.time)}</td><td>${esc(fmt(p.predictedIntensity,"gCO₂/kWh"))}</td></tr>`).join("")}</tbody></table></div>`):empty("No forecast available","The prediction service has not supplied a forecast."));}
    catch(_){if(still())root.innerHTML=shell("Forecasts","Plan around predicted grid conditions.",empty("Forecast service unavailable","No sample predictions are substituted."));}
  }

  async function notifications(root,still){
    root.innerHTML=shell("Notifications","Updates for your account.",'<div class="workspace-loading">Loading notifications…</div>');
    try{const list=await api("/notifications")||[];if(!still())return;root.innerHTML=shell("Notifications","Updates for your account.",list.length?panel("Activity",list.map(n=>`<div class="workspace-note"><strong>${esc(n.title)}</strong><p>${esc(n.message)}</p><small>${esc(n.createdAt||"")}</small></div>`).join("")):empty("You're all caught up","Account notifications will appear here."));}
    catch(_){if(still())root.innerHTML=shell("Notifications","Updates for your account.",empty("Notifications unavailable","Refresh to retry."));}
  }

  window.switchView=function(name){
    generation++;const g=generation;
    if(!live()) {demoSwitch(name);return;}
    if(!items.some(x=>x[0]===name))name="dashboard";
    currentView=name;
    const actualUser=currentUser.id,still=()=>generation===g&&live()&&currentUser.id===actualUser;
    document.querySelectorAll(".app-view").forEach(el=>el.classList.add("hidden"));
    document.querySelectorAll(".side-link,.bottom-nav button").forEach(el=>el.classList.toggle("active",el.dataset.view===name));
    const original=document.getElementById("view-"+name);
    if(["households","providers","profile"].includes(name) && original){
      demoSwitch(name);return;
    }
    let root=document.getElementById("real-workspace-content");
    if(!root){root=document.createElement("section");root.id="real-workspace-content";root.className="app-view";document.querySelector(".main-viewport").append(root);}
    root.classList.remove("hidden");
    ({dashboard,appliances:devices,reports,predictions:forecasts,notifications}[name]||dashboard)(root,still);
    window.scrollTo({top:0});
  };

  const oldOpenProfile=window.openProfileModal;
  window.openProfileModal=function(){if(live())window.switchView("profile");else oldOpenProfile();};
})();
