
/* ------------------------------------------------------------------ going back

   Six screens, forty-eight features and no way back. You press a folder on the
   board, which opens the grid; from a photograph you open Tag photos; and the
   way back to where you were is to work out where you were.

   So: a trail. Every move writes down the place being LEFT - which screen, with
   which filters and which album, or which feature - and Back returns to it and
   forgets it. Each step of the trail is also one entry in the browser's
   history, and the two move together: the arrow on the page asks the browser
   to go back, and the browser's going back is what takes the step. One source
   of truth, so ten presses of the page's arrow do not leave ten entries
   behind for the browser's own Back to do nothing with. */

const TRAIL = [];           // where Back goes, newest last
const AHEAD = [];           // and where Forward goes, after Back
const TRAILMAX = 200;
let TRAILAT = 0;            // which of this app's history entries we stand on
let SPARE = false;          // is an extra entry above it, for a photo or a picker
let GOINGBACK = false;      // true while Back is moving, so it records nothing
let TRAILON = false;        // the app starting up is not somewhere you have been
let OPENING = false;        // one move, even though it is two calls

/* The browser puts back an older entry's scroll as it goes, over whatever is
   drawn by then. Each spot carries its own instead. */
try{ history.scrollRestoration = "manual"; }catch(e){}

function hereNow(){
  const y = window.scrollY || 0;
  if (SCREEN === "feature")
    return {kind: "feature", name: (typeof CURRENT === "object" && CURRENT
                                    ? CURRENT.name : ""), fam: TOOLFAM, y: y};
  return {kind: "screen", name: SCREEN, album: ALBUM, fam: TOOLFAM, y: y,
          filter: Object.assign({}, FILTER), by: VIEWBY, where: WHERE,
          deeper: DEEPER, at: SCREEN === "photos" ? gridSpot() : null};
}

function sameSpot(a, b){
  const place = s => JSON.stringify(Object.assign({}, s, {at: null, y: null}));
  try{ return place(a) === place(b); }
  catch(e){ return false; }
}

/* A new entry of the browser's, or the spare one a closed photo left. */
function pushEntry(state){
  try{
    if (SPARE) history.replaceState(state, "");
    else history.pushState(state, "");
  }catch(e){}
  SPARE = false;
}

function trailPush(spot){
  if (!TRAILON || GOINGBACK || !spot || !spot.name) return;
  if (sameSpot(TRAIL[TRAIL.length - 1], spot)) return;
  TRAIL.push(spot);
  if (TRAIL.length > TRAILMAX) TRAIL.shift();
  AHEAD.length = 0;
  /* The browser's own Back lands here too. One entry per move, with no change
     to the address, so a feature's #name link still means what it meant. */
  pushEntry({pmback: ++TRAILAT});
  drawBack();
}

/* A photo or the folder picker has opened over the screen. It gets an entry of
   its own, so the browser's Back (and a phone's) closes it and nothing else.
   Closed any other way the entry stays, and the next move takes its place:
   history.back() would arrive after whatever the press did next. */
function overOpen(){
  if (SPARE || !shellOn()) return;
  try{ history.pushState({pmback: TRAILAT, over: 1}, ""); SPARE = true; }catch(e){}
}

function drawBack(){
  const b = document.getElementById("back");
  if (!b) return;
  b.innerHTML = icon("back");
  b.onclick = goBack;
  b.hidden = !TRAIL.length;
  const last = TRAIL[TRAIL.length - 1];
  b.title = last
    ? `Back to ${last.kind === "feature" ? (featureTitle(last.name) || "what you had open")
                                         : screenTitle(last.name)} (Alt and left arrow)`
    : "Back";
}

function screenTitle(name){
  const said = {home: "Home", photos: "Photos", places: "Places",
                albums: "Albums", people: "People", tools: "Tools",
                settings: "Settings", activity: S.goActivity, start: "Get started"};
  return said[name] || name;
}

function featureTitle(name){
  const t = typeof byName === "function" ? byName(name) : null;
  return t ? t.title : "";
}

function goBack(){
  /* The viewer is a place too: Back closes it rather than leaving the screen
     out from under it. */
  if (document.getElementById("viewer")){ viewerClose(); return; }
  if (!TRAIL.length) return;
  /* The browser takes the step, and its popstate does the moving - so the
     trail and the history cannot drift apart. Only when the entry on top is
     not one of ours (the browser refused pushState) is the step taken here. */
  if (history.state && history.state.pmback){
    try{ history.back(); return; }catch(e){}
  }
  stepBack();
}

function stepBack(){ stepTo(TRAIL, AHEAD); }

/* One step, taken from one list and remembered in the other. */
function stepTo(from, other){
  const spot = from.pop();
  if (!spot){ drawBack(); return; }
  TRAILAT = Math.max(0, TRAILAT - 1);
  other.push(hereNow());
  drawBack();
  arriveAt(spot);
}

function arriveAt(spot){
  GOINGBACK = true;
  try{
    if (spot.kind === "feature" && spot.name) show(spot.name);
    else {
      LANDAT = spot.at || null;
      goScreen(spot.name, {filter: spot.filter || {}, album: spot.album || "",
                           fam: spot.fam || "", by: spot.by, where: spot.where,
                           deeper: spot.deeper});
    }
  } finally {
    GOINGBACK = false;
  }
  if (spot.name !== "photos") scrollWhenThere(spot.y || 0);
}

/* Down to where you were, once the screen is long enough to go there. Given up
   the moment you scroll yourself. */
