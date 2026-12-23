// Runs in each page the model's browser opens, and in the frames inside it. The app sends one command
// at a time (look, article, quiet, click, type, fill, scroll) and gets back what happened. Each action is outlined
// on the page for a moment, so the person watching sees what the model is doing.
"use strict";

const CLICKABLE = "a[href], button, input:not([type=hidden]), textarea, select, summary, " +
  "[role=button], [role=link], [role=checkbox], [role=radio], [role=switch], [role=tab], [role=menuitem], [role=option], " +
  "[contenteditable=''], [contenteditable=true], [onclick], [tabindex='0']";
const FIELD = "input:not([type=checkbox], [type=radio], [type=submit], [type=button], [type=reset], [type=image]), textarea, select, " +
  "[contenteditable=''], [contenteditable=true]";
const UNREAD = "script, style, noscript, template, svg, canvas, iframe, object, head";
const INLINE = "a, span, b, i, em, strong, small, code, abbr, time, sub, sup, label, u, s, mark, kbd, font, bdi, img, button, input, select";
/** How many screens below this one a part of the page may reach. */
const SCREENS = 10;

/** The things numbered in the last description; the first has the number [first]. */
let numbered = [];
let first = 1;
/** How far the last description read, by what scrolls (the window or an inner area), in its own scroll distance. */
let readTo = new Map();

const tidy = (text, most) => String(text || "").trim().replace(/\s+/g, " ").slice(0, most);

/** An inner area with its own scroll bar (a chat pane, a side list, a long dropdown). */
const scrolls = (el) => {
  if (el.scrollHeight <= el.clientHeight + 20 || !el.clientHeight) return false; // cheap check first; most elements stop here
  const overflow = getComputedStyle(el).overflowY;
  return overflow === "auto" || overflow === "scroll";
};

/** An inner area that takes up most of the screen is the page itself, in apps built that way. */
const main = (el) => el.clientHeight > innerHeight * 0.5 && el.clientWidth > innerWidth * 0.6;

/** Fields that held a password at some time: a page can show one as plain text later. */
const passwords = new WeakSet();
const secret = (el) => {
  if (el.type === "password") passwords.add(el);
  return passwords.has(el) || /password|one-time-code|^cc-| cc-/.test(el.getAttribute("autocomplete") || "");
};
addEventListener("focusin", (event) => secret(event.composedPath()[0]), true);

/** A field's name, as the page shows it. */
const named = (el) => tidy((el.labels && el.labels[0] && el.labels[0].innerText) || el.getAttribute("aria-label") || el.placeholder || el.title || el.name, 60);

/** What a field holds, for the model and the chat. What the person keeps secret never leaves the page. */
const held = (el) => {
  if (secret(el)) return el.value ? "(filled in, hidden)" : "";
  if (el.selectedOptions) return [...el.selectedOptions].map((option) => tidy(option.text, 60)).join(", ");
  return tidy(el.isContentEditable ? el.innerText : el.value, 200);
};

/** What to call an element: a field by its name, anything else by its words. */
const label = (el) => {
  if (el.matches(FIELD) || /^(checkbox|radio)$/.test(el.type)) return named(el);
  const picture = el.querySelector("img[alt]");
  return tidy((el.innerText || "").slice(0, 300) || (el.tagName === "INPUT" && el.value) || named(el) || (picture && picture.alt), 80);
};

/** The states of an element worth telling. */
const states = (el) => {
  const aria = (name, on, off) => ({ true: [on], false: off ? [off] : [] })[el.getAttribute("aria-" + name)] || [];
  return [
    ...(/^(checkbox|radio)$/.test(el.type) ? [el.checked ? "on" : "off"] : aria("checked", "on", "off")),
    ...aria("selected", "selected"), ...aria("pressed", "on", "off"), ...aria("expanded", "open", "closed"),
    ...(el.disabled ? ["disabled"] : []),
  ].map((word) => ", " + word).join("");
};

const kind = (el) => {
  const role = el.getAttribute("role");
  if (el.tagName === "SELECT") return "choice";
  if (el.matches(FIELD)) return el.type === "file" ? "file field" : "field";
  if (/^(checkbox|radio)$/.test(el.type)) return el.type;
  return role && /^(checkbox|radio|switch|tab|menuitem|option)$/.test(role) ? role : el.tagName === "A" ? "link" : "button";
};

