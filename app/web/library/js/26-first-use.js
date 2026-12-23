
/* --------------------------------------------------------- the first hour

   What a person who has never seen the app needs and could not find: a sample
   in one press, photos waiting in the Inbox, what to do after a run, and flows
   ready to add. The December audit's first-time user lost their way at each
   (docs/audit/2026-12-22/newuser-desktop.md). */

/* ------------------------------------------------------ try it on a sample */

function sampleButton(){
  const s = START && START.sample;
  const tour = `<button type="button" class="ghost" onclick="takeTour()">${esc(S.tourTake)}</button> `;
  if (!s || !s.folder) return tour + `<button type="button" class="ghost" onclick="openFeature('demo')"
      >Build a sample library</button>`;
  return tour + `<button type="button" class="ghost" id="trysample" onclick="trySample()"
      >Build a sample library</button>`;
}

function sampleLine(){
  const s = START && START.sample;
  return s && s.folder ? `<div class="note">${esc(say("sampleWhere", {folder: s.folder}))}</div>
    <div class="note">${esc(S.tourWhat)}</div>
    <div id="samplebar" role="status"></div>` : "";
}

/* One press and a yes: a folder of its own, Setup pointed at it, and Photos.
   It is the Sample library tool that runs, so its History and its Remove are
   the ones that were always there. Ends with the tour: on its first step when
   that is what was pressed, and otherwise offered. `afresh` takes the old sample
   away first. */
async function trySample(tour, afresh){
  if (SCREEN !== "start"){ await goScreen("start"); }
  if (!START || afresh){ try{ START = await (await fetch("api/start")).json(); }catch(e){} }
  const s = START && START.sample;
  if (!s || !s.folder || !START.may_choose) return openFeature("demo");
  if (!afresh && !await askSure({title: "Build the sample library?",
      body: say("sampleAsk", {folder: s.folder}), yes: "Build it"})) return;
  const say1 = text => {
    const bar = document.getElementById("samplebar");
    if (bar) bar.innerHTML = `<div class="note">${esc(text)}</div>`;
  };
  document.querySelectorAll("#trysample").forEach(b => b.disabled = true);
  say1(S.sampleBuilding);
  const post = async (where, body) => (await fetch(where, {method: "POST",
    headers: {"Content-Type": "application/json"}, body: JSON.stringify(body)})).json();
  const until = async (id, done) => {
    for (let missed = 0; missed < UNANSWERED;){
      await new Promise(r => setTimeout(r, 400));
      let got;
      try{ got = await (await fetch("api/progress?id=" + encodeURIComponent(id))).json(); }
      catch(e){ missed++; continue; }
      missed = 0;
      if (got.error || done(got)) return got;
      if (got.total) say1(say("sampleDone", {n: got.done, total: got.total}));
    }
    return {error: S.notAnswering};
  };
  /* One run of the Sample library tool. The reason it did not work, or "". */
  const through = async (folder, doing) => {
    try{
      const asked = await post("api/plan", {task: "demo", options:
        {folder: folder, doing: doing, size: "full", point: true}});
      const plan = asked.id ? await until(asked.id, g => g.phase !== "planning") : asked;
      const no = plan.error || plan.blocked || (plan.plan && plan.plan.blocked) || "";
      if (no) return no;
      const go = await post("api/apply", {id: asked.id});
      pollJobs();
      const end = go.error ? go : await until(asked.id, g => g.finished);
      return end.error || (end.result && end.result.failed && !end.result.done
                           ? (end.result.details || [])[0] : "") || "";
    }catch(e){ return S.notAnswering; }
  };
  let folder = s.folder;
  let why = afresh ? await through(folder, "remove") : "";
  if (!why && afresh){
    /* A file of somebody's own left in there means another folder is used. */
    try{ folder = (await (await fetch("api/start", {cache: "no-store"})).json()).sample.folder || folder; }
    catch(e){}
  }
  if (!why) why = await through(folder, "build");
  document.querySelectorAll("#trysample").forEach(b => b.disabled = false);
  if (why) return say1(why);
  START = null;
  await refreshTasks();
  await refreshIndex();
  drawRail();
  if (SCREEN === "start") goScreen("photos", {filter: {}, album: "", by: "date", where: ""});
  if (TREES.library) tourBegin(tour ? 0 : -1);
}

