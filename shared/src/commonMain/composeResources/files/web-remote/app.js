"use strict";

const $ = (id) => document.getElementById(id);
const TOKEN_KEY = "metrolist-web-remote-token";
// Material Symbols, the same paths as MetrolistIcons.
const ICONS = {
  add: "M440-440H200v-80h240v-240h80v240h240v80H520v240h-80v-240Z",
  add_to_queue: "M120-320v-80h280v80H120Zm0-160v-80h440v80H120Zm0-160v-80h440v80H120Zm520 480v-160H480v-80h160v-160h80v160h160v80H720v160h-80Z",
  back: "m313-440 224 224-57 56-320-320 320-320 57 56-224 224h487v80H313Z",
  check: "M382-240 154-468l57-57 171 171 367-367 57 57-424 424Z",
  close: "m256-200-56-56 224-224-224-224 56-56 224 224 224-224 56 56-224 224 224 224-56 56-224-224-224 224Z",
  handle: "M160-360v-80h640v80H160Zm0-160v-80h640v80H160Z",
  more: "M480-160q-33 0-56.5-23.5T400-240q0-33 23.5-56.5T480-320q33 0 56.5 23.5T560-240q0 33-23.5 56.5T480-160Zm0-240q-33 0-56.5-23.5T400-480q0-33 23.5-56.5T480-560q33 0 56.5 23.5T560-480q0 33-23.5 56.5T480-400Zm0-240q-33 0-56.5-23.5T400-720q0-33 23.5-56.5T480-800q33 0 56.5 23.5T560-720q0 33-23.5 56.5T480-640Z",
  next: "M660-240v-480h80v480h-80Zm-440 0v-480l360 240-360 240Z",
  note: "M400-120q-66 0-113-47t-47-113q0-66 47-113t113-47q23 0 42.5 5.5T480-418v-422h240v160H560v400q0 66-47 113t-113 47Z",
  pause: "M560-200v-560h160v560H560Zm-320 0v-560h160v560H240Z",
  play: "M320-200v-560l440 280-440 280Z",
  play_next: "M120-320v-80h320v80H120Zm0-160v-80h480v80H120Zm0-160v-80h480v80H120Zm520 520v-320l240 160-240 160Z",
  previous: "M220-240v-480h80v480h-80Zm520 0L380-480l360-240v480Z",
  queue: "M640-160q-50 0-85-35t-35-85q0-50 35-85t85-35q11 0 21 1.5t19 6.5v-328h200v80H760v360q0 50-35 85t-85 35ZM120-320v-80h320v80H120Zm0-160v-80h480v80H120Zm0-160v-80h480v80H120Z",
  remove: "M280-120q-33 0-56.5-23.5T200-200v-520h-40v-80h200v-40h240v40h200v80h-40v520q0 33-23.5 56.5T680-120H280Zm80-160h80v-360h-80v360Zm160 0h80v-360h-80v360Z",
  repeat: "M280-80 120-240l160-160 56 58-62 62h406v-160h80v240H274l62 62-56 58Zm-80-440v-240h486l-62-62 56-58 160 160-160 160-56-58 62-62H280v160h-80Z",
  repeat_one: "M460-360v-180h-60v-60h120v240h-60ZM280-80 120-240l160-160 56 58-62 62h406v-160h80v240H274l62 62-56 58Zm-80-440v-240h486l-62-62 56-58 160 160-160 160-56-58 62-62H280v160h-80Z",
  search: "M784-120 532-372q-30 24-69 38t-83 14q-109 0-184.5-75.5T120-580q0-109 75.5-184.5T380-840q109 0 184.5 75.5T640-580q0 44-14 83t-38 69l252 252-56 56ZM380-400q75 0 127.5-52.5T560-580q0-75-52.5-127.5T380-760q-75 0-127.5 52.5T200-580q0 75 52.5 127.5T380-400Z",
  shuffle: "M560-160v-80h104L537-367l57-57 126 126v-102h80v240H560Zm-344 0-56-56 504-504H560v-80h240v240h-80v-104L216-160Zm151-377L160-744l56-56 207 207-56 56Z",
  volume: "M560-131v-82q90-26 145-100t55-168q0-94-55-168T560-749v-82q124 28 202 125.5T840-481q0 127-78 224.5T560-131ZM120-360v-240h160l200-200v640L280-360H120Zm440 40v-322q47 22 73.5 66t26.5 96q0 51-26.5 94.5T560-320Z",
};
const REPEAT = ["off", "one", "all"];
const SEARCHES = { songs: "search_songs", videos: "search_videos", albums: "search_albums" };

