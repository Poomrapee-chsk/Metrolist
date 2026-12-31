"use strict";

const $ = (id) => document.getElementById(id);
const TOKEN_KEY = "metrolist-web-remote-token";
const PLAY = "M7 4v16l13-8z";
const PAUSE = "M6 4h4v16H6zM14 4h4v16h-4z";
const ICONS = {
  next: "M4 7h10M4 12h10M4 17h6M15 14v6l5-3z",
  add: "M4 7h16M4 12h10M4 17h8M18 14v6M15 17h6",
  remove: "M6 6l12 12M18 6L6 18",
  handle: "M5 9h14M5 15h14",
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
        if (!results) renderList();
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
    $("song").textContent = song?.title ?? text.nothing_playing;
    $("artist").textContent = song?.artists ?? "";
    document.title = song ? `${song.title} · ${song.artists}` : text.app_name;
    const url = song && artwork(song, 544);
    $("cover").hidden = !url;
    if (url) $("cover").src = url; else $("cover").removeAttribute("src");
  }
  $("play-shape").setAttribute("d", next.is_playing ? PAUSE : PLAY);
  $("play").classList.toggle("loading", next.is_loading);
  label($("play"), next.is_playing ? text.pause : text.play);
  $("play").disabled = $("previous").disabled = !song;
  $("next").disabled = !next.can_skip_next;
  $("shuffle").setAttribute("aria-pressed", next.shuffle);
  $("repeat").setAttribute("aria-pressed", next.repeat !== "off");
  $("repeat-one").hidden = next.repeat !== "one";
  $("position").max = Math.floor(next.duration_seconds ?? 0);
  $("position").disabled = !next.duration_seconds;
  $("total").textContent = next.duration_seconds ? clock(next.duration_seconds) : "";
  if (heldSlider !== $("volume")) $("volume").value = next.volume;
  if (entryChanged && !results) markCurrent();
  tick();
}

function tick() {
  if (heldSlider === $("position")) return;
  const now = position();
  $("position").value = now;
  $("position").setAttribute("aria-valuetext", clock(now));
  $("elapsed").textContent = state?.song ? clock(now) : "";
}

function iconButton(name, icon, action) {
  const button = document.createElement("button");
  button.className = "icon";
  label(button, name);
  const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
  svg.setAttribute("viewBox", "0 0 24 24");
  const path = document.createElementNS("http://www.w3.org/2000/svg", "path");
  path.setAttribute("d", icon);
  svg.append(path);
  button.append(svg);
  if (action) button.addEventListener("click", action);
  return button;
}

function row(song, action, buttons) {
  const item = document.createElement("li");
  const track = document.createElement("button");
  track.className = "track";
  const url = artwork(song, 120);
  const image = document.createElement(url ? "img" : "div");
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
  const facts = [song.artists, song.year, song.duration_seconds && clock(song.duration_seconds)];
  if (song.added_by) facts.unshift(text.added_by.replace("%1$s", () => song.added_by));
  details.textContent = facts.filter(Boolean).join(" · ");
  words.append(title, details);
  track.append(image, words);
  track.addEventListener("click", action);
  item.append(track, ...buttons);
  return item;
}

// Adding never replaces the queue, because other people may have songs in it.
async function add(songs, playNext) {
  const idle = !state?.song;
  if (!await run("add_to_queue", { video_ids: songs.map((song) => song.video_id), play_next: playNext })) return;
  showStatus(text.added);
  if (idle) run("playback_control", { action: "resume" });
}

function addButtons(songs) {
  return [
    iconButton(text.play_next, ICONS.next, () => add(songs, true)),
    iconButton(text.add_to_queue, ICONS.add, () => add(songs, false)),
  ];
}