/* ------------------------------------------------- photos waiting in the Inbox

   They are outside the library, so no screen counted them: the plan said 403
   photos, Photos said 316, and nobody said where the rest were. */

async function askWaiting(){
  let got;
  try{ got = await (await fetch("api/waiting")).json(); }catch(e){ return; }
  if (!got || !got.photos) return;
  const said = say("waiting", {n: got.photos, inbox: got.name});
  const box = SCREEN === "home" && document.getElementById("waiting");
  if (box) box.innerHTML = `<div class="card waiting"><b>${esc(said)}</b>
      <div class="note">${esc(S.waitingWhy)}</div>
      <div class="act"><button type="button" onclick="openFeature('bydate')">Sort into folders</button>
        <button type="button" class="ghost" id="seewaiting">Look at them</button></div></div>`;
  const see = document.getElementById("seewaiting");
  if (see) see.onclick = () => openInExplorer(got.folder);
  const chips = SCREEN === "photos" && document.getElementById("quickchips");
  if (chips && !document.getElementById("waitchip"))
    chips.insertAdjacentHTML("beforeend", `<button type="button" class="fchip" id="waitchip"
      title="${esc(S.waitingWhy)}" onclick="openFeature('bydate')">${icon("inbox")}
      ${esc(got.name)} <span class="n">${num(got.photos)}</span></button>`);
}

/* The charts on Home, folded until somebody wants them, and then left open. */
function homeMore(open){
  if (open === undefined){
    try{ return localStorage.getItem("pm-homemore") === "1"; }catch(e){ return false; }
  }
  try{ localStorage.setItem("pm-homemore", open ? "1" : "0"); }catch(e){}
}

/* A narrowed grid says so, with the way out beside it. The Photos entry in the
   menu keeps the last filter, and "Filters 3" was the only hint of it. */
function drawShowing(whole){
  const box = document.getElementById("showline");
  if (!box) return;
  const all = !filterKey() && !ALBUM;
  box.hidden = all || folderBrowsing() || !(whole > TOTAL);
  if (!box.hidden) box.innerHTML = `${esc(say("showingSome", {n: TOTAL, all: whole}))}
    <button type="button" class="fchip" id="showall" onclick="showEverything()">Show everything</button>`;
}

/* ------------------------------------------------------- after a list, or a run */

/* The answer to a button is brought to where the person is looking. */
function seeResult(){
  const out = document.getElementById("out");
  if (!out || !out.firstElementChild) return;
  const at = out.getBoundingClientRect().top;
  if (at > 0 && at < innerHeight * .35) return;
  const calm = matchMedia("(prefers-reduced-motion: reduce)").matches;
  window.scrollBy({top: at - 76, behavior: calm ? "instant" : "smooth"});
}

/* Undo was three screens away, under a clock. It opens Put a run back on this
   very run, which says what it will move before it does. */
function resultActs(r){
  return (r.photos_in ? `<button type="button" id="seephotos">See the photos</button>` : "")
    + (r.moved && r.no ? `<button type="button" class="ghost" id="undothis">${icon("undo")} Put it back</button>` : "");
}

function bindResultActs(r){
  const see = document.getElementById("seephotos");
  if (see) see.onclick = () => {
    /* One folder is a place to stand in. Several are the run's own photos, or
       a sort of three photos showed the whole library. */
    goScreen("photos", r.spread && r.no
      ? {filter: {}, album: "run:" + r.no, by: "date", where: ""}
      : {filter: {}, album: "", by: "folder", where: r.photos_in, deeper: true});
  };
  const undo = document.getElementById("undothis");
  if (undo) undo.onclick = () => rowAct({task: "undo", option: "no", value: r.no});
}