let text = {};
let token = readToken();
let state = null;
let stateAt = 0;
let queue = [];
let queueRevision = null;
let results = null;
let kind = "songs";
let album = null;
let searchId = 0;
let polling = null;
let heldSlider = null;
let dragged = null;
let statusTimer = 0;

class Unauthorized extends Error {}

function readToken() {
  try { return localStorage.getItem(TOKEN_KEY); } catch { return null; }
}

function saveToken(value) {
  token = value;
  try {
    if (value) localStorage.setItem(TOKEN_KEY, value); else localStorage.removeItem(TOKEN_KEY);
  } catch { /* The pairing then lasts until the page closes. */ }
}

async function call(operation, args = {}, signal) {
  const response = await fetch(`/api/v1/${operation}`, {
    method: "POST",
    headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
    body: JSON.stringify(args),
    signal,
  });
  if (response.status === 401) throw new Unauthorized();
  if (!response.ok) throw new Error(`${operation}: ${response.status}`);
  return response.json();
}

function showStatus(message, sticky = false) {
  clearTimeout(statusTimer);
  $("status").textContent = message;
  $("status").hidden = false;
  if (!sticky) statusTimer = setTimeout(() => { $("status").hidden = true; }, 2500);
}

// Commands that return the player state update the page at once instead of waiting for the next poll.
async function run(operation, args) {
  try {
    const result = await call(operation, args);
    if (result.revision) applyState(result);
    return true;
  } catch (error) {
    if (error instanceof Unauthorized) showPairing(); else showStatus(text.failed);
    return false;
  }
}

function showPairing() {
  saveToken(null);
  stopPolling();
  $("remote").hidden = true;
  $("sheet").close();
  $("status").hidden = true;
  $("pairing").hidden = false;
  $("code").value = "";
  ($("name").value ? $("code") : $("name")).focus();
}

function showRemote() {
  $("pairing").hidden = true;
  $("remote").hidden = false;
  startPolling();
}

function stopPolling() {
  polling?.abort();
  polling = null;
}

// The server holds each request until something changes, so this loop is idle while the player is.
async function startPolling() {
  if (polling || document.hidden || !token) return;
  const controller = new AbortController();
  polling = controller;
  let after;
  let offline = false;
  while (!controller.signal.aborted) {
    try {
      const next = await call("player_state", after ? { after } : {}, controller.signal);
      if (controller.signal.aborted) return;
      applyState(next);
      if (next.queue_revision !== queueRevision) {
        const list = await call("get_queue", {}, controller.signal);
        if (dragged) continue;
        queue = list.entries;
        queueRevision = list.queue_revision;
        renderQueue();
      }
      after = next.revision;
      if (offline) $("status").hidden = true;
      offline = false;
    } catch (error) {
      if (controller.signal.aborted) return;
      if (error instanceof Unauthorized) return showPairing();
      offline = true;
      after = undefined;
      showStatus(text.offline, true);
      await new Promise((resolve) => setTimeout(resolve, 3000));
    }
  }
}

function position() {
  if (!state) return 0;
  const moving = state.is_playing && !state.is_loading;
  const elapsed = moving ? (performance.now() - stateAt) / 1000 * state.speed : 0;
  return Math.min(state.position_seconds + elapsed, state.duration_seconds ?? Infinity);
}

function clock(seconds) {
  const whole = Math.floor(seconds);
  const hours = Math.floor(whole / 3600);
  const minutes = Math.floor(whole / 60) % 60;
  const rest = String(whole % 60).padStart(2, "0");
  return hours ? `${hours}:${String(minutes).padStart(2, "0")}:${rest}` : `${minutes}:${rest}`;
}

function artwork(song, size) {
  return song.artwork_url?.replace(/=(w\d+-h\d+|s\d+)/, `=w${size}-h${size}`);
}

function label(element, value) {
  element.setAttribute("aria-label", value);
  element.title = value;
}

