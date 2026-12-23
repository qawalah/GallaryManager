/* ------------------------------------------------- where the brackets fall

   This was a box of text: `Tele (over 135mm) = 1e9`, a line per band, to be
   typed on a phone without a slip. A band is a name and the number it goes up
   to; where it starts is where the one before it ended, so that is worked out
   and shown. The last one takes everything above and has no number at all.

   Rows put themselves in order when a number is typed, so the order can never
   be wrong. Still refused whole or kept whole by the server: half a table would
   put photos in the wrong band and the chart would still look reasonable. */

/* What goes round a number, per set: before it, after it, and how the last band
   is said. */
const BANDSAID = {aperture: ["f/", "", "bandAbove"], iso: ["", "", "bandAbove"],
  shutter: ["", "s", "bandLonger"], focal: ["", "mm", "bandAbove"],
  hour: ["", ":00", "bandLater"], range: ["", "mm", "bandAbove"]};

function bandsCard(p){
  const sets = ((p.data || {}).sets) || [];
  if (!sets.length) return "";
  /* Open where there is room for them side by side. On a phone six sets of eight
     rows is a long way to scroll, so each is a line naming its bands. */
  const open = !isPhone();
  setTimeout(() => document.querySelectorAll(".bandset").forEach(bandsTidy), 0);
  return `<div class="card"><b>${esc(S.bandsTitle)}</b>
    <div class="note" style="margin-top:4px">${esc(S.bandsHow)}</div>
    <div class="bandsets" style="margin-top:12px">` + sets.map(one => `
      <details class="bandset" data-set="${esc(one.set)}"${open ? " open" : ""}>
        <summary><span class="bandtop"><b>${esc(one.title)}</b>
          <span class="bhow">${esc(bandsWhose(one.how))}</span></span>
          <span class="bandnames"></span></summary>
        <div class="note">${esc(one.about)}</div>
        <div class="bandheads" aria-hidden="true"><span>${esc(S.bandName)}</span>
          <span>${esc(S.bandUpTo)}</span></div>
        <div class="bandrows">${one.rows.map(r => bandRow(one.set, r)).join("")}</div>
        <button type="button" class="ghost bandadd" onclick="bandAdd(this)"
          >${icon("plus")} ${esc(S.bandAdd)}</button>
        <div class="bandacts">
          <button type="button" onclick="bandsSave('${quoted(one.set)}', this)"
            >${esc(S.bandsKeep)}</button>
          <button type="button" class="ghost"
            onclick="bandsReset('${quoted(one.set)}', this)">${esc(S.bandsBack)}</button>
          <span class="bandwhy" role="status"></span>
        </div>
      </details>`).join("") + `</div>
  </div>`;
}

function bandsWhose(how){ return how === "yours" ? S.bandsYours : S.bandsBuiltIn; }

function bandRow(set, r){
  const [before, after] = BANDSAID[set] || ["", ""];
  /* An hour is picked: there are twenty-four, and a number box offers 25. */
  const box = set === "hour"
    ? `<select class="bandedge" aria-label="${esc(S.bandUpTo)}"><option value="">-</option>${
        Array.from({length: 24}, (_, n) => n + 1).map(n => `<option value="${n}"${
          String(n) === String(r.edge) ? " selected" : ""}>${n}:00</option>`).join("")}${
        r.edge && !/^\d+$/.test(r.edge)
          ? `<option value="${esc(r.edge)}" selected>${esc(r.edge)}</option>` : ""}</select>`
    : `<span class="bandunit">${esc(before)}</span><input class="bandedge" type="text"
        ${set === "shutter" ? `placeholder="1/250"` : `inputmode="decimal"`}
        autocomplete="off" aria-label="${esc(S.bandUpTo)}" value="${esc(r.edge)}"
        ><span class="bandunit">${esc(after)}</span>`;
  return `<div class="bandrow">
    <input class="bandname" type="text" maxlength="40" value="${esc(r.name)}"
      aria-label="${esc(S.bandName)}" autocomplete="off">
    <span class="bandto">${box}<span class="bandrest">${esc(S.bandRest)}</span></span>
    <button type="button" class="ghost bandoff" onclick="bandOff(this)">${icon("cross")}</button>
    <span class="bandspan"></span>
  </div>`;
}

