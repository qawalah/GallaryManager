/* ---------------------------------------------------------------- settings

   The app had no settings of its own. What there was lay in five places: the
   colours behind a moon in the header, one tick at the foot of the menu, the
   viewer's keys and the server's name between the folders and the bracket
   rules in Setup, and nothing at all for where the page opens. "Settings" was
   a group of tools, most of them about the library.

   So it is a screen. What this browser keeps for itself comes first, and
   changes as you press it: a colour is judged by looking at it, so there is no
   Save. Under that are the tools that keep something on the server, in the
   sections core/families.py divides them into (SECTIONS): the app, the
   library, and the checks. */

let SETSECTIONS = [];

const OPENON = [["last", "Where I left it"], ["home", "Home"], ["photos", "Photos"],
                ["places", "Places"], ["albums", "Albums"], ["tools", "Tools"]];
const TILES = [["small", "Small"], ["medium", "Medium"], ["large", "Large"]];
/* Every choice this browser keeps from this screen, for putting them back. */
const KEPTHERE = ["pm-theme", "pm-palette", "pm-accent", "pm-chrome", "pm-open",
                  "pm-tiles", "pm-motion", "pm_notice", "pm-home",
                  "pm-rail", "pm-side", "pm-side-files"];

const settingsTaken = takeSettings;
takeSettings = function(info){
  settingsTaken(info);
  if (info.settings_sections) SETSECTIONS = info.settings_sections;
};

/* One of a few answers, all of them in sight. */
function pickOne(key, now, choices, label){
  return `<div class="seg" role="group" aria-label="${esc(label)}">${choices.map(([v, said]) =>
    `<button type="button" class="${now === v ? "on" : ""}" aria-pressed="${now === v}"
      onclick="keepHere('${key}', '${v}')">${esc(said)}</button>`).join("")}</div>`;
}

function setLine(title, note, control){
  return `<div class="setline"><div><b>${esc(title)}</b>
    <span class="note">${esc(note)}</span></div>${control}</div>`;
}

function hereCard(){
  const open = readLook("pm-open", "last");
  return `<section class="cat grey" id="fam-here"><div class="top"><h3>${esc(S.setHere)}</h3></div>
    <p class="why">${esc(S.setHereWhy)}</p>
    <div class="sethere"><div class="setlook" id="lookhere">${lookBody()}</div>
    <div class="setlines">
      ${setLine(S.setOpen, S.setOpenWhy, `<select aria-label="${esc(S.setOpen)}"
        onchange="keepHere('pm-open', this.value)">${OPENON.map(([v, said]) =>
          `<option value="${v}"${open === v ? " selected" : ""}>${esc(said)}</option>`).join("")}</select>`)}
      ${setLine("Home", S.homeEditWhy, `<button type="button" class="ghost" id="sethome"
        onclick="homeEdit(true)">${esc(S.homeEdit)}</button>`)}
      ${setLine(S.setTiles, S.setTilesWhy,
        pickOne("pm-tiles", readLook("pm-tiles", "medium"), TILES, S.setTiles))}
      ${setLine(S.setMotion, S.setMotionWhy, pickOne("pm-motion", readLook("pm-motion", "device"),
        [["device", S.setMotionDevice], ["less", S.setMotionLess]], S.setMotion))}
      <label class="setline"><span><b>${esc(S.setNotice)}</b>
        <span class="note">${esc(S.setNoticeWhy)}</span></span>
        <input type="checkbox" id="noticeon" onchange="askNotice(this.checked)"></label>
      <div class="act"><button type="button" class="ghost" onclick="hereReset()"
        >${esc(S.setReset)}</button></div>
    </div></div></section>`;
}

/* Kept, put into force, and the pressed answer lit, with the focus left on it. */
function keepHere(key, value){
  setLook(key, value);
  const box = document.querySelector("#fam-here .setlines");
  if (!box) return;
  const at = [...box.querySelectorAll("button, select, input")].indexOf(document.activeElement);
  drawHere();
  const again = document.querySelectorAll(
    "#fam-here .setlines button, #fam-here .setlines select, #fam-here .setlines input")[at];
  if (again) again.focus();
}

function drawHere(){
  const card = document.getElementById("fam-here");
  if (!card) return;
  card.outerHTML = hereCard();
  drawNotice();
}

function hereReset(){
  try{ KEPTHERE.forEach(k => localStorage.removeItem(k)); }catch(e){}
  setTheme("dark");
  drawPanes();
  drawHere();
  toast(S.setResetDone, 3000);
}

/* Setup is thirty boxes under six headings, so its line offers the headings:
   Brackets is one press from here, not a page to scroll. */
function setupParts(){
  const t = byName("setup");
  return t ? t.groups.filter(g => g.name).map(g => g.name) : [];
}

function openSetup(part){
  openFeature("setup");
  const box = document.querySelector(`#form [data-g="${CSS.escape(part)}"]`);
  if (!box) return;
  if (box.tagName === "DETAILS") box.open = true;
  const head = box.querySelector("legend, summary") || box;
  head.setAttribute("tabindex", "-1");
  head.focus({preventScroll: true});
  box.scrollIntoView({block: "start", behavior: "instant"});
}

function settingRow(f, name){
  if (name !== "setup") return groupedRow(f, name, true);
  return `<div class="setrow" data-t="setup">${featureRow(byName(name), true)}
    <div class="featchips">${setupParts().map(p => `<button type="button" class="fchip"
      onclick="openSetup('${quoted(p)}')">${esc(p)}</button>`).join("")}</div></div>`;
}

function aboutCard(){
  const h = HEALTH || {};
  return `<section class="cat grey" id="setabout"><div class="top"><h3>${esc(S.setAbout)}</h3></div>
    <p class="why">${esc(say("setVersion", {release: h.release || "?", up: ago(h.uptime || 0)}))}</p>
    <div class="act">
      <button type="button" class="ghost" onclick="guideOpen()">${icon("info")} Show me how</button>
      <button type="button" class="ghost" onclick="takeTour()">${icon("play")} ${esc(S.tourTake)}</button>
      <button type="button" class="ghost" onclick="goScreen('start')">${icon("check")} Get started</button>
      <button type="button" class="ghost deskkeys" onclick="shortcutCard()">${icon("type")} Keys</button>
    </div></section>`;
}

function drawSettings(){
  const stage = document.getElementById("stage");
  stage.innerHTML = `<div class="phead"><div><h2>Settings</h2>
      <div class="sub">${esc(SETFAM.note)}</div></div>
    <span class="spacer"></span>
    <div class="vtools"><input id="findtool" type="search" autocomplete="off"
      aria-label="${esc(S.setFind)}" placeholder="${esc(S.setFind)}"></div></div>
    <div class="cats one settings" id="cats">${hereCard()}${SETSECTIONS.map(s =>
      `<section class="cat grey" id="set-${esc(s.key)}"><div class="top"><h3>${esc(s.label)}</h3></div>
        <p class="why">${esc(s.note)}</p>
        <div class="list">${s.tasks.map(n => settingRow(s, n)).join("")}</div></section>`).join("")}
      ${aboutCard()}</div>`;
  drawNotice();
  findBox();
}