function applyState(next) {
  const songChanged = state?.song?.video_id !== next.song?.video_id || !state;
  const entryChanged = state?.entry_id !== next.entry_id;
  state = next;
  stateAt = performance.now();
  const song = next.song;
  if (songChanged) {
    $("song").textContent = $("mini-song").textContent = song?.title ?? text.nothing_playing;
    $("artist").textContent = $("mini-artist").textContent = song?.artists ?? "";
    document.title = song ? `${song.title} · ${song.artists}` : text.app_name;
    for (const [id, size] of [["cover", 544], ["mini-cover", 120]]) {
      const url = song && artwork(song, size);
      $(id).hidden = !url;
      if (url) $(id).src = url; else $(id).removeAttribute("src");
    }
    $("mini").hidden = !song;
  }
  for (const button of [$("play"), $("mini-play")]) {
    setIcon(button, next.is_playing ? "pause" : "play");
    label(button, next.is_playing ? text.pause : text.play);
    button.disabled = !song;
  }
  $("play").classList.toggle("loading", next.is_loading);
  $("previous").disabled = !song;
  $("next").disabled = $("mini-next").disabled = !next.can_skip_next;
  $("shuffle").setAttribute("aria-pressed", next.shuffle);
  $("repeat").setAttribute("aria-pressed", next.repeat !== "off");
  setIcon($("repeat"), next.repeat === "one" ? "repeat_one" : "repeat");
  $("position").max = Math.floor(next.duration_seconds ?? 0);
  $("position").disabled = !next.duration_seconds;
  $("total").textContent = next.duration_seconds ? clock(next.duration_seconds) : "";
  if (heldSlider !== $("volume")) $("volume").value = next.volume;
  fill($("volume"));
  if (entryChanged) renderQueue();
  tick();
}

/** Paints the part of a slider before its handle. */
function fill(input, target = input) {
  target.style.setProperty("--fill", `${Number(input.max) ? input.value / input.max * 100 : 0}%`);
}

function tick() {
  if (heldSlider === $("position")) return;
  const now = position();
  $("position").value = now;
  fill($("position"));
  fill($("position"), $("mini-progress"));
  $("position").setAttribute("aria-valuetext", clock(now));
  $("elapsed").textContent = state?.song ? clock(now) : "";
}

function setIcon(element, name) {
  if (element.dataset.shown === name) return;
  element.dataset.shown = name;
  const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
  svg.setAttribute("viewBox", "0 -960 960 960");
  svg.setAttribute("aria-hidden", "true");
  const path = document.createElementNS("http://www.w3.org/2000/svg", "path");
  path.setAttribute("d", ICONS[name]);
  svg.append(path);
  element.replaceChildren(svg);
}

function icon(name) {
  const element = document.createElement("span");
  element.dataset.icon = name;
  setIcon(element, name);
  return element;
}

function iconButton(name, iconName, action) {
  const button = document.createElement("button");
  button.type = "button";
  button.className = "icon";
  button.dataset.icon = iconName;
  label(button, name);
  setIcon(button, iconName);
  if (action) button.addEventListener("click", action);
  return button;
}

function row(song, action, buttons) {
  const item = document.createElement("li");
  const track = document.createElement("button");
  track.type = "button";
  track.className = "track";
  const url = artwork(song, 120);
  const image = url ? document.createElement("img") : icon("note");
  if (url) {
    image.loading = "lazy";
    image.alt = "";
    image.src = url;
  } else {
    image.className = "blank";
  }
  const words = document.createElement("span");
  const title = document.createElement("b");
  title.textContent = song.title;
  const details = document.createElement("small");
  details.textContent = [song.artists, song.year, song.duration_seconds && clock(song.duration_seconds)].filter(Boolean).join(" · ");
  words.append(title, details);
  if (song.added_by) {
    const by = document.createElement("small");
    by.className = "by";
    by.textContent = text.added_by.replace("%1$s", () => song.added_by);
    words.append(by);
  }
  track.append(image, words);
  track.addEventListener("click", action);
  item.append(track, ...buttons);
  return item;
}

function openSheet(title, note, actions) {
  $("sheet-title").textContent = title;
  $("sheet-note").textContent = note ?? "";
  $("sheet-actions").replaceChildren(...actions.map(({ name, hint, iconName, action }) => {
    const button = document.createElement("button");
    button.type = "button";
    const words = document.createElement("div");
    words.append(name);
    if (hint) {
      const small = document.createElement("small");
      small.textContent = hint;
      words.append(small);
    }
    button.append(icon(iconName), words);
    button.addEventListener("click", () => {
      $("sheet").close();
      action();
    });
    return button;
  }));
  $("sheet").showModal();
}

