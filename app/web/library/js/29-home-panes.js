/* ---------------------------------------------- Home as you want it, and the panes

   Home was one fixed page: the newest photos, then figures, then folders. Not
   everybody wants to be met by their latest pictures. So Home is a list of
   parts, each one shown or not and in your order, kept in this browser like
   its colours. Edit Home shows the list over the page itself, so what a tick
   does is seen as it is pressed. A part added later appears by itself: only
   what was put away is remembered as away. */

const HOMEPARTS = [["waiting", S.homeWaiting], ["latest", S.homeLatest],
                   ["figures", S.homeFigures], ["details", S.homeDetails],
                   ["folders", S.homeFolders]];
let HOMEEDIT = false;

function homeKept(){
  let got = {};
  try{ got = JSON.parse(localStorage.getItem("pm-home") || "{}") || {}; }catch(e){}
  const all = HOMEPARTS.map(p => p[0]);
  const order = (Array.isArray(got.order) ? got.order : []).filter((k, i, a) =>
    all.includes(k) && a.indexOf(k) === i);
  /* One this browser has not met goes where the app has it, not to the end. */
  all.forEach((k, i) => { if (!order.includes(k))
    order.splice(i ? order.indexOf(all[i - 1]) + 1 : 0, 0, k); });
  return {order, off: (Array.isArray(got.off) ? got.off : []).filter(k => all.includes(k))};
}

/* The parts that are shown, joined in order. */
function homeBody(parts){
  const {order, off} = homeKept();
  return order.filter(k => !off.includes(k)).map(k => parts[k] || "").join("");
}

function homeEditCard(){
  if (!HOMEEDIT) return "";
  const {order, off} = homeKept();
  const name = k => HOMEPARTS.find(p => p[0] === k)[1];
  return `<section class="card homeedit" id="homeedit" aria-label="${esc(S.homeEdit)}">
    <b>${esc(S.homeEdit)}</b><div class="note">${esc(S.homeEditWhy)}</div>
    <div class="homeparts">${order.map((k, i) => `<div class="homepart" data-part="${k}">
      <label><input type="checkbox"${off.includes(k) ? "" : " checked"}
        onchange="homeShow('${k}', this.checked)"> <span>${esc(name(k))}</span></label>
      <button type="button" class="quiet" data-by="-1"${i ? "" : " disabled"}
        aria-label="${esc(say("homeUp", {what: name(k)}))}"
        onclick="homeMove('${k}', -1)">${esc(S.moveUp)}</button>
      <button type="button" class="quiet" data-by="1"${i < order.length - 1 ? "" : " disabled"}
        aria-label="${esc(say("homeDown", {what: name(k)}))}"
        onclick="homeMove('${k}', 1)">${esc(S.moveDown)}</button></div>`).join("")}</div>
    <div class="act"><button type="button" onclick="homeEdit(false)">${esc(S.homeEditDone)}</button>
      <button type="button" class="ghost" onclick="homeAgain()">${esc(S.homeEditReset)}</button></div>
  </section>`;
}

function homeKeep(now, focus){
  try{ localStorage.setItem("pm-home", JSON.stringify(now)); }catch(e){}
  drawHomeScreen();
  const at = focus && document.querySelector(focus);
  if (at) at.focus();
}
function homeShow(k, on){
  const now = homeKept();
  now.off = now.off.filter(x => x !== k).concat(on ? [] : [k]);
  homeKeep(now, `[data-part="${k}"] input`);
}
function homeMove(k, by){
  const now = homeKept();
  const i = now.order.indexOf(k), to = i + by;
  if (to < 0 || to >= now.order.length) return;
  now.order.splice(i, 1);
  now.order.splice(to, 0, k);
  const end = to === 0 || to === now.order.length - 1;
  homeKeep(now, `[data-part="${k}"] ` + (end ? "input" : `[data-by="${by}"]`));
}
function homeAgain(){
  try{ localStorage.removeItem("pm-home"); }catch(e){}
  drawHomeScreen();
}
function homeEdit(on){
  HOMEEDIT = on;
  if (SCREEN === "home") drawHomeScreen(); else goScreen("home");
  const at = document.querySelector(on ? "#homeedit input" : "#homeeditbtn");
  if (at) at.focus();
}

/* THE PANES. The menu on the left, and a tool's group on the right, each put
   away and brought back from its own end of the header, and remembered. The
   file explorer is a table and wants the width, so its list is remembered by
   itself, and starts away unless the window is wide. A phone has a drawer for
   the one and the list under the form for the other, so neither is asked. */
function sideKey(){
  return CURRENT && CURRENT.name === "files" ? "pm-side-files" : "pm-side";
}
function sideShown(){
  const usual = sideKey() === "pm-side-files" && innerWidth < 1500 ? "hide" : "show";
  return readLook(sideKey(), usual) !== "hide";
}
function drawPanes(){
  const side = document.getElementById("toolside");
  const rail = readLook("pm-rail", "show") !== "hide";
  const has = document.body.classList.contains("onfeature") && !!side && !side.hidden;
  document.body.classList.toggle("norail", !rail);
  if (side) side.parentNode.classList.toggle("noside", !sideShown());
  const put = (id, on, hide, show) => {
    const b = document.getElementById(id);
    b.innerHTML = icon("panel");
    b.title = on ? hide : show;
    b.setAttribute("aria-label", b.title);
    b.setAttribute("aria-expanded", String(on));
  };
  put("paneleft", rail, S.paneLeftHide, S.paneLeftShow);
  put("paneright", sideShown(), S.paneRightHide, S.paneRightShow);
  document.getElementById("paneright").hidden = !has;
}
function paneFlip(which){
  const key = which === "left" ? "pm-rail" : sideKey();
  const on = which === "left" ? readLook("pm-rail", "show") !== "hide" : sideShown();
  setLook(key, on ? "hide" : "show");
  drawPanes();
}

/* Whatever screen is up, the keys say what is true of it. */
const panesScreen = goScreen;
goScreen = function(name, how){ const out = panesScreen(name, how); drawPanes(); return out; };
const panesShow = show;
show = function(name){ const out = panesShow(name); drawPanes(); return out; };
addEventListener("resize", drawPanes);
drawPanes();
