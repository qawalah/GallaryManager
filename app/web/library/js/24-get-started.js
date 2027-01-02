/* ------------------------------------------------------------- get started

   Where a new install opens. Three questions, each wearing how much it
   matters: the library is REQUIRED, a password is recommended, the phone is
   optional. Under them, by name, everything that can wait, so nobody leaves
   wondering which of Setup's forty boxes they missed.

   What it shows comes from api/start (app/start.py), and each button saves
   its own answer there and then: there is no form to finish. */

let START = null;

async function drawStart(){
  const stage = document.getElementById("stage");
  if (!START) stage.innerHTML = reading();
  try{ START = await (await fetch("api/start", {cache: "no-store"})).json(); }
  catch(e){ stage.innerHTML = couldNotReach(""); return; }
  if (SCREEN === "start") paintStart();
}

/* The address a phone can type. The page's own, unless it was opened on this
   very machine, where 127.0.0.1 would send the phone to itself. */
function phoneAddress(){
  if (START.phone.address) return START.phone.address;
  return /^(localhost|127\.|\[::1\])/.test(location.hostname) ? "" : location.origin;
}

function startStep(key, title, need, done, body){
  return `<section class="startstep" id="start-${key}">
    <h3>${esc(title)} <span class="need${need === "Required" && !done ? " must" : ""}">${
      done ? icon("check") + "Done" : need}</span></h3>${body}
    <div class="note bad" id="startbad-${key}" role="alert"></div></section>`;
}

/* In a box that cannot be typed in, not as text: the page shortens the library's
   path wherever it is text, and this is the one place to check it whole. */
function startPath(path){
  return `<input type="text" class="startpath" readonly aria-label="Library" value="${esc(path)}">`;
}

function startLibrary(){
  const s = START;
  if (s.library && !s.there)
    return `${startPath(s.library)}
      <div class="note bad">${esc(S.startGone)}</div>
      <div class="act"><button type="button" onclick="startBrowse()">Choose another folder</button></div>`;
  if (s.library)
    return `${startPath(s.library)}
      <div class="note">${esc(S.startReading)}</div>
      <div class="act"><button type="button" onclick="showEverything()">See your photos</button>
        <button type="button" class="ghost" onclick="startBrowse()">Choose another folder</button>
        ${s.may_choose && !s.sample.shown ? sampleButton() : ""}</div>${
        s.sample.shown ? `<div class="note">${esc(S.sampleShown)}
          <button type="button" class="quiet" onclick="openFeature('demo')">Sample library</button></div>
          <div class="act"><button type="button" class="ghost" onclick="takeTour()">${esc(S.tourTake)}</button></div>
          <div id="samplebar" role="status"></div>`
        : s.may_choose ? sampleLine() : ""}`;
  if (!s.may_choose)
    return `<div class="note">${esc(S.startNotHere)}</div>`;
  return `<div class="note">${esc(S.startLibrary)}</div>
    <div class="act">${s.suggest.map((p, i) =>
      `<button type="button" onclick="startSave('library', {library: START.suggest[${i}]})">Use ${esc(p)}</button>`).join("")}
      <button type="button" class="${s.suggest.length ? "ghost" : ""}"
        onclick="startBrowse()">${icon("folder")} Browse</button>
      ${sampleButton()}</div>${sampleLine()}`;
}

/* The folders beside the library: filled in with a name each, so that the
   inbox, the previews and the way through Lightroom work from the first day.
   An emptied box is a folder this person does not use. */
function startFolders(){
  const all = START.beside, left = all.filter(f => !f.chosen).length;
  return `<div class="note">${esc(all.some(f => f.path) ? S.startFolders : S.startFoldersNone)}</div>
    <form class="startform startfolders" onsubmit="event.preventDefault(); startKeepFolders()">
      ${all.map((f, i) => `<div class="startfolder"><label for="startf-${f.key}">${esc(f.name)}</label>
        <div class="note">${esc(f.what)}</div>
        <div class="startpick"><input type="text" id="startf-${f.key}" value="${esc(f.path)}">
        <button type="button" class="ghost" aria-label="${esc(say("startPick", {name: f.name}))}"
          onclick="startPickFolder(${i})">${icon("folder")}</button></div></div>`).join("")}
      <div class="act"><button type="submit"${left ? "" : ` class="ghost"`}>${
        esc(left ? S.startUseFolders : S.startSaveFolders)}</button></div></form>`;
}

function startPickFolder(i){
  const f = START.beside[i], box = document.getElementById("startf-" + f.key);
  browseTo(at => { box.value = at; }, f.chosen ? f.path : START.browse);
}