/* A path too long for its box shows its end, which is the part that differs. */
function pathEnds(){
  document.querySelectorAll('#form .withbtn input[type="text"]').forEach(el => {
    el.scrollLeft = el.scrollWidth;
    el.addEventListener("blur", () => { el.scrollLeft = el.scrollWidth; });
  });
}

/* The form opened on the Inbox with the library as destination. Another folder
   chosen is not the Inbox any more, so the destination goes back to blank:
   2022/Spain is sorted where it is, as it always was. */
document.addEventListener("change", e => {
  if (!e.target || e.target.id !== "o_folder" || !CURRENT || CURRENT.name !== "bydate") return;
  const into = document.getElementById("o_into");
  const was = Object.fromEntries(CURRENT.options.map(o => [o.name, o]));
  if (into && was.into && was.into.default && was.into.from !== "recent"
      && into.value === was.into.default && e.target.value !== was.folder.default)
    into.value = "";
});

/* ---------------------------------------------------------- flows ready to add */

function recipeCard(){
  const ready = FLOWMETA.recipes || [];
  if (!ready.length) return "";
  return `<div class="card" id="recipes"><b>Start from a ready-made flow</b>
    <div class="note">${esc(S.recipesNote)}</div>
    ${ready.map((r, i) => `<div class="recipe"><div><b>${esc(r.name)}</b>
      <div class="note">${esc(r.line)}${r.missing.length
        ? " " + esc(say("recipeNeeds", {trees: r.missing.join(", ")})) : ""}</div></div>
      ${r.missing.length
        ? `<button type="button" class="ghost" onclick="openFeature('setup')">Open Setup</button>`
        : `<button type="button" class="ghost" onclick="addRecipe(${i})">Add</button>`}</div>`).join("")}</div>`;
}

function addRecipe(i){
  const r = FLOWMETA.recipes[i];
  FLOWS.push({id: "", name: r.name, on: false, every: r.every, deep: true,
              fired_by: "app", steps: [], command: "", trouble: []});
  const at = FLOWS.length - 1;
  for (const s of r.steps){
    const cat = FLOWCAT.find(c => c.name === s.task);
    if (!cat) continue;
    FLOWS[at].steps.push(newStep(cat, s));
  }
  drawFlows();
  flowSaid(S.recipeAdded);
  const box = document.getElementById("fon" + at);
  if (box){ box.scrollIntoView({block: "center"}); box.focus({preventScroll: true}); }
}

/* A folder for a step, from the same picker as every other folder. A box that
   takes several gets the new one on a line of its own. */
function browseOpt(i, j, name){
  const s = FLOWS[i].steps[j];
  const o = ((FLOWCAT.find(c => c.name === s.task) || {}).options || [])
    .find(x => x.name === name) || {};
  const now = String((s.opts || {})[name] || "");
  browseTo(at => {
    const many = (o.many || o.kind === "folders") && now;
    setOpt(i, j, name, many && now.split("\n").indexOf(at) < 0 ? now + "\n" + at : at);
    drawFlows();
  }, now.split("\n")[0]);
}

/* ---------------------------------------------------------------- the viewer */

/* The bar's own three buttons, pressed from the menu a phone has them in. */
function vmoreDo(id){
  viewerMenu("");
  const b = document.getElementById(id);
  if (b) b.click();
}

function viewerDay(path){
  const el = document.getElementById("vday");
  if (!el) return;
  const one = SHOTS.concat(HOMESHOTS).find(s => s.path === path) || {};
  const day = new Date(String(one.taken || "").slice(0, 10) + "T12:00:00");
  el.textContent = isNaN(day) ? "" : day.toLocaleDateString(undefined,
    {day: "numeric", month: "short", year: "numeric"});
}
