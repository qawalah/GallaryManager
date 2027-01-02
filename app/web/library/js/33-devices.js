/* ------------------------------------------------------ the devices that sync

   Which phone or tablet keeps which folder of this server, on the Activity
   screen. The answer lives on the server (core/synced.py), so a switch pressed
   here and one pressed on the device are the same switch. The device does the
   copying: what is asked for here waits until it is next on the network, and
   the row says so rather than looking done. */

let DEVICES = null, devicesAt = 0, devicesBusy = false;

const DVROWS = [["previews", "dvPreviews"], ["develop", "dvDevelop"],
                ["developed", "dvDeveloped"], ["marks", "dvMarks"]];
const DVROOMS = [5, 10, 25, 50, 100, 250, 0];

async function askDevices(body){
  if (devicesBusy && !body) return;
  devicesBusy = true;
  devicesAt = Date.now();
  let got = null;
  try{
    got = await (await fetch("api/sync", body ? {method: "POST",
      headers: {"Content-Type": "application/json"}, body: JSON.stringify(body)}
      : {cache: "no-store"})).json();
  }catch(e){ got = {error: S.notAnswering}; }
  devicesBusy = false;
  if (got.devices) DEVICES = got;
  drawDevices(body && got.error ? got.error : "");
}

/* Called each time Activity is drawn, which is every second. Asking is for
   every half minute: the server compares whole folders to answer. */
function keepDevices(){
  if (!document.getElementById("godevices")) return;
  if (Date.now() - devicesAt > 30000) askDevices();
}

function dvState(d, key){
  const how = d.has[key] || {}, state = d.state[key], there = DEVICES.folders.find(f => f.key === key);
  if (key !== "marks" && there && !there.path) return S.dvNoFolder;
  if (state === "off") return S.dvOff;
  if (state === "gone") return S.dvGone;
  if (state === "waiting") return S.dvWaiting;
  const size = how.files ? say("dvHas", {n: how.files}) + (how.bytes ? ", " + bytes(how.bytes) : "") : "";
  if (state === "behind")
    return [how.left ? say("dvLeft", {n: how.left}) : S.dvBehind, size].filter(Boolean).join(" · ");
  return [S.dvSame, key === "marks" ? "" : size].filter(Boolean).join(" · ");
}

function dvRow(d, key, name){
  const on = d.wants[key], label = say("dvSwitch", {what: S[name], device: d.name});
  const room = key === "previews" && on ? `<label class="dvroom">${esc(S.dvRoom)}
      <select onchange="askDevices({do: 'want', id: '${quoted(d.id)}', room: Number(this.value)})">${
      [...new Set(DVROOMS.concat(d.room))].sort((a, b) => (a || 1e9) - (b || 1e9)).map(r =>
        `<option value="${r}"${r === d.room ? " selected" : ""}>${esc(r ? say("dvGb", {n: r}) : S.dvAll)}</option>`).join("")}
      </select></label>` : "";
  return `<div class="dvrow" data-state="${esc(d.state[key])}"><div><b>${esc(S[name])}</b>
      <div class="note">${d.state[key] === "same" ? icon("check") + " " : ""}${esc(dvState(d, key))}</div>${room}</div>
    <label class="switch"><input type="checkbox" aria-label="${esc(label)}" ${on ? "checked" : ""}
      onchange="askDevices({do: 'want', id: '${quoted(d.id)}', wants: {${key}: this.checked}})"><span></span></label></div>`;
}

function dvDevice(d){
  const gone = Math.max(0, Math.round(Date.now() / 1000 - d.seen));
  return `<div class="goline dvice"><div class="gohead">${icon("image")}<b>${esc(d.name)}</b>
      <span class="gopace">${esc(gone < 90 ? S.dvHere : say("dvSeen", {time: dvAgo(gone)}))}</span></div>
    ${d.said ? `<p class="gostate bad">${icon("warn")} ${esc(d.said)}</p>` : ""}
    ${DVROWS.map(r => dvRow(d, r[0], r[1])).join("")}
    <button type="button" class="quiet" onclick="forgetDevice('${quoted(d.id)}')">${esc(S.dvForget)}</button></div>`;
}

function dvAgo(seconds){
  return seconds < 172800 ? ago(seconds) : say("dvDays", {n: Math.floor(seconds / 86400)});
}

function drawDevices(wrong){
  const box = document.getElementById("godevices");
  if (!box || !DEVICES) return;
  /* A list being chosen from is not drawn over. */
  if (box.contains(document.activeElement) && document.activeElement.tagName === "SELECT"
      && !wrong && box.was) document.activeElement.blur();
  const names = {arrivals: S.dvInbox, previews: S.dvPreviews, develop: S.dvDevelop, developed: S.dvDeveloped};
  const held = document.activeElement && box.contains(document.activeElement)
    ? document.activeElement.getAttribute("aria-label") : "";
  goPut(box, `<h3>${esc(S.dvTitle)}</h3><p class="note">${esc(S.dvWhy)}</p>
    ${wrong ? `<p class="gostate bad" role="alert">${icon("warn")} ${esc(wrong)}</p>` : ""}
    ${DEVICES.devices.map(dvDevice).join("") || `<p class="note">${esc(S.dvNone)}</p>`}
    <details class="dvwhere"><summary>${esc(S.dvWhere)}</summary><dl class="gofacts">${
      DEVICES.folders.map(f => `<div><dt>${esc(names[f.key])}</dt><dd>${
        esc(f.path || S.dvNoFolder)}${f.path && !f.there ? " · " + esc(S.dvGone) : ""}</dd></div>`).join("")}</dl>
      <button type="button" class="ghost" onclick="openFeature('setup')">${esc(S.dvSetup)}</button></details>`);
  /* Drawing the row again must not lose the keyboard's place on it. */
  if (held) [...box.querySelectorAll("[aria-label]")].find(e => e.getAttribute("aria-label") === held)?.focus();
}

async function forgetDevice(id){
  const d = DEVICES.devices.find(x => x.id === id);
  if (d && await askSure({title: say("dvForgetAsk", {device: d.name}), body: S.dvForgetWhy, yes: S.dvForget}))
    askDevices({do: "forget", id});
}
