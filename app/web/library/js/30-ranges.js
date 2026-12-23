/* ------------------------------------------------------ a range is one thing

   "ISO from" and "ISO to" were two boxes that did not know about each other,
   sometimes on two rows, and every value had to be typed. A tool says which of
   its boxes are the two ends of one range (`to` and `pair` on the option) and
   which values are worth offering (`common`), and every place that asks for a
   range - a tool's form, the filters over the photos, the album maker - draws
   it here: one name, two boxes side by side, and the usual values one tap away.

   The box stays a box, with the id or the data attribute it always had, so what
   reads it does not know the difference and any value can still be typed. */

function rangeBox(o, attrs, kind, value, cap){
  /* `kind` is what the box is; the list beside it only fills it in. */
  value = value == null ? "" : String(value);
  const type = kind === "number"
    ? `type="number" step="any" inputmode="decimal"`
      + (o.min != null ? ` min="${o.min}"` : "") + (o.max != null ? ` max="${o.max}"` : "")
    : kind === "date" ? `type="date"` : `type="text" autocomplete="off" spellcheck="false"`;
  const years = kind === "date" || o.pair === "Date taken" || o.name === "until";
  const list = (o.common || []).length || years;
  return `<label class="rend"><span class="rcap">${esc(cap)}</span>
    <span class="rbox${list ? " has" : ""}"><input ${attrs} ${type} value="${esc(value)}"
      placeholder="${esc(S.rangeAny)}" aria-label="${esc(o.label)}">${list
      ? `<select class="rpick" tabindex="0"${years ? " data-years" : ""}
           aria-label="${esc(say("rangePick", {what: o.label}))}"
           >${rangeOptions(o.common || [])}</select>` : ""}</span></label>`;
}

function rangeOptions(rows){
  /* The first line is what shows while the box holds something of its own. */
  return `<option value="-" hidden>${esc(S.rangeOwn)}</option>
    <option value="">${esc(S.rangeAny)}</option>`
    + rows.map(r => `<option value="${esc(r.value)}">${esc(r.label)}</option>`).join("");
}

function rangeWhole(name, info, from, to){
  return `<div class="rng${/type="date"|data-years/.test(from) ? " dates" : ""}" role="group" aria-label="${esc(name)}">
    <div class="lab"><span class="rname">${esc(name)}</span>${info}</div>
    <div class="rrow">${from}${to}</div></div>`;
}

/* ---- in a tool's form */

function controls(list){
  const ends = new Set(list.filter(o => o.to && list.some(e => e.name === o.to))
    .map(o => o.to));
  return list.map(o => {
    if (ends.has(o.name)) return "";
    const end = o.to && list.find(e => e.name === o.to);
    if (!end) return control(o);
    const one = (x, cap) => `<div class="ropt" id="w_${x.name}">${rangeBox(x,
      `id="o_${x.name}"`, x.kind, x.default, cap)}</div>`;
    const info = `<button class="info" type="button" aria-label="${esc(o.pair)}: help"
      data-tip="${esc(S.rangeFrom + ": " + o.help + "\n\n" + S.rangeTo + ": " + end.help)}">i</button>`;
    return `<div class="opt">${rangeWhole(o.pair, info,
      one(o, S.rangeFrom), one(end, S.rangeTo))}</div>`;
  }).join("");
}

/* ---- over the photos, and in the album maker: the same pairs Search has */

function filterGrid(ask, attr){
  const known = {};
  for (const o of ((TASKS.find(t => t.name === "search") || {}).options || []))
    known[o.name] = o;
  const kinds = {};
  for (const [key, , kind] of FILTERS) kinds[key] = kind;
  const ends = new Set();
  return FILTERS.map(([key, label, kind]) => {
    if (ends.has(key)) return "";
    const o = known[key];
    if (!o || !o.to || !kinds[o.to]) return filterField(key, label, kind, ask[key], attr);
    ends.add(o.to);
    const one = (name, cap) => {
      const x = known[name], now = rangeSay(name, ask[name]);
      if (!kinds[name].startsWith("choice:"))
        return rangeBox(x, `data-${attr}="${esc(name)}"`, kinds[name], now, cap);
      return `<label class="rend"><span class="rcap">${esc(cap)}</span>${
        filterSelect(name, x.label, kinds[name], now, attr)}</label>`;
    };
    return rangeWhole(o.pair, "", one(key, S.rangeFrom), one(o.to, S.rangeTo));
  }).join("");
}

/* A chart asks for shutter speeds in seconds: 0.0025 is 1/400 to everybody. */
function rangeSay(name, value){
  value = value == null ? "" : String(value);
  if (name !== "faster_than" && name !== "slower_than") return value;
  const n = Number(value), under = Math.round(1 / n);
  return n > 0 && n < 1 && under > 1 && Math.abs(1 / n - under) < under * 0.002
    ? "1/" + under : value;
}

/* The years the library holds, beside the two dates. A year is its first day in
   the box a range starts at and its last in the one where it ends. */
function rangeYears(root){
  const years = ((CHOICES || {}).years || []).map(y => String(y.name));
  (root || document).querySelectorAll(".rpick[data-years]").forEach(sel => {
    const box = sel.previousElementSibling;
    const last = (box.dataset.f || box.dataset.a || box.id.slice(2)) === "until";
    sel.innerHTML = rangeOptions(years.map(y => ({label: y,
      value: box.type !== "date" ? y : last ? y + "-12-31" : y + "-01-01"})));
    rangeSync(sel);
  });
}

function rangeSync(sel){
  const now = sel.previousElementSibling.value.trim();
  sel.value = [...sel.options].some(o => o.value === now) ? now : "-";
}

document.addEventListener("change", e => {
  const el = e.target;
  if (!el.classList || !el.classList.contains("rpick")) return;
  const box = el.previousElementSibling;
  box.value = el.value;
  box.dispatchEvent(new Event("input", {bubbles: true}));
  box.dispatchEvent(new Event("change", {bubbles: true}));
});
/* Set as it is opened, by a finger or by a key: a box can be filled by a kept
   search or a chart, which say nothing to the list beside it. */
for (const how of ["pointerdown", "focusin"])
  document.addEventListener(how, e => {
    if (e.target.classList && e.target.classList.contains("rpick")) rangeSync(e.target);
  });