function placeActions(place) {
  return [
    { name: text.play_next, hint: text.play_next_hint, iconName: "play_next", action: () => place(true) },
    { name: text.add_to_queue, hint: text.add_to_queue_hint, iconName: "add_to_queue", action: () => place(false) },
  ];
}

// Adding never replaces the queue, because other people may have songs in it.
async function add(songs, playNext) {
  const idle = !state?.song;
  const args = { video_ids: songs.map((song) => song.video_id), play_next: playNext, after_added: !playNext };
  if (!await run("add_to_queue", args)) return;
  showStatus(text.added);
  if (idle) run("playback_control", { action: "resume" });
}

/** With nothing playing there is no order to choose, so the songs start at once. */
function chooseAdd(title, songs) {
  if (!state?.song) return add(songs, false);
  const queued = songs.length === 1 && sections().some(({ entries }) => entries.some((entry) => entry.video_id === songs[0].video_id));
  openSheet(title, queued ? text.already_queued : "", placeActions((playNext) => add(songs, playNext)));
}

function selectTab(tab) {
  $("remote").dataset.tab = tab;
  for (const button of $("nav").children) {
    if (button.dataset.tab === tab) button.setAttribute("aria-current", "page"); else button.removeAttribute("aria-current");
  }
  scrollTo(0, 0);
}

function renderResults() {
  const items = album?.songs ?? results ?? [];
  $("kinds").hidden = album !== null;
  for (const button of $("kinds").children) button.setAttribute("aria-pressed", button.dataset.kind === kind);
  $("album").hidden = !album;
  $("album-add").disabled = !album?.songs.length;
  $("album-title").textContent = album?.album.title ?? "";
  $("album-artist").textContent = album?.album.artists ?? "";
  $("search-empty").hidden = items.length > 0;
  $("search-empty").textContent = results ? text.no_results : text.search_empty;
  $("results").replaceChildren(...items.map(resultRow));
}

function resultRow(song) {
  if (song.album_id) return row(song, () => openAlbum(song), []);
  const choose = () => chooseAdd(song.title, [song]);
  return row(song, choose, [iconButton(text.add_to_queue, "add", choose)]);
}

/** The queue in the order it plays: this song, what people added, Metrolist's own songs. Songs that already played come last. */
function sections() {
  const current = queue.findIndex((entry) => entry.entry_id === state?.entry_id);
  const upcoming = queue.slice(current + 1);
  const own = upcoming.findIndex((entry) => !entry.user_added);
  const split = own < 0 ? upcoming.length : own;
  return [
    { name: text.now_playing, entries: queue.slice(Math.max(current, 0), current + 1) },
    { name: text.queue_added, entries: upcoming.slice(0, split), sortable: true },
    { name: text.queue_own, entries: upcoming.slice(split), sortable: true },
    { name: text.queue_played, entries: queue.slice(0, Math.max(current, 0)) },
  ].filter(({ entries }) => entries.length);
}

function renderQueue() {
  if (dragged) return;
  $("queue-empty").hidden = queue.length > 0;
  $("queue").replaceChildren(...sections().flatMap(({ name, entries, sortable }) => {
    const heading = document.createElement("h2");
    heading.textContent = name;
    const list = document.createElement("ol");
    list.className = "list";
    list.append(...entries.map((entry) => queueRow(entry, sortable)));
    return [heading, list];
  }));
}

function queueRow(entry, sortable) {
  const current = entry.entry_id === state?.entry_id;
  const menu = () => openSheet(entry.title, entry.artists, [
    ...(current ? [] : [
      { name: text.play, iconName: "play", action: () => run("play_queue_entry", { entry_id: entry.entry_id }) },
      ...placeActions((playNext) => run("move_up_in_queue", { entry_id: entry.entry_id, play_next: playNext })),
    ]),
    { name: text.remove, iconName: "remove", action: () => run("remove_from_queue", { entry_id: entry.entry_id }) },
  ]);
  const item = row(entry, menu, [iconButton(text.more_options, "more", menu)]);
  item.dataset.entry = entry.entry_id;
  if (current) {
    item.className = "current";
    item.setAttribute("aria-current", "true");
  }
  if (!sortable) return item;
  const handle = iconButton(text.reorder, "handle");
  handle.classList.add("handle");
  item.append(handle);
  handle.addEventListener("pointerdown", (event) => startDrag(event, item, handle));
  handle.addEventListener("keydown", (event) => {
    const step = { ArrowUp: -1, ArrowDown: 1 }[event.key];
    if (!step) return;
    event.preventDefault();
    const rows = sortableRows();
    const neighbour = rows[rows.indexOf(item) + step];
    if (neighbour) move(item, neighbour).then(() => document.querySelector(`[data-entry="${entry.entry_id}"] .handle`)?.focus());
  });
  return item;
}