function startKeepFolders(){
  const folders = {};
  for (const f of START.beside) folders[f.key] = document.getElementById("startf-" + f.key).value.trim();
  return startSave("folders", {beside: folders});
}

function startPassword(){
  const p = START.password;
  if (p.fixed) return `<div class="note">${esc(S.startFixed)}</div>`;
  if (p.on) return `<div class="note">${esc(S.startLocked)}</div>
    <div class="act"><button type="button" class="ghost" onclick="openFeature('password')">Change it</button></div>`;
  return `<div class="note">${esc(S.startPassword)}</div>
    <form class="startform" onsubmit="event.preventDefault(); startLock()">
      <label for="startword">Password</label>
      <input type="password" id="startword" autocomplete="new-password">
      <label for="startagain">Repeat password</label>
      <input type="password" id="startagain" autocomplete="new-password">
      <div class="act"><button type="submit">Set the password</button></div></form>`;
}

function startPhone(){
  const at = phoneAddress(), p = START.phone;
  return `<ol class="startlist">
      <li>${esc(S.startApp)}</li>
      <li>${p.findable ? esc(say("startFind", {name: p.name})) + " " : ""}${
        esc(at ? say(p.findable ? "startOrType" : "startType", {at}) : S.startNoAddress)}</li>
      ${START.password.on ? `<li>${esc(S.startSame)}</li>` : ""}</ol>
    ${p.firewall ? `<div class="note">${esc(S.startFirewall)}</div>` : ""}
    <form class="startform" onsubmit="event.preventDefault(); startName()">
      <label for="startname">Name shown on the phone</label>
      <input type="text" id="startname" maxlength="60" value="${esc(p.name)}">
      <div class="act"><button type="submit" class="ghost">Save the name</button></div></form>`;
}

function paintStart(){
  const s = START, ready = s.library && s.there;
  document.getElementById("stage").innerHTML = `
    <div class="phead"><div><h2>Get started</h2>
      <div class="sub">${esc(ready ? S.startReady : S.startOnly)}</div></div></div>
    <div class="start">
      ${startStep("library", "Your photos", "Required", ready, startLibrary())}
      ${ready && s.may_choose ? startStep("folders", S.startFoldersName, "Recommended",
        s.beside.every(f => f.chosen), startFolders()) : ""}
      ${startStep("password", "Password", "Recommended", s.password.on, startPassword())}
      ${startStep("phone", "Your phone", "Optional", false, startPhone())}
      <section class="startstep"><h3>Later <span class="need">Optional</span></h3>
        <div class="note">${esc(S.startLater)}</div>
        <ul class="startlater">${s.later.map(l => `<li><button type="button" class="quiet"
          onclick="openFeature('${quoted(l.tool)}')">${esc(l.title)}</button>
          <span class="note">${esc(l.what)}</span></li>`).join("")}</ul></section>
    </div>`;
}

/* One answer saved, and the screen drawn again from what the server says is
   true now. What is typed in the other boxes is put back: saving a name must
   not empty a half-typed password. */
async function startSave(key, body){
  const bad = document.getElementById("startbad-" + key);
  if (bad) bad.textContent = "";
  const step = document.getElementById("start-" + key);
  step.querySelectorAll("button").forEach(b => b.disabled = true);
  let got;
  try{
    got = await (await fetch("api/start", {method: "POST",
      headers: {"Content-Type": "application/json"}, body: JSON.stringify(body)})).json();
  }catch(e){ got = {error: S.notAnswering}; }
  if (got.error){
    step.querySelectorAll("button").forEach(b => b.disabled = false);
    if (bad) bad.textContent = got.error;
    return false;
  }
  START = got;
  if (SCREEN === "start"){
    const typed = {};
    document.querySelectorAll(".start input").forEach(i => {
      if (!step.contains(i)) typed[i.id] = i.value; });
    paintStart();
    for (const id in typed){ const i = document.getElementById(id); if (i) i.value = typed[id]; }
  }
  if (key === "library" || key === "folders"){
    /* The rest of the page learns the library the way it learns any Setup
       change, and the rail starts counting. */
    await refreshTasks();
    await refreshIndex();
    drawRail();
  }
  return true;
}

function startBrowse(){ browseTo(at => startSave("library", {library: at}), START.browse); }

function startName(){
  return startSave("phone", {server_name: document.getElementById("startname").value});
}

/* Setting a password signs every browser out. The answer signs this one back
   in, because the person at it typed the password a second ago. */
function startLock(){
  return startSave("password", {password: document.getElementById("startword").value,
                                again: document.getElementById("startagain").value});
}
