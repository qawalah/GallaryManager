/* ---------------------------------------------------------------- the tour

   The sample was there to practise on and nobody said where to begin. This is
   one trip through the main tools in the order real photos need them, each step
   using what the one before it did: Geotag matches by time, so the clock is put
   right first; sorting by place needs locations and town names; a cull needs
   stars; and putting a run back needs a run.

   A card in the corner says why, opens the tool with its boxes filled in, and
   then follows along. The person presses every button themselves, on the real
   tool, because that is the thing being learned. It never applies anything.

   Which step is on, and what is done, is kept in this browser (pm-tour). It
   belongs to one sample library, so it is put away when Setup points elsewhere
   and comes back with it. */

const TOURSTEPS = [
  {key: "clock", icon: "clock", title: S.tourClock, why: S.tourClockWhy, done: S.tourClockDone,
   tool: "retime", fill: t => ({folder: t.camera, mode: "amount", days: t.days})},
  {key: "geotag", icon: "globe", title: S.tourGeotag, why: S.tourGeotagWhy, done: S.tourGeotagDone,
   tool: "geotag", fill: t => ({folder: t.inbox, phone: t.inbox, order: "photos_only"})},
  {key: "towns", icon: "download", title: S.tourTowns, why: S.tourTownsWhy, done: S.tourTownsDone,
   tool: "import-places", fill: t => ({dump: t.towns}), already: t => t.named},
  {key: "place", icon: "folder", title: S.tourPlace, why: S.tourPlaceWhy, done: S.tourPlaceDone,
   tool: "bydate", fill: t => ({folder: t.inbox, into: t.library,
                                shape: "place_year_country_city"})},
  {key: "map", icon: "map", title: S.tourMap, why: S.tourMapWhy, done: S.tourMapDone,
   go: () => goScreen("places"), label: S.tourMapGo, seen: true},
  {key: "rest", icon: "calendar", title: S.tourRest, why: S.tourRestWhy, done: S.tourRestDone,
   tool: "bydate", fill: t => ({folder: t.inbox, into: t.library, shape: "year_month"})},
  {key: "copies", icon: "copy", title: S.tourCopies, why: S.tourCopiesWhy, done: S.tourCopiesDone,
   tool: "duplicates", fill: t => ({folder: t.library})},
  {key: "rate", icon: "star", title: S.tourRate, why: S.tourRateWhy, done: S.tourRateDone,
   go: () => goScreen("photos", {filter: {}, album: "", by: "date", where: ""}),
   label: S.tourRateGo, doing: S.tourRateHow},
  {key: "cull", icon: "layers", title: S.tourCull, why: S.tourCullWhy, done: S.tourCullDone,
   tool: "cull", fill: t => ({folder: t.library, raw_at_or_below: "1", jpeg_at_or_below: "1"})},
  {key: "back", icon: "undo", title: S.tourBack, why: S.tourBackWhy, done: S.tourBackDone,
   tool: "history", runs: "undo", doing: S.tourBackHow},
];

/* {library, at, done: {key: 1}, shut}. `at` is -1 before the first step and one
   past the last at the end. Null is no tour. */
let TOUR = (() => {
  try{ return JSON.parse(localStorage.getItem("pm-tour") || "null"); }catch(e){ return null; }
})();
let TOURPHASE = "";           // where the open tool has got to: open, list, done...
let TOURSAID = "";

function tourKeep(){
  try{
    if (TOUR) localStorage.setItem("pm-tour", JSON.stringify(TOUR));
    else localStorage.removeItem("pm-tour");
  }catch(e){}
}

function tourOn(){ return !!TOUR && !!TREES.library && TOUR.library === TREES.library; }
function tourStep(){ return tourOn() ? TOURSTEPS[TOUR.at] || null : null; }
function tourTool(step){ return step.tool && byName(step.tool); }

/* ------------------------------------------------------------ in and out */

/* Take a tour, from anywhere. Without the sample it is built first, after the
   same question as the button beside it. One that has been practised on may
   have nothing left for the first steps, so a new one is offered. */
async function takeTour(){
  closeDrawer();
  if (tourOn() && TOUR.at >= 0 && TOUR.at < TOURSTEPS.length){
    TOUR.shut = false; tourKeep(); return drawTour();
  }
  let s = null;
  try{ s = (await (await fetch("api/start", {cache: "no-store"})).json()).sample; }catch(e){}
  if (!s){ toast(S.notAnswering, 4000); return; }
  if (!s.shown) return trySample(true);
  if (!s.tour.untouched && await askSure({title: S.tourAgainAsk, body: S.tourAgainWhy,
      yes: S.tourAgainYes, no: S.tourAgainNo}))
    return trySample(true, true);
  tourBegin(0);
}

