/* ------------------------------------------------------ what the server is doing

   The bar showed the runs started on a page and nothing else: a phone sending
   four hundred photos was a disk that rattled for no reason. Everything the
   server does is in one answer now (`GOING`, from api/jobs): the runs, what a
   phone sends, files copied by hand, the library being read, and what the disk
   does meanwhile. The bar shows the work, the chip beside Flows the disk, and
   the Activity screen both, with who is doing it. */

function speed(n){ return n == null ? S.goMeasuring : bytes(n) + "/s"; }

/* Which phone started it, on a line that is not about sending. */
function fromDevice(j){
  return j.device ? `<span class="byauto">${esc(j.device)}</span>` : "";
}

/* What belongs in the bar. A look for changes and a check of a second are left
   out: they come and go all day, and a strip that blinks is soon not seen. What
   a phone sent stays for two minutes, so its end is seen as well. */
function barGoing(){
  return (GOING.doing || []).filter(d => d.kind === "sending" || d.kind === "files"
      || (d.kind === "index" && d.reading > 0))
    .concat((GOING.sent || []).filter(d => d.ago < 120));
}

function goingWords(d){
  if (d.kind === "sending"){
    const what = d.what || S.goPhotos;
    return {icon: "inbox", title: say(d.ended ? "goReceived" : "goReceiving", {what}),
            from: say("goFrom", {device: d.device || S.goPhone})};
  }
  const from = d.device ? say("goFrom", {device: d.device}) : "";
  if (d.kind === "files") return {icon: "copy", title: d.move ? S.goMove : S.goCopy, from};
  if (d.kind === "index") return {icon: "photos", title: d.reading ? S.goIndex : S.goLook, from};
  return {icon: "refresh", title: d.title || "", from};
}

function goingEnd(d){
  return [d.saved ? say("goSaved", {n: d.saved}) : "", d.same ? say("goSame", {n: d.same}) : "",
          d.failed ? say("goFailed", {n: d.failed}) : "", d.came ? bytes(d.came) : "",
          d.why === "lost" ? S.goLost : d.why || ""].filter(Boolean).join(" · ");
}

function goingPace(d){
  if (d.kind !== "sending") return d.cancelled ? "stopping" : ago(d.seconds || 0);
  if (d.waiting) return S.goWaiting;
  const left = d.speed > 0 && d.all_bytes > d.bytes ? (d.all_bytes - d.bytes) / d.speed : 0;
  return [d.speed ? speed(d.speed) : "", left ? say("goLeft", {time: ago(Math.ceil(left))}) : ""]
    .filter(Boolean).join(" · ") || ago(d.seconds || 0);
}

function goingCount(d){
  return d.total ? say("goOf", {done: d.done, total: d.total})
    : d.done ? say("goFiles", {n: d.done}) : "";
}

function goingBar(d){
  return `<span class="jbar${d.total ? "" : " guess"}"><i style="width:${
    d.total ? Math.min(100, Math.round(100 * d.done / d.total)) : 35}%"></i></span>`;
}

function goingRow(d){
  const w = goingWords(d);
  const name = `<span class="jname">${icon(w.icon)}<span>${esc(w.title)}</span></span>
      <span class="note">${esc(w.from)}</span>`;
  if (d.ended) return `<div class="job" onclick="goScreen('activity')" title="${esc(S.goBar)}">${name}
      <span class="jnote">${esc(goingEnd(d))}</span></div>`;
  return `<div class="job" onclick="goScreen('activity')" title="${esc(S.goBar)}">${name}
      ${goingBar(d)}<span class="jnote">${esc(goingCount(d))}</span>
      <span class="jnow">${esc(d.now || "")}</span>
      <span class="note">${esc(goingPace(d))}</span></div>`;
}

/* The disk beside Flows. Only where it is known: a PC does not say. */
function drawGoing(){
  const chip = document.getElementById("diskbar"), disk = GOING.disk || {};
  if (chip){
    chip.hidden = !disk.measured;
    if (disk.measured){
      const some = (disk.read || 0) + (disk.write || 0) > 50 * 1024;
      const html = `<span class="autolab">${esc(S.goDisk)}</span>` + (disk.read == null
        ? `<b>${esc(S.goMeasuring)}</b>` : !some ? `<b>${esc(S.goIdle)}</b>`
        : `<b>${icon("forward")}${esc(speed(disk.read))}</b><b class="w">${icon("forward")}${esc(speed(disk.write))}</b>`);
      if (chip.innerHTML !== html) chip.innerHTML = html;
      const tip = say("goDiskTip", {read: speed(disk.read), write: speed(disk.write)});
      chip.setAttribute("aria-label", tip);
      chip.setAttribute("title", tip);
    }
  }
  if (SCREEN === "activity" && document.getElementById("activity")) drawActivityParts();
}

function activityRow(){
  return `<button type="button" class="railrow${SCREEN === "activity" ? " on" : ""}" data-s="activity"
    data-tone="grey" title="${esc(S.goActivityWhy)}" onclick="goScreen('activity')">${icon("hist")}<span>${esc(S.goActivity)}</span></button>`;
}