/** One field in a line: its number, name and what it holds, and what a choice offers. */
function field(el, n) {
  const offers = el.tagName === "SELECT" ? " of: " + [...el.options].slice(0, 20).map((option) => tidy(option.text, 40)).join(" / ") : "";
  return " [" + n + " " + kind(el) + states(el) + ": " + named(el) + " = \"" + held(el) + "\"" + offers + "] ";
}

/**
 * The page from the top of the screen down, as the model reads it: its words in reading order, with
 * everything to click or type in numbered where it stands. It stops after about [most] characters, a
 * line at a time whatever the columns, and notes how far it came, so that scrolling down goes on from there.
 */
function read(most) {
  numbered = [];
  readTo = new Map();
  const deepest = innerHeight * SCREENS;
  const areas = [];

  /** Adds [el]'s pieces, {y, text} in reading order, to [out]. Only what is between [top] and [bottom] of the screen counts. */
  function walk(el, out, top, bottom) {
    if (el.matches(UNREAD)) return;
    if (!el.checkVisibility({ visibilityProperty: true })) {
      if (getComputedStyle(el).display === "contents") within(el, out, top, bottom);
      return;
    }
    const box = el.getBoundingClientRect();
    if (box.width && box.height && (box.bottom <= top || box.top >= bottom || box.right <= 0)) return;
    if (!box.height && getComputedStyle(el).overflowY === "hidden") return; // a folded menu
    const y = Math.max(box.top, top);
    if (el.tagName === "IMG") {
      if (el.alt) out.push({ y, text: " (picture: " + tidy(el.alt, 80) + ") " });
      return;
    }
    const apart = el.matches(INLINE) && getComputedStyle(el).display.startsWith("inline") ? "" : "\n";
    const click = el.matches(CLICKABLE);
    if (click && el.matches(FIELD)) {
      out.push({ y, text: field(el, number(el)) });
    } else if (click) {
      const n = number(el);
      const inside = [];
      within(el, inside, top, bottom);
      const words = inside.map((piece) => piece.text).join("").replace(/\s+/g, " ").trim() || label(el);
      out.push({ y, text: apart + " [" + n + " " + kind(el) + states(el) + ": " + words + "] " + apart });
    } else if (el !== document.body && el !== document.scrollingElement && scrolls(el)) {
      areas.push(el);
      const deep = main(el);
      out.push({ y, text: "\n[" + number(el) + " scrollable area" + (deep ? "" : " " + named(el)) + "]\n" });
      within(el, out, Math.max(top, box.top), deep ? bottom : Math.min(bottom, box.bottom));
      out.push({ y, text: "\n" });
    } else {
      const start = /^H[1-6]$/.test(el.tagName) ? "\n# " : el.tagName === "LI" ? "\n- " : /^T[DH]$/.test(el.tagName) ? " | " : apart;
      if (start) out.push({ y, text: start });
      within(el, out, top, bottom);
      if (apart) out.push({ y, text: el.tagName === "TD" || el.tagName === "TH" ? " " : apart });
    }
  }

  /** What is inside [el]: a component's own content where it has one, and what a slot shows. */
  function within(el, out, top, bottom) {
    const root = el.openOrClosedShadowRoot || el.shadowRoot;
    const slotted = el.tagName === "SLOT" ? el.assignedNodes() : [];
    for (const node of slotted.length ? slotted : (root || el).childNodes) {
      if (node.nodeType === Node.ELEMENT_NODE) walk(node, out, top, bottom);
      else if (node.nodeType === Node.TEXT_NODE) words(node, out, top, bottom);
    }
  }

  /** A text, in pieces of a few lines each, so that a long one can start and stop in the middle. */
  function words(node, out, top, bottom) {
    const text = node.data.replace(/\s+/g, " ");
    if (text === " " || !text) { if (text) out.push({ y: -Infinity, text }); return; }
    const range = document.createRange();
    range.selectNodeContents(node);
    const box = range.getBoundingClientRect();
    if (!box.height || box.bottom <= top || box.top >= bottom) return;
    for (let at = 0; at < text.length; at += 200) {
      const y = box.top + (box.height * at) / text.length;
      if (y + (box.height * 200) / text.length > top && y < bottom) out.push({ y, text: text.slice(at, at + 200) });
    }
  }

  const number = (el) => first - 1 + numbered.push(el);

  const pieces = [];
  if (document.body) walk(document.body, pieces, 0, deepest);

  // The words that fit, counted from the top of the screen down; -Infinity marks a mere space.
  let end = deepest;
  let length = 0;
  for (const piece of [...pieces].sort((a, b) => a.y - b.y)) {
    length += piece.text.trim().length + 1;
    if (length > most && piece.y > 0) { end = piece.y; break; }
  }
  readTo.set(window, scrollY + end);
  areas.forEach((el) => readTo.set(el, el.scrollTop + Math.min(end, main(el) ? Infinity : el.getBoundingClientRect().bottom) - el.getBoundingClientRect().top));
  return pieces.filter((piece) => piece.y < end || piece.y === -Infinity).map((piece) => piece.text).join("")
    .replace(/[ \t]+/g, " ").replace(/ ?\n[ \n]*/g, "\n").replace(/\n-(?=\n)/g, "").trim().slice(0, most * 1.5);
}