function sortableRows() {
  return [...$("queue").querySelectorAll("li:has(.handle)")];
}

async function move(item, target) {
  const rows = sortableRows();
  if (rows.indexOf(item) < rows.indexOf(target)) target.after(item); else target.before(item);
  const moved = await run("move_in_queue", { entry_id: item.dataset.entry, target_entry_id: target.dataset.entry });
  if (!moved) renderQueue();
}

function startDrag(event, item, handle) {
  if (event.button !== 0) return;
  event.preventDefault();
  handle.setPointerCapture(event.pointerId);
  dragged = item;
  let target = null;
  let pointerY = event.clientY;
  item.classList.add("dragging");
  const update = () => {
    const box = $("queue").getBoundingClientRect();
    const row = document.elementFromPoint(box.left + box.width / 2, pointerY)?.closest("#queue li");
    const next = row?.querySelector(".handle") ? row : null;
    if (next === target) return;
    target?.classList.remove("target");
    target = next === item ? null : next;
    target?.classList.add("target");
  };
  const scroll = setInterval(() => {
    // On phones the bottom edge lies above the mini player and the navigation bar.
    const bottom = innerHeight - 70 - ($("mini").offsetHeight && $("mini").offsetHeight + $("nav").offsetHeight);
    // Only in the direction of the drag, so picking up a song near an edge does not scroll.
    const step = pointerY < Math.min(70, event.clientY) ? -12 : pointerY > Math.max(bottom, event.clientY) ? 12 : 0;
    if (step) {
      scrollBy(0, step);
      update();
    }
  }, 16);
  const onMove = (moveEvent) => {
    pointerY = moveEvent.clientY;
    update();
  };
  const finish = (endEvent) => {
    clearInterval(scroll);
    handle.removeEventListener("pointermove", onMove);
    handle.removeEventListener("pointerup", finish);
    handle.removeEventListener("pointercancel", finish);
    item.classList.remove("dragging");
    target?.classList.remove("target");
    dragged = null;
    if (target && endEvent.type === "pointerup" && target.isConnected) move(item, target); else renderQueue();
  };
  handle.addEventListener("pointermove", onMove);
  handle.addEventListener("pointerup", finish);
  handle.addEventListener("pointercancel", finish);
}

async function openAlbum(item) {
  const id = ++searchId;
  try {
    const found = await call("get_album", { album_id: item.album_id });
    if (id !== searchId) return;
    album = found;
    renderResults();
    scrollTo(0, 0);
    $("back").focus({ preventScroll: true });
  } catch (error) {
    if (id !== searchId) return;
    if (error instanceof Unauthorized) showPairing(); else showStatus(text.failed);
  }
}

async function search() {
  const query = $("query").value.trim();
  const id = ++searchId;
  if (!query) {
    album = null;
    results = null;
    renderResults();
    return;
  }
  try {
    const found = await call(SEARCHES[kind], { query, limit: 30 });
    if (id !== searchId) return;
    results = found;
    album = null;
    renderResults();
  } catch (error) {
    if (id !== searchId) return;
    if (error instanceof Unauthorized) showPairing(); else showStatus(text.failed);
  }
}

function slider(element, onInput, onCommit) {
  const hold = () => { heldSlider = element; };
  element.addEventListener("pointerdown", hold);
  element.addEventListener("input", () => {
    hold();
    fill(element);
    onInput?.();
  });
  element.addEventListener("change", async () => {
    await onCommit(Number(element.value));
    if (heldSlider === element) heldSlider = null;
  });
  const release = () => { if (heldSlider === element) heldSlider = null; };
  // A press that changes nothing fires no change event.
  element.addEventListener("pointerup", () => setTimeout(release, 400));
  element.addEventListener("pointercancel", release);
}