function tourBegin(at){
  TOUR = {library: TREES.library, at: at, done: {}, shut: false};
  TOURPHASE = "";
  tourKeep();
  drawTour();
}

function tourEnd(){
  TOUR = null;
  tourKeep();
  drawTour();
  toast(S.tourEnded, 4000);
}

function tourShut(){
  TOUR.shut = !TOUR.shut;
  tourKeep();
  drawTour();
  const b = document.getElementById("tourshut");
  if (b) b.focus();
}

function tourTo(at){
  TOUR.at = Math.max(0, Math.min(TOURSTEPS.length, at));
  TOURPHASE = "";
  tourKeep();
  drawTour();
  const next = document.querySelector("#tour .tourgo");
  if (next) next.focus({preventScroll: true});
}

async function tourOpen(){
  const step = tourStep();
  if (!step) return;
  let t = null;
  try{ t = (await (await fetch("api/start", {cache: "no-store"})).json()).sample.tour; }catch(e){}
  if (!t){ toast(S.notAnswering, 4000); return; }
  if (step.already && step.already(t)){
    tourDid(step, S.tourTownsHad);
    return;
  }
  if (step.go) step.go();
  else {
    /* A fresh form. Two steps use Sort into folders, and the first one's result
       drawn again would say the second was done. */
    for (const name of [step.tool, step.runs])
      if (name && !(WATCH && WATCH.task === name)) SEEN[name] = {};
    openFeature(step.tool);
    if (step.fill) tourFill(step.fill(t));
  }
  TOURPHASE = "open";
  if (step.seen) tourDid(step);
  drawTour();
  if (isPhone()) window.scrollTo({top: 0, behavior: "instant"});
}

/* Into the form as if typed, so the tool's own checks and folds follow. The
   folder first: Sort into folders empties the destination when it changes. */
function tourFill(values){
  if (values.folder) fillFolders([values.folder]);
  for (const name in values){
    const el = document.getElementById("o_" + name);
    if (!el || name === "folder") continue;
    el.value = values[name];
    el.dispatchEvent(new Event("input", {bubbles: true}));
    el.dispatchEvent(new Event("change", {bubbles: true}));
  }
}

function tourDid(step, said){
  if (!tourOn() || tourStep() !== step) return;
  TOUR.done[step.key] = 1;
  TOURPHASE = "done";
  TOURSAID = said || "";
  tourKeep();
  drawTour();
}

/* ------------------------------------------------------------- the card */

/* What to do now. The tool says the rest itself. */
function tourNow(step){
  if (TOUR.done[step.key]) return TOURPHASE === "done" && TOURSAID ? TOURSAID : step.done;
  if (!TOURPHASE) return "";
  if (TOURPHASE === "blocked") return S.tourBlocked;
  if (TOURPHASE === "none") return S.tourNothing;
  if (TOURPHASE === "part") return S.tourPart;
  if (TOURPHASE === "list"){
    const go = document.getElementById("doit");
    return say("tourList", {button: go ? go.textContent.trim() : WORDS.apply});
  }
  return step.doing || say("tourForm", {button: WORDS.check});
}

function tourHtml(){
  const n = TOURSTEPS.length, step = tourStep();
  const head = (count, title) => `<div class="tourhead"><span class="note">${esc(count)}</span>
      <button type="button" class="quiet" id="tourshut" onclick="tourShut()"
        aria-expanded="${!TOUR.shut}">${esc(TOUR.shut ? S.tourShow : S.tourHide)}</button>
      <button type="button" class="quiet" onclick="tourEnd()">${esc(S.tourStop)}</button></div>
    <h2>${title}</h2>`;
  if (TOUR.at < 0)
    return head(S.tourName, esc(S.tourHello)) + (TOUR.shut ? "" : `<p>${esc(S.tourHelloWhy)}</p>
      <div class="act"><button type="button" class="tourgo" onclick="tourTo(0)">${esc(S.tourTake)}</button>
        <button type="button" class="ghost" onclick="tourEnd()">${esc(S.tourAlone)}</button></div>`);
  if (!step)
    return head(S.tourName, esc(S.tourOver)) + (TOUR.shut ? "" : `<p>${esc(S.tourOverWhy)}</p>
      <div class="act"><button type="button" class="tourgo" onclick="tourMine()">${esc(S.tourMine)}</button>
        <button type="button" class="ghost" onclick="tourAgain()">${esc(S.tourRepeat)}</button></div>`);
  const done = !!TOUR.done[step.key], now = tourNow(step);
  const t = tourTool(step);
  const open = step.go ? step.label : say("tourOpen", {tool: t ? t.title : step.title});
  const here = TOURPHASE && !done;
  return head(say("tourCount", {n: TOUR.at + 1, of: n}), icon(step.icon) + esc(step.title))
    + `<div class="tourbar" aria-hidden="true"><i style="width:${
        Math.round(100 * (TOUR.at + (done ? 1 : 0)) / n)}%"></i></div>`
    + (TOUR.shut ? "" : `${done ? "" : `<p>${esc(step.why)}</p>`}
      ${now ? `<p class="tournow${done ? " good" : ""}">${done ? icon("check") : ""}<span>${
        esc(now)}</span></p>` : ""}
      <div class="act">${done
        ? `<button type="button" class="tourgo" onclick="tourTo(${TOUR.at + 1})">${esc(
            TOUR.at + 1 < n ? say("tourNext", {step: TOURSTEPS[TOUR.at + 1].title})
                            : S.tourFinish)}</button>`
        : `<button type="button" class="tourgo${here ? " ghost" : ""}" onclick="tourOpen()">${esc(
            here ? S.tourReopen : open)}</button>
           <button type="button" class="quiet" onclick="tourTo(${TOUR.at + 1})">${esc(S.tourSkip)}</button>`}
        ${TOUR.at ? `<button type="button" class="quiet" onclick="tourTo(${TOUR.at - 1})">${esc(S.tourPrev)}</button>` : ""}
      </div>`);
}