function drawActivity(){
  document.getElementById("stage").innerHTML = `<div class="phead"><div><h2>${esc(S.goActivity)}</h2>
      <div class="sub">${esc(S.goActivityWhy)}</div></div></div>
    <div id="activity">
      <section id="godisk"></section>
      <section><h3>${esc(S.goNow)}</h3><div id="golive"></div></section>
      <section id="godevices"></section>
      <section id="gosent" hidden><h3>${esc(S.goDone)}</h3><div></div></section>
      <section><h3>${esc(S.goHost)}</h3><dl class="gofacts" id="gohost"></dl></section></div>`;
  drawDevices();
  drawActivityParts();
  pollJobs();
}

/* Only a part that changed is written again, so words can be selected and a
   screen reader is not started over every second. */
function goPut(el, html){ if (el && el.was !== html){ el.was = html; el.innerHTML = html; } }

function goDisk(d, room){
  const big = (word, n) => `<div><div class="note">${esc(word)}</div><div class="gobig">${esc(speed(n))}</div></div>`;
  const other = k => d[k] == null || d["app_" + k] == null ? null : Math.max(0, d[k] - d["app_" + k]);
  const row = (name, r, w, why) => `<tr><th scope="row">${esc(name)}${why ? `<small>${esc(why)}</small>` : ""}</th>
      <td>${esc(speed(r))}</td><td>${esc(speed(w))}</td></tr>`;
  const state = !room.folder ? "" : !room.there ? S.goNotThere : !room.reads ? S.goNotRead
    : room.writes ? S.goWritable : S.goReadOnly;
  return `<div class="gofigs">${d.measured ? big(S.goReading, d.read) + big(S.goWriting, d.write)
        + (d.busy == null ? "" : `<div><div class="note">${esc(S.goBusy)}</div><div class="gobig">${d.busy}%</div></div>`)
      : big(S.goReading, d.app_read) + big(S.goWriting, d.app_write)}</div>
    <p class="note">${esc(!d.measured ? S.goNoDisk : d.where === "library" ? S.goVolume : S.goDrives)}</p>
    ${state ? `<p class="gostate${room.there && room.reads && room.writes ? "" : " bad"}">${
      icon(room.there && room.reads && room.writes ? "check" : "warn")} ${esc(state)}${
      room.size ? " · " + esc(say("goRoom", {free: bytes(room.free), size: bytes(room.size)})) : ""}</p>` : ""}
    ${d.measured ? `<table class="gowho"><thead><tr><th scope="col">${esc(S.goWho)}</th>
      <th scope="col">${esc(S.goReading)}</th><th scope="col">${esc(S.goWriting)}</th></tr></thead><tbody>
      ${row(S.goThisApp, d.app_read, d.app_write)}${row(S.goOthers, other("read"), other("write"), S.goOthersWhy)}
      </tbody></table>` : ""}`;
}

function goLine(title, glyph, from, d, pace, go){
  return `<div class="goline"${go ? ` data-go="1"` : ""}><div class="gohead">${icon(glyph)}<b>${esc(title)}</b>
      <span class="note">${esc(from)}</span><span class="gopace">${esc(pace)}</span></div>
    ${goingBar(d)}
    <div class="note">${esc([goingCount(d), d.now].filter(Boolean).join(" · "))}</div>
    ${go ? `<button type="button" class="quiet" onclick="show('${quoted(go)}')">${esc(S.noticeOpen)}</button>` : ""}</div>`;
}

function drawActivityParts(){
  keepDevices();
  goPut(document.getElementById("godisk"), goDisk(GOING.disk || {}, GOING.room || {}));
  const runs = (GOING.running || []).map(j => goLine(j.title, j.icon,
    j.by === "automation" ? S.goByFlow : j.device ? say("goFrom", {device: j.device}) : "",
    j, j.cost || ago(j.seconds), j.by === "automation" ? "automation" : j.task));
  const rest = (GOING.doing || []).map(d => { const w = goingWords(d);
    return goLine(w.title, w.icon, w.from, d, goingPace(d), ""); });
  goPut(document.getElementById("golive"), runs.concat(rest).join("")
    || `<p class="note">${esc(S.goNothing)}</p>`);
  const sent = GOING.sent || [], box = document.getElementById("gosent");
  box.hidden = !sent.length;
  goPut(box.lastElementChild, sent.map(d => { const w = goingWords(d);
    return `<div class="goline"><div class="gohead">${icon(w.icon)}<b>${esc(w.title)}</b>
      <span class="note">${esc(w.from)}</span><span class="gopace">${esc(clock(d.ended))}</span></div>
      <div class="note">${esc(goingEnd(d))} · ${esc(d.into)}</div></div>`; }).join(""));
  const h = GOING.host || {}, m = GOING.machine || {}, up = HEALTH || {};
  const on = {container: S.goContainer, pc: S.goOnPc, phone: S.goOnPhone}[h.kind] ? h.kind : "";
  const facts = [[S.goRunsIn, say({container: "goContainer", pc: "goOnPc", phone: "goOnPhone"}[on] || "goOnOther",
                                  {system: h.system || "?"})],
    [S.goVersion, up.release ? up.release : ""], [S.goUp, up.uptime ? ago(up.uptime) : ""], [S.goPython, h.python || ""],
    [S.goLoad, m.load1 == null ? "" : say("goLoadSaid", {load: m.load1.toFixed(1), n: m.cores || 1})],
    [S.goMemory, m.memory_bytes ? bytes(m.memory_bytes) : ""]];
  goPut(document.getElementById("gohost"), facts.filter(f => f[1]).map(f =>
    `<div><dt>${esc(f[0])}</dt><dd>${esc(f[1])}</dd></div>`).join(""));
}