function bind() {
  for (const button of [$("play"), $("mini-play")]) {
    button.addEventListener("click", async () => {
      if (await run("playback_control", { action: state?.is_playing ? "pause" : "resume" })) refresh();
    });
  }
  for (const button of [$("next"), $("mini-next")]) {
    button.addEventListener("click", () => run("playback_control", { action: "next" }));
  }
  $("mini-open").addEventListener("click", () => selectTab("player"));
  for (const button of $("nav").children) button.addEventListener("click", () => selectTab(button.dataset.tab));
  $("sheet").addEventListener("click", (event) => { if (event.target === $("sheet")) $("sheet").close(); });
  $("previous").addEventListener("click", () => run("playback_control", { action: "previous" }));
  $("shuffle").addEventListener("click", () => run("set_shuffle", { enabled: !state?.shuffle }));
  $("repeat").addEventListener("click", () => {
    run("set_repeat", { mode: REPEAT[(REPEAT.indexOf(state?.repeat) + 1) % REPEAT.length] });
  });
  slider(
    $("position"),
    () => { $("elapsed").textContent = clock($("position").value); },
    (value) => run("seek", { position_seconds: value }),
  );
  slider($("volume"), null, (value) => run("set_volume", { volume: value }));

  let typing = 0;
  $("query").addEventListener("input", () => {
    $("clear").hidden = !$("query").value;
    clearTimeout(typing);
    typing = setTimeout(search, 350);
  });
  $("search").addEventListener("submit", (event) => {
    event.preventDefault();
    clearTimeout(typing);
    search();
  });
  $("clear").addEventListener("click", () => {
    $("query").value = "";
    $("clear").hidden = true;
    clearTimeout(typing);
    search();
    $("query").focus();
  });

  $("kinds").addEventListener("click", (event) => {
    const next = event.target.closest("button")?.dataset.kind;
    if (!next || next === kind) return;
    kind = next;
    results = null;
    renderResults();
    $("search-empty").hidden = $("query").value.trim() !== "";
    clearTimeout(typing);
    search();
  });
  $("back").addEventListener("click", () => {
    album = null;
    renderResults();
  });
  $("album-add").addEventListener("click", () => chooseAdd(album.album.title, album.songs));

  $("pairing").addEventListener("submit", async (event) => {
    event.preventDefault();
    $("pairing-error").textContent = "";
    try {
      const response = await fetch("/web/pair", {
        method: "POST",
        headers: { Authorization: `Pairing ${$("code").value}`, "Content-Type": "application/json" },
        body: JSON.stringify({ name: $("name").value }),
      });
      if (!response.ok) throw new Error(response.status === 401 ? text.pairing_failed : text.failed);
      saveToken((await response.json()).token);
      showRemote();
    } catch (error) {
      $("pairing-error").textContent = error instanceof TypeError ? text.offline : error.message;
      $("code").select();
    }
  });

  document.addEventListener("keydown", (event) => {
    if (event.key !== " " || $("remote").hidden || event.target.closest("button, input, dialog")) return;
    event.preventDefault();
    $("play").click();
  });
  // Browsers throttle hidden pages, and a hidden remote has nothing to show, so it stops asking.
  document.addEventListener("visibilitychange", () => (document.hidden ? stopPolling() : startPolling()));
  for (const cover of [$("cover"), $("mini-cover")]) cover.addEventListener("error", () => { cover.hidden = true; });
  setInterval(tick, 500);
}

async function refresh() {
  try { applyState(await call("player_state")); } catch { /* The polling loop reports connection problems. */ }
}

async function start() {
  text = await (await fetch("/web/strings.json")).json();
  document.documentElement.lang = text.lang;
  document.querySelectorAll("[data-text]").forEach((element) => { element.textContent = text[element.dataset.text]; });
  document.querySelectorAll("[data-label]").forEach((element) => label(element, text[element.dataset.label]));
  document.querySelectorAll("[data-placeholder]").forEach((element) => { element.placeholder = text[element.dataset.placeholder]; });
  document.querySelectorAll("[data-icon]").forEach((element) => setIcon(element, element.dataset.icon));
  document.querySelectorAll("section, nav, #kinds").forEach((element) => element.removeAttribute("title"));
  renderResults();
  selectTab("search");
  bind();
  if (token) showRemote(); else showPairing();
}

start();