function bandNum(text){
  const [top, under] = String(text).trim().replace(",", ".").split("/");
  if (!top) return NaN;
  return under === undefined ? Number(top) : Number(top) / Number(under);
}

/* The row's edge as it is said: f/2, 36mm, 1/400s, 6:00. */
function bandEdge(set, row){
  const [before, after] = BANDSAID[set] || ["", ""];
  const said = row.querySelector(".bandedge").value.trim();
  return said ? before + said + after : "";
}

/* Everything on the card that follows from the rows: their order, where each one
   starts, what an unnamed one will be called, and which is the last. */
function bandsTidy(card){
  const set = card.dataset.set, box = card.querySelector(".bandrows");
  let rows = [...box.children];
  const last = rows.pop();
  const at = r => { const n = bandNum(r.querySelector(".bandedge").value);
                    return isNaN(n) ? Infinity : n; };
  const want = rows.slice().sort((a, b) => at(a) === at(b) ? 0 : at(a) - at(b));
  if (want.some((r, n) => r !== rows[n])){
    const here = document.activeElement;
    want.forEach(r => box.insertBefore(r, last));
    if (here && box.contains(here) && here !== document.activeElement) here.focus();
  }
  rows = want.concat(last);
  let from = "";
  rows.forEach((row, n) => {
    const end = row === last, to = bandEdge(set, row);
    row.classList.toggle("bandlast", end);
    const span = end ? say((BANDSAID[set] || [])[2] || "bandAbove", {from: from || "0"})
      : !to ? S.bandNumber : from ? say("bandSpan", {from: from, to: to}) : say("bandUnder", {to: to});
    row.querySelector(".bandspan").textContent = span;
    row.querySelector(".bandname").placeholder = to || end ? span : S.bandNew;
    const off = row.querySelector(".bandoff");
    off.setAttribute("aria-label", say("bandRemove", {name: bandCalled(row)}));
    off.title = off.getAttribute("aria-label");
    off.disabled = rows.length <= 2;
    if (to && !end) from = to;
  });
  card.querySelector(".bandnames").textContent = rows.map(bandCalled).join(", ");
}

function bandCalled(row){
  const name = row.querySelector(".bandname");
  return name.value.trim() || name.placeholder;
}

function bandsTouched(card){
  bandsTidy(card);
  const why = card.querySelector(".bandwhy");
  why.className = "bandwhy yet";
  why.textContent = S.bandsYet;
}

document.addEventListener("change", e => {
  const card = e.target.closest && e.target.closest(".bandrow") && e.target.closest(".bandset");
  if (card) bandsTouched(card);
});

function bandAdd(btn){
  const card = btn.closest(".bandset"), box = card.querySelector(".bandrows");
  box.lastElementChild.insertAdjacentHTML("beforebegin",
    bandRow(card.dataset.set, {name: "", edge: ""}));
  const row = box.lastElementChild.previousElementSibling;
  bandsTouched(card);
  row.querySelector(".bandedge").focus();
}

function bandOff(btn){
  const card = btn.closest(".bandset"), row = btn.closest(".bandrow");
  const beside = row.nextElementSibling || row.previousElementSibling;
  row.remove();
  bandsTouched(card);
  beside.querySelector(".bandoff").focus();       // not back at the top of the page
}

async function bandsSend(set, box, body){
  const card = box.closest(".bandset"), why = card.querySelector(".bandwhy");
  try{
    const r = await fetch("api/bands", {method: "POST",
      headers: {"Content-Type": "application/json"},
      body: JSON.stringify(Object.assign({set: set}, body))});
    const got = await r.json();
    if (got.error){ why.className = "bandwhy"; why.textContent = got.error; return; }
    card.querySelector(".bandrows").innerHTML = got.rows.map(r => bandRow(set, r)).join("");
    card.querySelector(".bhow").textContent = bandsWhose(got.how);
    bandsTidy(card);
    why.className = "bandwhy good";
    why.textContent = S.bandsKept;
  }catch(e){ why.className = "bandwhy"; why.textContent = S.bandsLost; }
}

function bandsSave(set, box){
  const card = box.closest(".bandset");
  bandsTidy(card);
  bandsSend(set, box, {rows: [...card.querySelectorAll(".bandrow")].map(row => ({
    name: bandCalled(row), edge: row.querySelector(".bandedge").value.trim()}))});
}

function bandsReset(set, box){ bandsSend(set, box, {reset: true}); }