/** What the page scrolls by: the window, or the one inner area that takes its place in apps built that way. */
function scrollerOfPage() {
  if (document.scrollingElement && document.scrollingElement.scrollHeight > innerHeight + 20) return window;
  return [...readTo.keys()].find((el) => el !== window && main(el)) || window;
}

const place = (target) => target === window
  ? { now: scrollY, height: innerHeight, full: document.documentElement.scrollHeight }
  : { now: target.scrollTop, height: target.clientHeight, full: target.scrollHeight };

/** The page as the model reads it: its address, title and words from here on, and where that is. */
function look({ from = 1, most = 8000 }) {
  first = from;
  const page = read(most);
  const target = scrollerOfPage();
  const { now, full } = place(target);
  const end = Math.min(readTo.get(target) || full, full);
  const percent = (y) => Math.round((100 * y) / Math.max(full, 1));
  return {
    url: location.href,
    title: document.title,
    part: percent(now) + "% to " + percent(end) + "% of the page" + (end >= full - 2 ? ", its end" : ". Scroll down for what comes next"),
    page,
    count: numbered.length,
  };
}

/** A frame inside the page, when it is large enough to matter and has something in it. */
function frame({ from, most }) {
  if (innerWidth < 120 || innerHeight < 40) return { page: "", count: 0 };
  first = from;
  const page = read(most);
  return { page, count: numbered.length, host: location.host };
}

/** Whether the page shows that it is still working. */
const working = () => [...document.querySelectorAll("[aria-busy=true], [role=progressbar], progress")].some((el) => el.checkVisibility({ visibilityProperty: true }));

/** Waits until the page has stopped changing for a moment. One that says it is loading, or is nearly empty, gets longer. */
async function quiet() {
  const start = performance.now();
  let changed = start;
  const watch = new MutationObserver(() => { changed = performance.now(); });
  if (document.body) watch.observe(document.body, { childList: true, characterData: true, subtree: true });
  const patience = () => (working() ? 4000 : document.body && document.body.innerText.trim().length < 100 ? 1000 : 0);
  try {
    while (performance.now() - start < 4000) {
      await new Promise((go) => setTimeout(go, 50));
      if (performance.now() - changed >= 200 && performance.now() - start >= patience()) break;
    }
  } finally { watch.disconnect(); }
  return {};
}

/** Outlines an element with a short word, so a person watching sees the action. */
function mark(el, verb) {
  const now = el.getBoundingClientRect();
  if (now.top < 0 || now.bottom > innerHeight) el.scrollIntoView({ block: "center" });
  const at = el.getBoundingClientRect();
  const box = document.createElement("div");
  Object.assign(box.style, {
    position: "fixed", left: at.left - 4 + "px", top: at.top - 4 + "px", width: at.width + 8 + "px", height: at.height + 8 + "px",
    border: "3px solid #3D6B5E", borderRadius: "10px", background: "rgba(61,107,94,.15)",
    zIndex: 2147483647, pointerEvents: "none", transition: "opacity .6s",
  });
  const tag = document.createElement("div");
  tag.textContent = verb;
  Object.assign(tag.style, {
    position: "absolute", top: "-28px", left: "0", background: "#3D6B5E", color: "#fff",
    font: "600 12px sans-serif", padding: "4px 10px", borderRadius: "12px", whiteSpace: "nowrap",
  });
  box.appendChild(tag);
  document.documentElement.appendChild(box);
  setTimeout(() => { box.style.opacity = "0"; setTimeout(() => box.remove(), 700); }, 1500);
}

/** A short floating note, for actions on the whole page (there is no one element to outline). */
function toast(text) {
  const note = document.createElement("div");
  note.textContent = text;
  Object.assign(note.style, {
    position: "fixed", right: "12px", top: "50%", background: "#3D6B5E", color: "#fff",
    font: "600 13px sans-serif", padding: "6px 12px", borderRadius: "14px",
    zIndex: 2147483647, pointerEvents: "none", transition: "opacity .6s",
  });
  document.documentElement.appendChild(note);
  setTimeout(() => { note.style.opacity = "0"; setTimeout(() => note.remove(), 700); }, 1200);
}

