// Runs in each page the model's browser opens. The app sends one command at a time
// (look, click, type, scroll) and gets back what happened. Each action is outlined on
// the page for a moment, so the person watching sees what the model is doing.
"use strict";

const port = browser.runtime.connectNative("browser");
const CLICKABLE = "a[href], button, input:not([type=hidden]), textarea, select, summary, " +
  "[role=button], [role=link], [role=checkbox], [role=radio], [role=tab], [role=menuitem], [role=option], " +
  "[contenteditable=''], [contenteditable=true], [onclick]";
let numbered = [];

/** An inner area with its own scroll bar (a chat pane, a side list, a long dropdown). */
const scrolls = (el) => {
  if (el.scrollHeight <= el.clientHeight + 20) return false; // cheap check first; most elements stop here
  const overflow = getComputedStyle(el).overflowY;
  return overflow === "auto" || overflow === "scroll";
};

const shown = (el) => {
  const box = el.getBoundingClientRect();
  const style = getComputedStyle(el);
  return box.width > 0 && box.height > 0 && style.visibility !== "hidden" && style.display !== "none";
};

const label = (el) => (el.getAttribute("aria-label") || (el.innerText || "").slice(0, 200) || el.value || el.placeholder ||
  el.title || el.alt || el.name || "").trim().replace(/\s+/g, " ").slice(0, 80);

const kind = (el) => (scrolls(el) && !el.matches(CLICKABLE) ? "scrollable area" : el.tagName.toLowerCase() + (el.type ? ":" + el.type : ""));

/** The page as the model reads it: address, title, visible text and numbered things to click or type in. */
function look() {
  const panels = [...document.body.querySelectorAll("*")].filter((el) => scrolls(el) && shown(el)).slice(0, 20);
  numbered = [...new Set([...document.querySelectorAll(CLICKABLE), ...panels])].filter(shown).slice(0, 170);
  return {
    url: location.href,
    title: document.title,
    text: (document.body ? document.body.innerText : "").replace(/\n{3,}/g, "\n\n").slice(0, 6000),
    elements: numbered.map((el, i) => ({ n: i + 1, kind: kind(el), label: label(el), href: el.href || "" })),
    scrolled: Math.round(scrollY),
    height: document.documentElement.scrollHeight,
    atTop: scrollY <= 0,
    atBottom: innerHeight + scrollY >= document.documentElement.scrollHeight - 2,
  };
}

/** Outlines an element with a short word, so a person watching sees the action. */
function mark(el, verb) {
  el.scrollIntoView({ block: "center" });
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
  const el = numbered[n - 1];
  if (!el || !el.isConnected) throw new Error("There is no element " + n + " on the page now. Look at the page again.");
  return el;
}

/** Sets a field's value the way typing would, so pages built with frameworks notice it. */
function fill(el, text) {
  if (el.isContentEditable) { el.textContent = text; return; }
  const setter = Object.getOwnPropertyDescriptor(Object.getPrototypeOf(el.wrappedJSObject || el), "value");
  if (setter && setter.set) setter.set.call(el.wrappedJSObject || el, text); else el.value = text;
}

/** A field's name, as the page shows it. */
const named = (el) => ((el.labels && el.labels[0] && el.labels[0].innerText) || el.getAttribute("aria-label") || el.placeholder || el.name || "")
  .trim().replace(/\s+/g, " ").slice(0, 60);

/** What is filled into a form (or one field outside of any), a line each, for the person to check. Passwords stay hidden. */
function filled(fields) {
  const lines = fields.map((el) => {
    if (el.matches("[type=checkbox], [type=radio]") && !el.checked) return "";
    const value = el.type === "password" ? (el.value && "••••") : el.type === "checkbox" ? "yes"
      : el.selectedOptions ? [...el.selectedOptions].map((o) => o.text).join(", ") : el.isContentEditable ? el.innerText : el.value;
    const text = String(value || "").trim().slice(0, 200);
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

const actions = {
  look,
  click({ element: n, granted = {} }) {
    const el = element(n);
    const words = label(el);
    const button = el.closest("button, input");
    const ask = button && button.form && /^(submit|image)$/.test(button.type) ? askFirst(button.form, null, granted) : null;
    if (ask) return ask;
    mark(el, "Clicking");
    el.focus();
    return holding(granted, () => el.click()) || { done: "Clicked “" + words + "”" };
  },
  type({ element: n, text, submit, granted = {} }) {
    const el = element(n);
    mark(el, "Typing");
    el.focus();
    fill(el, String(text));
    el.dispatchEvent(new Event("input", { bubbles: true }));
    el.dispatchEvent(new Event("change", { bubbles: true }));
    if (submit) {
      const ask = askFirst(el.form, el, granted);
      if (ask) return ask;
      const key = { key: "Enter", code: "Enter", keyCode: 13, which: 13, bubbles: true };
      const held = holding(granted, () => {
        el.dispatchEvent(new KeyboardEvent("keydown", key));
        el.dispatchEvent(new KeyboardEvent("keyup", key));
        if (el.form) el.form.requestSubmit();
      });
      if (held) return held;
    }
    return { done: "Typed into “" + label(el) + "”" + (submit ? " and sent it" : "") };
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
    const height = area ? area.clientHeight : innerHeight;
    const target = area || window;
    const now = area ? area.scrollTop : scrollY;
    const end = area ? area.scrollHeight : document.documentElement.scrollHeight;
    const top = { up: now - 0.8 * height, down: now + 0.8 * height, top: 0, bottom: end }[direction];
    if (area) mark(area, "Scrolling " + words[direction]); else toast("Scrolling " + words[direction]);
    target.scrollTo({ top, behavior: "instant" });
    return { done: "Scrolled " + (area ? "“" + label(area).slice(0, 40) + "” " : "") + words[direction] };
  },
};

port.onMessage.addListener((message) => {
  let reply;
  try {
    const run = actions[message.action];
    if (!run) throw new Error("Unknown action " + message.action);
    reply = { id: message.id, ok: true, result: run(message.args || {}) };
  } catch (error) {
    reply = { id: message.id, ok: false, error: String(error.message || error) };
  }
  port.postMessage(reply);
});
