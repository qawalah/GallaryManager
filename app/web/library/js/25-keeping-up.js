
/* ------------------------------------------------- the grid keeps up, in place

   Photos showed what the library was when the grid was drawn. A star given in
   the viewer, a photo deleted from it, a run that moved a folder: each was
   right on the disk and wrong on the screen, for minutes, and putting it right
   meant leaving the screen and losing your place.

   So there is one call, `gridTouched`, for anything that changes a photo. The
   tile changes at once, and the grid is asked for again where it stands: the
   same photos on screen, the same scroll, the same selection. */

let BASE = 0;                 // where in the whole answer the grid's window starts
let LANDAT = null;            // the place the next answer should be drawn at
let GRIDBEHIND = false;       // something changed while the viewer covered it

const MARKED = new Set();     // changed since the grid was asked for

function gridSpot(){
  const held = PICK.size ? new Set(SHOTS.map(s => s.path)) : null;
  return {from: BASE, shown: SHOTS.length, y: window.scrollY || 0,
          picked: PICK.size ? [...PICK] : null,
          held: held ? [...PICK].filter(p => held.has(p)) : null};
}

/* Where the next page starts. A photo rated through a filter may have left the
   answer, and everything after it moved up: asked from the old number, as many
   photos were never shown. So it is asked that much earlier. */
function gridNext(){
  return Math.max(BASE, OFFSET - Math.min(MARKED.size, 300));
}

function gridMore(items, from){
  const held = new Set(SHOTS.map(s => s.path));
  SHOTS = SHOTS.concat(items.filter(s => !held.has(s.path)));
  OFFSET = from + items.length;
  MARKED.clear();
}

/* A page is 240 photos, or as many as were on screen when asked again. 600 is
   the most the server gives at once. */
function gridPage(){
  return LANDAT ? Math.min(600, Math.max(240, LANDAT.shown || 0))
    : 240 + Math.min(MARKED.size, 300);
}

function gridReset(){
  SHOTS = [];
  MARKED.clear();
  OFFSET = BASE = LANDAT ? LANDAT.from || 0 : 0;
  MORE = true;
  if (!LANDAT || !LANDAT.keep) pickClear(true);
}

function gridLand(){
  const at = LANDAT;
  LANDAT = null;
  if (!at) return;
  if (at.keep && PICK.size){
    /* A selection holds what is still there. What was not loaded stays. */
    const now = new Set(SHOTS.map(s => s.path));
    for (const p of [...PICK]) if (at.keep.has(p) && !now.has(p)) PICK.delete(p);
    paintPicks();
  } else if (at.picked && !at.keep){
    /* Back from the tool the selection was sent to: it is still selected. */
    const now = new Set(SHOTS.map(s => s.path)), held = new Set(at.held || []);
    /* One that was on screen and is not now has been moved or deleted. */
    PICK = new Set(at.picked.filter(p => now.has(p) || !held.has(p)));
    if (!PICK.size){ pickClear(true); window.scrollTo({top: at.y || 0, behavior: "instant"}); return; }
    document.body.classList.add("picking");
    paintPicks();
  }
  window.scrollTo({top: at.y || 0, behavior: "instant"});
  if (at.focus){
    const tile = [...document.querySelectorAll(".shot")]
      .find(el => el.dataset.p === at.focus);
    if (tile) tile.focus({preventScroll: true});
  }
}

function gridCatchUp(){
  if (SCREEN !== "photos" || !document.getElementById("tiles")) return;
  if (LOADING && !SHOTS.length) return;        // being asked for already
  const on = document.activeElement;
  LANDAT = Object.assign(gridSpot(), {
    keep: new Set(SHOTS.map(s => s.path)),
    focus: on && on.classList.contains("shot") ? on.dataset.p : ""});
  loadShots(true);
}

/* Something this app holds has changed. Not while the viewer is open, which
   pages through the list the grid gave it: closing it calls this again. */
function gridTouched(){
  if (document.getElementById("viewer")){
    if (viewerPath()) MARKED.add(viewerPath());
    GRIDBEHIND = true;
    return;
  }
  GRIDBEHIND = false;
  forgetIndexAnswers();
  /* A form somebody is filling in is not redrawn from under them. */
  const maker = document.getElementById("albummaker");
  if (SCREEN === "albums" && maker && !maker.hidden) return;
  redrawLibraryScreen();
}

/* The marks the viewer has just read or written, on the tile behind it and in
   the panel beside it. Only once the file has answered: before that the viewer
   holds noughts, and would rub out the stars that are there. */
function gridMark(it){
  if (!it || !it.fresh) return;
  const same = one => (one.stars || 0) === (it.stars || 0)
    && (one.colour || "") === (it.colour || "");
  for (const list of [SHOTS, HOMESHOTS]){
    const one = list.find(s => s.path === it.path);
    if (!one || same(one)) continue;
    one.stars = it.stars || 0;
    one.colour = it.colour || "";
    document.querySelectorAll(".shot").forEach(el => {
      if (el.dataset.p === it.path) el.outerHTML = shotHtml(one);
    });
  }
  const d = INFO.path === it.path ? INFO.data : null;
  if (d && !d.error && !(same(d) && String(d.tags || "") === String(it.tags || ""))){
    d.stars = it.stars || 0;
    d.colour = it.colour || "";
    d.tags = (it.tags || []).slice();
    drawInfo();
  }
}

function gridDrop(path){
  const at = SHOTS.findIndex(s => s.path === path);
  if (at < 0) return;
  SHOTS.splice(at, 1);
  TOTAL = Math.max(0, TOTAL - 1);
  OFFSET = Math.max(0, OFFSET - 1);
  document.querySelectorAll(".shot").forEach(el => {
    if (el.dataset.p === path) el.remove();
  });
}