/** The element itself if it scrolls, or the nearest area around it that does. */
function scroller(el) {
  for (let at = el; at && at !== document.body && at !== document.documentElement; at = at.parentElement) {
    if (scrolls(at)) return at;
  }
  return null;
}

function element(n) {
  const el = numbered[n - first];
  if (!el || !el.isConnected) throw new Error("There is no element " + n + " on the page now. Look at the page again.");
  return el;
}

/** Sets a field's value the way typing would, so pages built with frameworks notice it. A choice takes one of the words it offers. */
function put(el, text) {
  if (!el.matches(FIELD) || el.type === "file") throw new Error("“" + label(el) + "” is not a field to type in.");
  if (el.disabled || el.readOnly) throw new Error("“" + label(el) + "” can't be changed.");
  if (el.tagName === "SELECT") {
    const same = (a) => tidy(a, 200).toLowerCase() === tidy(text, 200).toLowerCase();
    const option = [...el.options].find((o) => same(o.text) || same(o.value));
    if (!option) throw new Error("“" + label(el) + "” offers only: " + [...el.options].slice(0, 60).map((o) => tidy(o.text, 40)).join(" / "));
    option.selected = true;
    return;
  }
  if (el.isContentEditable) { el.textContent = text; return; }
  const setter = Object.getOwnPropertyDescriptor(Object.getPrototypeOf(el.wrappedJSObject || el), "value");
  if (setter && setter.set) setter.set.call(el.wrappedJSObject || el, text); else el.value = text;
}

/** What is filled into a form (or one field outside of any), a line each, for the person to check. Passwords stay hidden. */
function filled(fields) {
  const lines = fields.map((el) => {
    if (el.matches("[type=checkbox], [type=radio]") && !el.checked) return "";
    const text = secret(el) ? el.value && "••••" : el.type === "checkbox" ? "yes" : held(el);
    return text && (named(el) ? named(el) + ": " : "") + text;
  }).filter(Boolean);
  return lines.slice(0, 12).join("\n") + (lines.length > 12 ? "\nand " + (lines.length - 12) + " more" : "");
}

/** One field that asks for words to look for. */
const searches = (fields) => {
  const typed = fields.filter((el) => !el.matches("select, [type=checkbox], [type=radio]"));
  const el = typed[0];
  return typed.length === 1 && el.type !== "password" && (el.type === "search" || el.enterKeyHint === "search" || !!el.closest("[role=search]") ||
    el.getAttribute("role") === "searchbox" || /^(q|query|s|search.*|keywords?)$/i.test(el.name || "") || /search/i.test(named(el)));
};

/**
 * What to ask the person before a form (or [el], a field outside of any) is sent; null when it may go:
 * it only searches, or they allowed all forms, or this one with exactly what is in it now.
 */
function askFirst(form, el, granted) {
  const fields = form ? [...form.elements].filter((f) => f.matches("input, textarea, select") && !f.matches("[type=hidden], [type=submit], [type=button], [type=reset], [type=image]")) : [el];
  if (granted.forms || searches(fields)) return null;
  const host = new URL((form && form.getAttribute("action")) || location.href, location.href).host;
  const text = filled(fields);
  const key = host + "\n" + text;
  return granted.form === key ? null : { ask: { host, form: text, key } };
}

/** Does [act], holding back any form it would send that the person must see first; returns what to ask them, or null. */
function holding(granted, act) {
  let held = null;
  const guard = (event) => {
    const ask = askFirst(event.target, null, granted);
    if (!ask) return;
    event.preventDefault();
    event.stopImmediatePropagation();
    held = ask;
  };
  addEventListener("submit", guard, true);
  try { act(); } finally { removeEventListener("submit", guard, true); }
  return held;
}

/** Types [text] into [el], as a person would. */
function type(el, text) {
  mark(el, "Typing");
  el.focus({ preventScroll: true });
  put(el, String(text));
  el.dispatchEvent(new Event("input", { bubbles: true }));
  el.dispatchEvent(new Event("change", { bubbles: true }));
}