let TOURDRAWN = "";
function drawTour(){
  let box = document.getElementById("tour");
  document.body.classList.toggle("touring", tourOn());
  if (!tourOn()){ if (box) box.remove(); TOURDRAWN = ""; return; }
  if (!box){
    box = document.createElement("section");
    box.id = "tour";
    box.setAttribute("aria-label", S.tourName);
    document.body.appendChild(box);
  }
  const html = tourHtml();
  if (html === TOURDRAWN) return;
  /* The card is redrawn from under the button that was pressed. */
  const had = box.contains(document.activeElement);
  TOURDRAWN = html;
  box.innerHTML = html;
  box.classList.toggle("shut", !!TOUR.shut);
  const go = box.querySelector(".tourgo");
  if (had && go) go.focus({preventScroll: true});
  const said = box.querySelector(".tournow") || box.querySelector("h2");
  if (said) announce(said.textContent);
}

/* The sample goes away through its own tool, which says what it deletes. */
function tourMine(){
  tourEnd();
  openFeature("demo");
  tourFill({doing: "remove"});
}

async function tourAgain(){ await trySample(true, true); }

/* -------------------------------------------------------- following along */

function tourHere(){
  const step = tourStep();
  return step && step.tool && CURRENT && SCREEN === "feature"
    && (CURRENT.name === step.tool || CURRENT.name === step.runs) ? step : null;
}

const tourRender = render;
render = function(p){
  const out = tourRender(p);
  const step = tourHere();
  /* History lists its runs with the same call, and that is not the step. */
  if (step && !TOUR.done[step.key] && !(step.runs && CURRENT.name !== step.runs)){
    TOURPHASE = p && (p.blocked || p.error) ? "blocked"
      : document.getElementById("doit") ? "list" : "none";
    drawTour();
  }
  return out;
};

const tourFinish = finish;
finish = function(state){
  const out = tourFinish(state);
  const r = (state && state.result) || {}, name = CURRENT ? CURRENT.name : "";
  const step = tourHere();
  if (step && name === (step.runs || step.tool)){
    if (!state.error && !r.cancelled && !r.failed && r.done) tourDid(step);
    else if (!TOUR.done[step.key]){ TOURPHASE = "part"; drawTour(); }
  }
  /* Built from the tool's own form, or from Get started: the tour is offered. */
  if (name === "demo" && r.done && !TOUR)
    refreshTasks().then(tourOffer);
  return out;
};

function tourOffer(){
  fetch("api/start", {cache: "no-store"}).then(r => r.json()).then(got => {
    if (got.sample.shown && !TOUR) tourBegin(-1);
  }).catch(() => {});
}

/* One star is what the cull after it looks for. */
function tourRated(body){
  const step = tourStep();
  if (step && step.key === "rate" && body && body.do === "stars" && body.value === 1)
    tourDid(step);
}
const tourSend = viewerSend;
viewerSend = async function(body, it, was){
  const got = await tourSend(body, it, was);
  if (got) tourRated(body);
  return got;
};
const tourPicked = eachPicked;
eachPicked = async function(body, saying, these){
  const out = await tourPicked(body, saying, these);
  tourRated(body);
  return out;
};

/* Setup pointed at the sample, or away from it, wherever that was done. */
const tourTasks = refreshTasks;
refreshTasks = async function(){
  const out = await tourTasks();
  drawTour();
  return out;
};
const tourShell = shellStart;
shellStart = async function(){
  const out = await tourShell();
  drawTour();
  return out;
};