function renderList() {
  const showingResults = results !== null;
  $("kinds").hidden = !showingResults || album !== null;
  for (const button of $("kinds").children) button.setAttribute("aria-pressed", button.dataset.kind === kind);
  $("back").hidden = $("album-actions").hidden = !album;
  $("album-actions").replaceChildren(...(album?.songs.length ? addButtons(album.songs) : []));
  $("list-title").textContent = album ? `${album.album.title} · ${album.album.artists}` : showingResults ? text[kind] : text.queue;
  const items = album?.songs ?? results ?? queue;
  $("empty").hidden = items.length > 0;
  $("empty").textContent = showingResults ? text.no_results : text.queue_empty;
  $("list").replaceChildren(...items.map((song) => (showingResults ? resultRow(song) : queueRow(song))));
  if (!showingResults) markCurrent();
}

function resultRow(song) {
  if (song.album_id) return row(song, () => openAlbum(song), []);
  return row(song, () => add([song], false), addButtons([song]));
}

function queueRow(entry) {
  const handle = iconButton(text.reorder, ICONS.handle);
  handle.classList.add("handle");
  const item = row(entry, () => run("play_queue_entry", { entry_id: entry.entry_id }), [
    iconButton(text.remove, ICONS.remove, () => run("remove_from_queue", { entry_id: entry.entry_id })),
    handle,
  ]);
  item.dataset.entry = entry.entry_id;
  handle.addEventListener("pointerdown", (event) => startDrag(event, item, handle));
  handle.addEventListener("keydown", (event) => {
    const step = { ArrowUp: "previousElementSibling", ArrowDown: "nextElementSibling" }[event.key];
    if (!step) return;
    event.preventDefault();
    const neighbour = item[step];
    if (neighbour) move(item, neighbour).then(() => handle.focus());
  });
  return item;
}

function markCurrent() {
  for (const item of $("list").children) {
    const current = item.dataset.entry === state?.entry_id;
    item.classList.toggle("current", current);
    if (current) item.setAttribute("aria-current", "true"); else item.removeAttribute("aria-current");
  }
}

async function move(item, target) {
  const order = [...$("list").children];
  if (order.indexOf(item) < order.indexOf(target)) target.after(item); else target.before(item);
  const moved = await run("move_in_queue", { entry_id: item.dataset.entry, target_entry_id: target.dataset.entry });
  if (!moved) renderList();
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
    const box = $("list").getBoundingClientRect();
    const next = document.elementFromPoint(box.left + box.width / 2, pointerY)?.closest("#list li") ?? null;
    if (next === target) return;
    target?.classList.remove("target");
    target = next === item ? null : next;
    target?.classList.add("target");
  };
  const scroll = setInterval(() => {
    const edge = 70;
    const step = pointerY < edge ? -12 : pointerY > innerHeight - edge ? 12 : 0;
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
    if (target && endEvent.type === "pointerup" && target.isConnected) move(item, target);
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
    renderList();
    $("back").focus();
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
    if (results) {
      results = null;
      renderList();
    }
    return;
  }
  try {
    const found = await call(SEARCHES[kind], { query, limit: 30 });
    if (id !== searchId) return;
    results = found;
    album = null;
    renderList();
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
  $("play").addEventListener("click", async () => {
    if (await run("playback_control", { action: state?.is_playing ? "pause" : "resume" })) refresh();
  });
  $("next").addEventListener("click", () => run("playback_control", { action: "next" }));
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
    const next = event.target.dataset.kind;
    if (!next || next === kind) return;
    kind = next;
    results = [];
    renderList();
    $("empty").hidden = true;
    clearTimeout(typing);
    search();
  });
  $("back").addEventListener("click", () => {
    album = null;
    renderList();
  });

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
    if (event.key !== " " || $("remote").hidden || event.target.closest("button, input")) return;
    event.preventDefault();
    $("play").click();
  });
  // Browsers throttle hidden pages, and a hidden remote has nothing to show, so it stops asking.
  document.addEventListener("visibilitychange", () => (document.hidden ? stopPolling() : startPolling()));
  $("cover").addEventListener("error", () => { $("cover").hidden = true; });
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
  $("player").removeAttribute("title");
  renderList();
  bind();
  if (token) showRemote(); else showPairing();
}

start();