/** Presses Enter in [el] and sends its form; what must be asked first, or null once it is sent. */
function send(el, granted) {
  const ask = askFirst(el.form, el, granted);
  if (ask) return ask;
  const key = { key: "Enter", code: "Enter", keyCode: 13, which: 13, bubbles: true };
  return holding(granted, () => {
    const pressed = el.dispatchEvent(new KeyboardEvent("keydown", { ...key, cancelable: true }));
    el.dispatchEvent(new KeyboardEvent("keyup", key));
    if (el.form && pressed) el.form.requestSubmit();
  });
}

/**
 * The words of the page's main text alone, [most] letters of them [from] a given one on: the largest
 * article where most of the page is in one, else its main part, else all of it.
 */
function article({ from = 0, most = 12000 }) {
  const words = (el) => (el ? el.innerText.trim() : "");
  const largest = (what) => [...document.querySelectorAll(what)].map(words).reduce((a, b) => (b.length > a.length ? b : a), "");
  const all = words(document.body);
  const body = largest("main, [role=main]") || all;
  const single = largest("article");
  const text = (single.length > body.length * 0.5 ? single : body).replace(/[ \t]+/g, " ").replace(/\s*\n\s*/g, "\n");
  const start = Math.max(0, Math.min(Number(from) || 0, text.length));
  const end = Math.min(text.length, start + most);
  return { url: location.href, title: document.title, part: "letters " + start + " to " + end + " of " + text.length + (end < text.length ? ". Give from = " + end + " to read on" : ", its end"), page: text.slice(start, end) };
}

const actions = {
  look,
  article,
  frame,
  quiet,
  click({ element: n, granted = {} }) {
    const el = element(n);
    const words = label(el);
    const button = el.closest("button, input");
    const ask = button && button.form && /^(submit|image)$/.test(button.type) ? askFirst(button.form, null, granted) : null;
    if (ask) return ask;
    mark(el, "Clicking");
    el.focus({ preventScroll: true });
    return holding(granted, () => el.click()) || { done: "Clicked “" + words + "”" };
  },
  type({ element: n, text, submit, granted = {} }) {
    const el = element(n);
    type(el, text);
    return (submit && send(el, granted)) || { done: "Typed into “" + label(el) + "”" + (submit ? " and sent it" : "") };
  },
  /** Fills in several fields at once, then sends the form of the last one if asked to. */
  fill({ fields, submit, granted = {} }) {
    if (!Array.isArray(fields) || !fields.length) throw new Error("Give the fields to fill in, each with its element and text.");
    const typed = fields.map(({ element: n }) => element(n)); // all of them must be there before any is touched
    fields.forEach(({ text }, i) => type(typed[i], text));
    return (submit && send(typed[typed.length - 1], granted)) || { done: "Filled in " + typed.map((el) => "“" + label(el) + "”").join(", ") + (submit ? " and sent it" : "") };
  },
  scroll({ direction, element: n }) {
    const words = { up: "up", down: "down", top: "to the top", bottom: "to the bottom" };
    if (n && !direction) {
      const el = element(n);
      mark(el, "Scrolling here");
      return { done: "Scrolled to “" + label(el).slice(0, 40) + "”" };
    }
    if (!words[direction]) throw new Error("Scroll up, down, top or bottom, or give an element to scroll to.");
    // An element that isn't inside its own scrollable area just means: scroll the page.
    const area = n ? scroller(element(n)) : null;
    const target = area || scrollerOfPage();
    const { now, height, full } = place(target);
    // Down goes on where the last description stopped, a little earlier so that no line is lost.
    const next = (readTo.get(target) || 0) - 40;
    const top = { up: now - 0.8 * height, down: next > now + 40 ? next : now + 0.8 * height, top: 0, bottom: full }[direction];
    if (target !== window) mark(target, "Scrolling " + words[direction]); else toast("Scrolling " + words[direction]);
    target.scrollTo({ top, behavior: "instant" });
    return { done: "Scrolled " + (area ? "“" + (named(area) || "the area") + "” " : "") + words[direction] + (place(target).now === now ? ", but it was already there" : "") };
  },
};

/** Opens the line to the app and answers what it asks, one command at a time. */
function connect() {
  const port = browser.runtime.connectNative("browser");
  port.onMessage.addListener(async (message) => {
    let reply;
    try {
      const run = actions[message.action];
      if (!run) throw new Error("Unknown action " + message.action);
      reply = { id: message.id, ok: true, result: await run(message.args || {}) };
    } catch (error) {
      reply = { id: message.id, ok: false, error: String(error.message || error) };
    }
    port.postMessage(reply);
  });
}

connect();
// Going back can bring a page back as it was, with its line to the app cut.
addEventListener("pageshow", (event) => { if (event.persisted) connect(); });