function scrollWhenThere(y){
  window.scrollTo({top: y, behavior: "instant"});
  if (!y) return;
  let left = 20;
  const stop = () => { left = 0; };
  addEventListener("wheel", stop, {once: true, passive: true});
  addEventListener("touchstart", stop, {once: true, passive: true});
  const again = () => {
    if (left-- <= 0 || Math.abs(window.scrollY - y) < 2) return;
    window.scrollTo({top: y, behavior: "instant"});
    setTimeout(again, 80);
  };
  setTimeout(again, 80);
}

/* ---- the same places after a reload, for as long as the tab is open */

function trailKeep(){
  if (!shellOn()) return;
  const slim = s => s && s.at ? Object.assign({}, s,
    {at: Object.assign({}, s.at, {picked: null})}) : s;
  try{
    sessionStorage.setItem("pm-trail", JSON.stringify({at: TRAILAT,
      trail: TRAIL.map(slim), ahead: AHEAD.map(slim), here: slim(hereNow())}));
  }catch(e){}
}
addEventListener("pagehide", trailKeep);

/* What this tab was showing, or null: only when the browser is standing on the
   entry it was left at, and not for a page opened afresh. */
function trailRestore(){
  let kept = null;
  try{
    /* Reload page asks for a new address, which the browser calls a visit. */
    if (sessionStorage.getItem("pm-reload")){
      sessionStorage.removeItem("pm-reload");
      kept = JSON.parse(sessionStorage.getItem("pm-trail") || "null");
      if (kept) history.replaceState({pmback: kept.at}, "");
    }
    const nav = performance.getEntriesByType("navigation")[0];
    if (!kept && (!nav || nav.type === "navigate")) return null;
    kept = JSON.parse(sessionStorage.getItem("pm-trail") || "null");
  }catch(e){ return null; }
  const state = history.state || {};
  if (!kept || !kept.here || (state.pmback || 0) !== kept.at) return null;
  TRAIL.push(...(kept.trail || []));
  AHEAD.push(...(kept.ahead || []));
  TRAILAT = kept.at;
  SPARE = !!state.over;
  drawBack();
  return kept.here;
}

/* Every way into a new place goes through one of these two, so this is the
   whole of it: record where we were, then move. */
const featureOpen = openFeature;
openFeature = function(name, opts){
  OPENING = true;
  try{ return featureOpen(name, opts); }
  finally{ OPENING = false; }
};

const screenGo = goScreen;
goScreen = function(name, how){
  /* Pressing the screen you are on is not going anywhere. */
  if (name !== SCREEN || Object.keys(how || {}).length) trailPush(hereNow());
  const out = screenGo(name, how);
  drawBack();
  return out;
};

const shellShow = show;
show = function(name){
  /* `openFeature` is two calls - move to the feature screen, then draw the
     feature - and it has already recorded where you were. A push from here as
     well would record the half-finished state in between: on the feature
     screen, with the PREVIOUS feature still current. That is a place nobody
     was ever in, and it was the place Back went to. */
  /* Opening a feature straight from a library screen - the header's History,
     a job row, the guide's "Open it" - is a move too, and Back has to return
     to the screen it was opened from. */
  if (!OPENING && (SCREEN !== "feature" || !CURRENT || CURRENT.name !== name))
    trailPush(hereNow());
  const out = shellShow(name);
  drawBack();
  return out;
};

/* Changing what the grid shows is a move as well: three folders deep, or two
   filters in, Back used to leave Photos altogether. */
function asMove(fn){
  return function(...args){
    const was = hereNow();
    const out = fn.apply(this, args);
    if (!sameSpot(was, hereNow())) trailPush(was);
    return out;
  };
}
goFolder = asMove(goFolder);
goDeeper = asMove(goDeeper);
quickPick = asMove(quickPick);
applyFilters = asMove(applyFilters);
clearFilters = asMove(clearFilters);
dropAsk = asMove(dropAsk);
viewBy = asMove(viewBy);

/* The browser's own Back and Forward, and the page's arrow through them. Nothing
   else adds history entries - a feature writes its name into the address without
   adding one - so one entry here is one step of the trail, and its number says
   which way the browser went. */
addEventListener("popstate", e => {
  if (!shellOn()) return;
  const state = e.state || {};
  /* A link to a place on this page, not a step of ours. */
  if (state.pmback === undefined && location.hash && TRAILAT) return;
  const to = state.pmback || 0;
  if (ASKING){
    ASKING();
    if (to === TRAILAT && !state.over){
      SPARE = false;
      if (document.getElementById("viewer") || document.getElementById("veil"))
        overOpen();                    // the photo under the question stays
      return;
    }
  }
  if (to === TRAILAT){
    if (state.over){ SPARE = true; return; }     // Forward, onto a closed photo
    if (!SPARE) return;
    SPARE = false;
    if (document.getElementById("viewer")){ viewerClose(); return; }
    if (document.getElementById("veil")){ closePick(); return; }
    history.back();                    // it was closed already: this press is for
    return;                            // the screen under it
  }
  SPARE = !!state.over;
  if (document.getElementById("viewer")) viewerClose();
  closePick();
  const back = to < TRAILAT;
  let steps = Math.abs(TRAILAT - to);
  TRAILAT = to;
  const from = back ? TRAIL : AHEAD, other = back ? AHEAD : TRAIL;
  if (!from.length) return;
  /* Several at once (a long press on Back): only the last one is drawn. */
  let here = hereNow();
  for (; steps > 0 && from.length; steps--){ other.push(here); here = from.pop(); }
  drawBack();
  arriveAt(here);
});

addEventListener("keydown", e => {
  if (!shellOn()) return;
  if (e.target && /INPUT|TEXTAREA|SELECT/.test(e.target.tagName)) return;
  if (e.altKey && e.key === "ArrowLeft"){ e.preventDefault(); goBack(); }
});

