/** Shared code of all DBA pages. */

/*
 * The DBA keeps its state in three places. Which one is right follows from a single question:
 * who must see the value?
 *
 * - URL parameters: everything a link must be able to reproduce. The sort key and the page of a
 *   table, the job a detail view shows, the info and error message of a redirect. If a colleague
 *   opens the address and sees something else, the value belongs here.
 * - localStorage: what the user set up and expects to find again, and what no one else should
 *   see. Editor drafts, the directory and the open documents of the Workspace view, panel
 *   splits and collapsed panels, the 'Live' and 'Indent' preferences, the text fields. Keys
 *   that describe one page are scoped with pageKey; the rest are shared by every page of the DBA.
 * - Server session: only what the server itself must know, which is the login. Anything else
 *   would make two browsers fight over one value and the server answer differently to the
 *   same request.
 *
 * Global options that outlive the browser (timeout, memory, permission, table rows) are not
 * state: they are configuration, and live in the .dba.xml of the database directory.
 *
 * Two transports carry it, and which one is right follows from a second question: who is
 * waiting for the answer?
 *
 * - HTTP: what has an address, what writes, and what one caller waits for. A view, a download,
 *   an action, a document. Only HTTP hands a write the transaction and the locks it needs, and
 *   only an address can be reloaded, bookmarked and passed on.
 * - WebSocket: what the server pushes into a page that is already open. Panels, the outcome of
 *   a query, the entries of a log search, the refresh of a live view. Nobody is waiting for a
 *   reply here: the server states what the page should show now.
 *
 * A document is read and written over HTTP, both of them: its write cannot go over the socket,
 * as a full-size document exceeds MAX_MESSAGE_LENGTH, and the two must not part company.
 */

/** Root of the web application; empty if it is deployed in the root context. HTTP requests are
    relative and need no prefix, but a WebSocket URL is absolute. */
const CONTEXT_PATH = document.documentElement.dataset.context ?? "";

/** Connections to the WebSocket endpoints, by path (promises, resolved with open WebSockets). */
const _sockets = {};
/** Whether the question to log in is asked, or waiting to be asked. */
let _asking = false;
/** Handlers for the messages of a WebSocket endpoint, by path; a page registers its own. */
const _handlers = {};
/** Actions that a 'Live' checkbox starts, by the name in its 'data-live'; a page registers its own. */
const _live_actions = {};
/** Selectors of the controls that keep focus while a panel is replaced, by panel id. */
const _panel_focus = {};
/** Called once a panel has been filled, by panel id; a page registers its own. */
const _panel_filled = {};
/** Called with a folded panel that has been opened; a page registers its own (can be null). */
let _panel_opened = null;
/** Pending filter requests, by the id of the field that was typed into. */
const _filters = {};

/** Number of the last query that was started in the editor panel. */
let _run = 0;

/** Number of the query whose outcome is awaited (0: none). */
let _pending = 0;

/** Whether the status line reports that a request is still running. */
let _waiting = false;

/** Handle of the timer that repeats what the 'Live' checkbox controls. */
let _live;

/** Whether the pointer is over a table, whose rows a refresh would replace under it. */
let _overTable = false;

/** Whether a pointer button is pressed: a refresh would swallow the click it ends with. */
let _pressed = false;

/** Moves the editor to a line and column that an error message names; registered by editor.js
    where a page has an editor, and absent on the pages that do not load it. */
let _locate;

/** Link to the CodeMirror editor component. */
let _editor;

/** Path of the endpoint that runs the queries of the page; a page registers its own. */
let _query_path;

/** Called once a running query has been given up; a page registers its own. */
let _query_stopped;

/** Delay before a query is reported as running. */
const RESULT_DELAY = 500;

/** Delay before what was typed into a filter field is requested, in milliseconds. */
const FILTER_DELAY = 150;

/** Delay before a held refresh checks again whether it may run, in milliseconds. */
const HOLD_DELAY = 200;

/** localStorage key prefix for the 'Live' checkbox of a page. */
const LIVE_KEY = "dba-live-";

/** Pause between a result and the next refresh, in milliseconds; the server supplies it in
    seconds, as the global option it keeps. Refreshes are chained: the pause starts when a
    result arrives, so a slow one cannot queue up others. */
const REFRESH_INTERVAL = Number(document.documentElement.dataset.interval) * 1000;

/** Content panels of the current page, in grid track order. */
let _panels = [];

/** Markup that a pane was last filled with, by pane. */
const _filled = new WeakMap();

/** Panes that were sorted or filtered: they are shown from the top once they arrive. */
const _toTop = new Set();

/** Whether the panels occupy one grid track each, in source order — which is what
    applyColumns rewrites. A page that places its panels by hand (the grid of the Workspace
    view) sizes its tracks itself, and is left alone. */
let _tracked = false;

/** Longest message that is accepted by the WebSocket endpoints.
    Kept well below the 'maxTextMessageSize' of the WebSocket servlet (see web.xml), which also
    needs to accommodate the UTF-8 encoding of the message. */
const MAX_MESSAGE_LENGTH = 1000000;

/** Link to the resized panel grid. */
let _content;

/** Resized grid tracks, as weights ({ column: [], row: [] }); the first row is not resized. */
let _split;

/** localStorage key prefix for the panel splits of a page. */
const SPLIT_KEY = "dba-split-";

/** Smallest a panel gets by dragging, in pixels. */
const MIN_PANEL_SIZE = 60;

/** localStorage key prefix for the collapsed content panels of a page. Only the panels that
    were folded by hand are stored; the others follow the page, which assigns their state. */
const PANELS_KEY = "dba-panels-";

/** localStorage key prefix for the text fields of a page. */
const FIELD_KEY = "dba-field-";

/**
 * Returns a localStorage key that describes the current page, not the DBA as a whole.
 * @param {string} prefix key prefix
 * @returns {string} key
 */
function pageKey(prefix) {
  return prefix + window.location.pathname;
}

/**
 * Returns the localStorage key of a text field of the current page.
 * @param {string} id id of the field
 * @param {string} scope what the field applies to, e.g. a database (can be empty)
 * @returns {string} key
 */
function fieldKey(id, scope = "") {
  return `${pageKey(FIELD_KEY)}/${id}${scope && "/" + scope}`;
}

/**
 * Remembers what was typed into a text field of the current page.
 * @param {string} id id of the field
 * @param {string} scope what the field applies to (can be empty)
 */
function storeField(id, scope) {
  const field = document.getElementById(id);
  if(field) store(fieldKey(id, scope), field.value || null);
}

/**
 * Empties a text field of the current page, and forgets what was typed into it.
 * @param {string} id id of the field
 * @param {string} scope what the field applies to (can be empty)
 */
function clearField(id, scope) {
  const field = document.getElementById(id);
  if(field) field.value = "";
  storeField(id, scope);
}

/**
 * Forgets what was typed into the text fields of the current page for the given scopes.
 * @param {string[]} scopes what the fields apply to, e.g. databases
 */
function forgetFields(scopes) {
  const prefix = pageKey(FIELD_KEY) + "/";
  try {
    for(const key of Object.keys(localStorage)) {
      if(key.startsWith(prefix) && scopes.includes(key.slice(key.lastIndexOf("/") + 1))) {
        store(key, null);
      }
    }
  } catch { /* storage disabled: nothing was remembered */ }
}

/**
 * Fills an empty text field of the current page with what was typed into it before.
 * @param {string} id id of the field
 * @param {string} scope what the field applies to (can be empty)
 * @returns {string} value of the field
 */
function restoreField(id, scope) {
  const field = document.getElementById(id);
  if(field && !field.value) field.value = storedField(id, scope);
  return fieldValue(id);
}

/**
 * Returns what was typed into a text field of the current page, without the spaces around it.
 * @param {string} id id of the field
 * @param {string} scope what the field applies to (can be empty)
 * @returns {string} value
 */
function storedField(id, scope) {
  return stored(fieldKey(id, scope), "").trim();
}

/**
 * Remembers a value in this browser. Storage may be disabled or full: what cannot be kept is
 * given up, as everything kept here is a convenience, never state the server needs.
 * @param {string} key key
 * @param {*} value value; null drops what was stored
 */
function store(key, value) {
  try {
    if(value === null) localStorage.removeItem(key);
    else localStorage.setItem(key, value);
  } catch { /* storage disabled or full: the value applies to this page and is not kept */ }
}

/**
 * Returns a value that was remembered in this browser.
 * @param {string} key key
 * @param {string} fallback value to use if none was stored
 * @returns {string} value
 */
function stored(key, fallback = null) {
  try {
    return localStorage.getItem(key) ?? fallback;
  } catch {
    return fallback;
  }
}

/**
 * Returns a JSON value that was remembered in this browser, if it has the expected shape.
 * @param {string} key key
 * @param {*} fallback value to use if none was stored, or if it is malformed or outdated
 * @param {Function} valid function that checks the parsed value
 * @returns {*} value
 */
function storedJson(key, fallback, valid) {
  try {
    const value = JSON.parse(stored(key));
    if(valid(value)) return value;
  } catch { /* malformed: an older or foreign value is given up */ }
  return fallback;
}

/**
 * Indicates whether a value is a plain object, as stored by JSON.stringify.
 * @param {*} value value
 * @returns {boolean} result of check
 */
function isRecord(value) {
  return value !== null && typeof value === "object" && !Array.isArray(value);
}

/**
 * Returns what was typed into a field, without the spaces around it.
 * @param {string} id id of the field
 * @returns {string} value
 */
function fieldValue(id) {
  return document.getElementById(id)?.value.trim() ?? "";
}

/**
 * Indicates whether the layout has stacked the panels into a single column.
 * The breakpoint belongs to style.css; this only reads the flag it sets.
 * @returns {boolean} stacked state
 */
function stacked() {
  return getComputedStyle(document.documentElement).getPropertyValue("--stacked").trim() === "1";
}

/**
 * Indicates whether the table row containing a checkbox is currently shown.
 * @param {HTMLInputElement} input checkbox
 * @returns {boolean} visibility
 */
function rowVisible(input) {
  return input.closest("tr")?.style.display !== "none";
}

/**
 * Returns the checkboxes that select the entries of a form: the ones in its table. A checkbox
 * elsewhere in the same form is a setting of an action (compress, binary), not a selection.
 * @param {HTMLFormElement} form form
 * @returns {NodeList} checkboxes
 */
function selection(form) {
  return form.querySelectorAll("table input[type=checkbox]");
}

/**
 * Returns the checkboxes of the entries that a form currently shows. The unnamed one is the
 * select-all box of the table header, not an entry.
 * @param {HTMLFormElement} form form
 * @returns {Array} checkboxes
 */
function entries(form) {
  return [ ...selection(form) ].filter(input => input.name && rowVisible(input));
}

/**
 * Toggles the selection of all checkboxes in a form.
 * @param {HTMLInputElement} source clicked header checkbox
 */
function toggle(source) {
  for(const input of selection(source.closest("form"))) {
    input.checked = source.checked && rowVisible(input);
  }
  buttons(source);
}

/**
 * Refreshes all buttons and checkboxes of a form.
 * @param {HTMLInputElement} source clicked checkbox. if undefined, all forms will be refreshed
 */
function buttons(source) {
  for(const form of (source ? [ source.closest("form") ] : document.querySelectorAll("form"))) {
    // refresh the header checkbox: it is ticked once every shown entry is
    const shown = entries(form);
    const ticked = shown.filter(input => input.checked);
    const header = [ ...selection(form) ].find(input => !input.name && rowVisible(input));
    if(header) header.checked = ticked.length > 0 && ticked.length === shown.length;

    // check button states; a button that needs something of the ticked rows names it
    for(const button of form.querySelectorAll("button")) {
      const require = button.dataset.require;
      if(button.dataset.check) button.disabled = !ticked.length ||
        require && !ticked.some(input => input.closest("tr").querySelector(require));
    }
  }
}

/**
 * Toggles the expansion of truncated table cells.
 */
document.addEventListener("click", (event) => {
  const cell = event.target.closest("table.fixed td");
  // keep state if text is being selected (e.g. for copying it)
  if(cell?.matches(".truncated, .expanded") && window.getSelection().isCollapsed) {
    cell.classList.toggle("expanded");
  }
});

/**
 * Marks truncated table cells, indicating that they can be expanded.
 * @param {HTMLElement} root part of the page to measure; the whole of it by default
 */
function markTruncated(root = document) {
  // read all overflow states first, then write classes: interleaving the two forces
  // a full re-layout per cell, which is O(rows) for a fixed table and dominates on large logs
  const cells = root.querySelectorAll("table.fixed td");
  const truncated = [];
  for(const cell of cells) {
    truncated.push(cell.classList.contains("expanded") ? null : cell.scrollWidth > cell.clientWidth);
  }
  cells.forEach((cell, i) => {
    if(truncated[i] === null) return;
    // a cell that holds a link is not expanded: a click on it is the link's, and the checkbox
    // and the chevron of the cell would compete with it for the same spot
    cell.classList.toggle("truncated", truncated[i] && !cell.querySelector("a"));
    // the tooltip is the only access to the clipped text
    if(truncated[i]) cell.title = cell.textContent;
    else cell.removeAttribute("title");
  });
  // the content that was measured also decides whether the panel it fills scrolls
  markScrollbars();
}

/**
 * Places the collapse chevrons. A chevron sits just inside the scrollbar of the list below it,
 * and takes the room the scrollbar would have needed while the panel does not scroll.
 */
function markScrollbars() {
  for(const panel of _panels) {
    // an editor brings a scrollbar of its own; only a panel that scrolls as a whole can be
    // free of one. The difference between the two widths is the scrollbar itself
    const pane = panel.querySelector(".pane");
    if(pane) panel.classList.toggle("no-scrollbar", pane.offsetWidth === pane.clientWidth);
  }
}

// the event must not reach markTruncated, whose argument is the part of the page to measure
window.addEventListener("resize", () => markTruncated());

/**
 * Announces new panel widths: the editors and the truncated cells are laid out for the room
 * they had, and are measured again for the room they have now.
 */
function remeasure() {
  window.dispatchEvent(new Event("resize"));
}

/**
 * Asks for confirmation, naming the action and the selected entries. The answer arrives after
 * the click has been dealt with, so the first click is always refused and the button clicks
 * itself again once the action is confirmed; the second click submits its form.
 * @param {HTMLButtonElement} button clicked button
 * @param {string} action action label
 * @returns {boolean} true if the form may be submitted
 */
function confirmAction(button, action) {
  if(button.dataset.confirmed) {
    delete button.dataset.confirmed;
    return true;
  }
  // ticked rows are counted and named by the summary of their table, as a long list of paths
  // would bury the number; any other action is described by the tooltip of its button, without
  // the keys that hintShortcuts lists at its end
  const form = button.form;
  const count = button.dataset.check ? entries(form).filter(input => input.checked).length : 0;
  const summary = form.querySelector("h3[data-plural]")?.dataset;
  const nouns = summary ? [ summary.singular, summary.plural ] : [ "entry", "entries" ];
  const message = count
    ? `${action} ${plural(count, ...nouns.map(noun => noun.toLowerCase()))}?`
    : `${(button.dataset.action ?? button.title) || action}?`;
  confirmDialog(message, action).then(ok => {
    if(ok) {
      button.dataset.confirmed = "true";
      button.click();
    }
  });
  return false;
}

/**
 * Returns a number followed by the singular or plural form of a noun.
 * @param {number} count number
 * @param {string} one singular form
 * @param {string} many plural form
 * @returns {string} text
 */
function plural(count, one, many = `${one}s`) {
  return `${count} ${count === 1 ? one : many}`;
}

/**
 * Displays text with the specified type.
 * @param {string} message message to display
 * @param {string} type message type (info, pending, error)
 */
function setText(message, type) {
  const info = document.getElementById("info");
  info.className = type;
  info.textContent = message;
  info.title = message;
  // an open dialog hides the header, so it repeats the message
  const output = document.querySelector("dialog[open] .dialog-info");
  if(output) [ output.className, output.textContent ] = [ `dialog-info ${type}`, message ];
}

/**
 * Indicates that the files of a form are being uploaded.
 * @param {HTMLFormElement} form submitted form
 * @param {SubmitEvent} event submit event
 */
function uploading(form, event) {
  // a button that closes a dialog submits its form as well, but nothing is sent
  if(event.submitter?.formMethod === "dialog") return;
  setText("Files are being uploaded…", "pending");
  // disable buttons after dispatch, so the clicked button's 'formaction' is still evaluated
  setTimeout(() => {
    for(const button of form.querySelectorAll("button")) button.disabled = true;
  });
}

/**
 * Creates and sends an HTTP request.
 * @param {string} url URL to be called
 * @param {string} data data to be sent
 * @returns {Promise} promise
 */
async function request(url, data) {
  let response;
  try {
    response = await fetch(url, {
      method: "post",
      // the second header: reject an expired session, do not redirect to the login page
      headers: { "Content-Type": "text/plain", "X-Requested-With": "fetch" },
      body: data
    });
  } catch {
    // network failure: mirror the XHR shape that consumers (showError) read
    throw { status: 0, statusText: "", responseText: "No connection to the server." };
  }
  const text = await response.text();
  if(response.status === 403) askLogin();
  if(response.status >= 200 && response.status < 400) return text;
  throw { status: response.status, statusText: response.statusText, responseText: text };
}

/** Offers to log in again without leaving the page, which may hold unsaved edits. */
async function askLogin() {
  // a live refresh would ask again and again
  const live = document.getElementById("live");
  if(live) live.checked = false;
  clearTimeout(_live);
  if(_asking) return;
  _asking = true;
  // the dialog can only ask one question: an open one is answered first
  const dialog = document.getElementById("confirm-dialog");
  while(dialog.open) {
    await new Promise(resolve => dialog.addEventListener("close", resolve, { once: true }));
  }
  const answer = await askQuestion("Your session expired.",
    [ [ "ok", "Log in (new tab)" ], [ "", "Stay here" ] ],
    "Your unsaved edits are still on this page. " +
    "Use a new tab to log in, then return and retry your action.");
  _asking = false;
  if(answer) window.open("login");
}

/**
 * Returns the connection to the specified endpoint, and opens it if required.
 * @param {string} path path, relative to the WebSocket root
 * @returns {Promise} promise, resolved with an open WebSocket
 */
function socket(path) {
  if(!_sockets[path]) {
    _sockets[path] = new Promise((resolve, reject) => {
      const scheme = location.protocol === "https:" ? "wss" : "ws";
      const ws = new WebSocket(`${scheme}://${location.host}${CONTEXT_PATH}/ws/dba${path}`);
      ws.onopen = () => resolve(ws);
      // the endpoint determines how a result is displayed; the server does not label it
      ws.onmessage = event => showMessage(path, event.data);
      // a refused handshake and a lost connection both invalidate the cached promise,
      // so that the next message opens a new one
      ws.onerror = async () => {
        delete _sockets[path];
        // the browser does not tell why a handshake was refused, but a request does
        const expired = await request("session").then(() => false, ex => ex.status === 403);
        reject(new Error(expired ? "" : "No connection to the server. " +
          "If you use a proxy server, check if WebSockets are enabled."));
      };
      ws.onclose = () => {
        delete _sockets[path];
        if(_pending) {
          endRequest();
          setText("Connection to the server was lost.", "error");
        }
      };
    });
  }
  return _sockets[path];
}

// a page in the back/forward cache would keep its connections open, and is loaded again when
// it is shown, as its requests were dropped
window.addEventListener("pagehide", () => {
  for(const open of Object.values(_sockets)) {
    open.then(ws => { ws.onclose = null; ws.close(); }, () => {});
  }
});
window.addEventListener("pageshow", event => { if(event.persisted) location.reload(); });

/**
 * Sends a message to a WebSocket endpoint.
 * @param {string} path path, relative to the WebSocket root
 * @param {object} message message to be sent
 * @returns {Promise} promise, resolved with true if the message was sent
 */
async function sendMessage(path, message) {
  // the server closes the connection without a response if a message exceeds its size limit
  const string = JSON.stringify(message);
  if(string.length > MAX_MESSAGE_LENGTH) {
    endRequest();
    showError(`Input is too long (maximum: ${MAX_MESSAGE_LENGTH} characters).`);
    return false;
  }
  try {
    (await socket(path)).send(string);
    return true;
  } catch(ex) {
    // explaining a failure takes a while: a request that was sent since must not be ended
    if(message.run === undefined ? _pending : message.run !== _run) return false;
    endRequest();
    showError(ex.message);
    return false;
  }
}

/**
 * Shows a message that was pushed by the server. A message that carries a run number reports
 * the outcome of a request; one without is a notification. What it means is known by the page
 * that opened the connection, which registers its handler in _handlers.
 * @param {string} path path of the endpoint that pushed the message
 * @param {string} data JSON message
 */
function showMessage(path, data) {
  const json = JSON.parse(data);
  // drop the outcome of a request that was stopped or superseded by a newer one
  if(json.run !== undefined && json.run !== _pending) return;
  // the outcome ends the request; so does an error, which is raised before it becomes a job.
  // The wait message is revoked before a handler writes its own, as an outcome that reports
  // nothing (a rendered document) would leave the page waiting forever
  if(json.run !== undefined || json.type === "error") {
    if(endRequest()) setText("", "");
  }
  if(json.type === "error") showError(json.message, undefined, json);
  if(json.type === "stopped") setText("Query was stopped.", "info");
  // a panel is named by the block it is filled into, so it needs no case of its own
  if(json.type === "panel") insertPanel(json.id, json.html);
  _handlers[path]?.(json);
}

/**
 * Sends a request whose outcome is awaited; one that takes longer is reported and can be stopped.
 * @param {string} path path, relative to the WebSocket root
 * @param {object} message message to be sent, without its run number
 */
async function sendRequest(path, message) {
  const run = _pending = ++_run;
  if(!await sendMessage(path, { ...message, run })) return;
  setTimeout(() => {
    if(_pending === run) {
      setText("Please wait…", "pending");
      _waiting = true;
      setDisabled("stop", false);
    }
  }, RESULT_DELAY);
}

/**
 * Gives up the request whose outcome was awaited.
 * @returns {boolean} whether the status line still reports that it is running
 */
function endRequest() {
  _pending = 0;
  setDisabled("stop", true);
  const waiting = _waiting;
  _waiting = false;
  return waiting;
}

/**
 * Returns the block of a panel that states the order of its list.
 * @param {string} id id of the panel
 * @returns {HTMLElement} block (can be null)
 */
function sortedList(id) {
  return document.querySelector(`#${id} [data-sort]`);
}

/**
 * Asks the server for a panel. A folded panel is requested as well: opening it must show what
 * is there now, not what was there when it was folded away. The order it shows is kept unless
 * another one is requested.
 * @param {string} path path of the endpoint that serves the panel
 * @param {string} id id of the panel
 * @param {object} message message identifying the panel
 * @param {string} sort sort key; if omitted, the shown order is kept
 * @param {number} page page; if omitted, the first one
 */
function requestPanel(path, id, message, sort, page) {
  // the panel is marked until it arrives; style.css fades it if that takes a while
  document.getElementById(id)?.classList.add("loading");
  const shown = sortedList(id);
  sendMessage(path, Object.assign(message, {
    sort: sort ?? shown?.dataset.sort ?? "",
    page: page ?? 1
  }));
}

/**
 * Returns a function that asks the server for a panel; see requestPanel.
 * @param {string} path path of the endpoint that serves the panel
 * @param {string} id id of the panel
 * @param {function} message returns the message identifying the panel
 * @returns {function} function that takes a sort key and a page
 */
function panelRequest(path, id, message) {
  return (sort, page) => requestPanel(path, id, message(), sort, page);
}

/**
 * Shows a panel that the server pushed, and tells the page that asked for it. What was typed
 * into a control of the panel is kept: its markup is replaced along with the rest.
 * @param {string} id id of the panel
 * @param {string} html panel contents
 */
function insertPanel(id, html) {
  refocus(() => fillPanel(id, html), ...(_panel_focus[id] ?? []));
  _panel_filled[id]?.();
}

/**
 * Shows a panel that was pushed by the server.
 * @param {string} id id of the panel
 * @param {string} html panel contents
 */
function fillPanel(id, html) {
  const pane = document.getElementById(id);
  // the entries are replaced: what was ticked in the meantime is ticked again. Only the rows
  // are restored; a checkbox that belongs to a dialog keeps the state it was rendered with
  const rows = "table input[type=checkbox][name]";
  const checked = [ ...pane.querySelectorAll(rows) ].filter(input => input.checked);
  pane.innerHTML = html;
  pane.classList.remove("loading");
  if(_toTop.delete(id)) pane.closest(".pane")?.scrollTo(0, 0);
  // remembered for a live refresh, which leaves an unchanged panel alone
  _filled.set(pane, html);
  if(checked.length) {
    const values = checked.map(input => input.value);
    for(const input of pane.querySelectorAll(rows)) {
      input.checked = values.includes(input.value);
    }
  }
  // a panel with nothing to show is not shown at all, and gives up its grid track. A block of a
  // dialog has none
  const panel = pane.closest(".panel"), empty = !html;
  if(panel && panel.classList.contains("hidden") !== empty) {
    panel.classList.toggle("hidden", empty);
    applyColumns();
    remeasure();
  }
  // the panel arrives after the shared setup ran, so its buttons are checked here
  buttons();
  markTruncated(pane);
}

/**
 * Points out the selected entry of a panel.
 * @param {string} id id of the panel
 * @param {string} value selected value
 */
function mark(id, value) {
  for(const link of document.querySelectorAll(`#${id} a[data-select]`)) {
    link.classList.toggle("selected", link.dataset.select === value);
  }
}

/** Functions that request a list panel again, by panel id; see followPanelLinks. */
const _panel_requests = {};

/**
 * Follows the sort links of the list panels in place: they name what a panel shows, so the
 * panel is asked for it again instead of the page being reloaded.
 * @param {object} panels function that requests the panel again, per panel id
 */
function followPanelLinks(panels) {
  // the entries that follow a list are asked for by the same functions; see loadMore
  Object.assign(_panel_requests, panels);
  document.addEventListener("click", event => {
    const link = event.target.closest("a[href]");
    // a link that selects an entry brings its own handler
    if(!link || link.dataset.select) return;
    const panel = link.closest(Object.keys(panels).map(id => `#${id}`).join(", "));
    if(!panel) return;
    const sort = new URL(link.href, window.location.href).searchParams.get("sort");
    if(sort === null) return;
    event.preventDefault();
    // a sort link keeps the number of entries that are shown, and starts at the top
    _toTop.add(panel.id);
    panels[panel.id](sort, shownPages(panel.id));
  });
}

/**
 * Returns the number of pages that a list panel shows.
 * @param {string} id id of the panel
 * @returns {number} number of pages
 */
function shownPages(id) {
  return Number(document.querySelector(`#${id} [data-page]`)?.dataset.page) || 1;
}

/**
 * Asks for the next page of a list once the block below it is scrolled close to view, or via
 * a button if the panels are stacked.
 * @param {HTMLElement} block block that names the next page
 */
function loadMore(block) {
  // the viewport is the root: a pane that scrolls on its own clips the block; scrollMargin
  // extends it. Stacked panels follow each other on the page, and endless loading would never
  // reach the next one: they ask via the button
  const observer = new IntersectionObserver(entries => {
    if(!stacked() && entries.some(entry => entry.isIntersecting)) load();
  }, { rootMargin: "200px", scrollMargin: "200px" });
  const button = block.querySelector("button");
  const load = () => {
    observer.disconnect();
    button.disabled = true;
    // the shown order is kept
    const id = Object.keys(_panel_requests).find(key => block.closest(`#${key}`));
    if(id) _panel_requests[id](undefined, Number(block.dataset.more));
  };
  button.onclick = load;
  observer.observe(block);
}

/** Restacks the pinned heads when one of them changes its height. */
const _stickyObserver = new ResizeObserver(() => pinHeads());

/**
 * Stacks the pinned heads of a page, and pins the header of a table below the heads above it.
 */
function pinHeads() {
  // document order: the outer heads are placed first
  for(const head of document.querySelectorAll(".sticky")) {
    const block = head.parentElement;
    // what is pinned above the block is inherited, once its own value is dropped
    block.style.removeProperty("--sticky-height");
    const above = parseFloat(getComputedStyle(block).getPropertyValue("--sticky-height")) || 0;
    head.style.top = `${above}px`;
    block.style.setProperty("--sticky-height", `${above + head.getBoundingClientRect().height}px`);
  }
}

/**
 * Names the shortcut of a control in its tooltip.
 * @param {HTMLElement} root part of the page that was added
 */
function hintShortcuts(root) {
  const hint = (control, key) => {
    const title = control.title;
    // the keys a title names are listed in parentheses at its end
    const keys = title.match(/\(([^)]*)\)$/)?.[1].split(", ") ?? [ title ];
    if(keys.includes(key)) return;
    // what the control does is kept without the keys, for the messages that name it
    control.dataset.action ??= title;
    control.title = title.endsWith(")") ? `${title.slice(0, -1)}, ${key})` :
      title ? `${title} (${key})` : key;
  };
  // the controls are the ones that the shortcuts click; see shortcuts
  const controls = [ root, ...root.querySelectorAll("button, #live") ];
  const create = newButton();
  for(const button of controls.filter(c => c.matches(".content button"))) {
    const text = button.textContent.trim();
    if(button === create) hint(button, "N");
    else if(text === "..") hint(button, "Backspace");
    else if(dropButton(button)) hint(button, "Del");
  }
  const live = controls.find(c => c.id === "live")?.closest("label");
  if(live) hint(live, "L");
}

/**
 * Returns the elements of a block that match a selector, including the block itself.
 * @param {Element} block block
 * @param {string} selector selector
 * @returns {Iterable<Element>} elements
 */
function matching(block, selector) {
  return block.matches(selector) ? [ block ] : block.querySelectorAll(selector);
}

/** Watches the links, heads, fields and controls with shortcuts that a page or a panel brings
    along. */
new MutationObserver(mutations => {
  for(const mutation of mutations) {
    for(const node of mutation.addedNodes) {
      if(node.nodeType !== Node.ELEMENT_NODE) continue;
      for(const block of matching(node, ".more")) loadMore(block);
      hintShortcuts(node);
      noHistory(node);
      const heads = matching(node, ".sticky");
      for(const head of heads) _stickyObserver.observe(head);
      // a hidden page reports no sizes, so the new heads are measured at once
      if(heads.length) pinHeads();
    }
  }
  // a chosen row whose table was replaced is chosen again, where it is shown now
  if(_row && !_row.isConnected) {
    _row = _rowKey && document.querySelector(`.content ${_rowKey}`);
    _row?.classList.add("current");
  }
  // so is a table that was worked with, e.g. when a directory was entered
  if(_rowTable && !_rowTable.isConnected) {
    const block = _rowPanel && document.getElementById(_rowPanel);
    _rowTable = rowTables().find(table => block?.contains(table)) ?? null;
  }
}).observe(document.documentElement, { childList: true, subtree: true });

/**
 * Requests what was typed into a filter field. Every change would be a request of its own, so the
 * ones that are made in a row are collected first; Enter asks at once.
 * @param {string} key 'Enter', or the cause of the request ('input', 'select')
 * @param {string} id name that the pending request is kept under
 * @param {Function} action requests what the field names
 */
function filterKey(key, id, action) {
  clearTimeout(_filters[id]);
  if(key === "Enter") action();
  else _filters[id] = setTimeout(action, FILTER_DELAY);
}

/**
 * Requests what was typed into a filter field: it names the function in 'data-filter', which is
 * called with the cause. Fields that name the same function share one pending request.
 * @param {Event} event input or key event
 * @param {string} key 'Enter', or 'input' for a changed text
 */
function filterField(event, key) {
  const call = event.target.dataset?.filter;
  if(call) filterKey(key, call, () => window[call](key));
}
document.addEventListener("input", event => filterField(event, "input"));
document.addEventListener("keyup", event => {
  if(event.key === "Enter") filterField(event, "Enter");
});

/**
 * Stops the query that is currently evaluated. The server confirms the request with a 'stopped'
 * message; see showMessage.
 */
async function stopQuery() {
  // drop the number of the run: the result of the stopped query will be ignored
  endRequest();
  await sendMessage(_query_path, { type: "stop" });
  _query_stopped?.();
}

/**
 * Replaces part of the page, keeping the focus and the caret of the control that was used: its
 * markup is replaced as well, and a field must not lose what was typed into it.
 * @param {Function} fill function that replaces the markup
 * @param {...string} selectors selectors of the controls that keep the focus
 */
function refocus(fill, ...selectors) {
  const active = document.activeElement;
  const selector = selectors.find(s => active?.matches(s));
  fill();
  if(!selector) return;
  // the control is found again by its id, or by the name it is submitted under
  const control = active.id ? document.getElementById(active.id) :
    document.querySelector(`${selector}[name="${CSS.escape(active.name)}"]`);
  if(!control) return;
  control.value = active.value;
  control.focus();
  // a text field is resumed where the caret was; a chooser has none
  if(active.selectionStart != null) {
    control.setSelectionRange(active.selectionStart, active.selectionEnd);
  }
}

/**
 * Asks for a value and submits it with the form that carries it; see form:prompt. A dismissed
 * question and an empty answer submit nothing.
 * @param {string} id id of the field that carries the answer
 * @param {string} label text of the question
 * @param {string} submit label of the button that submits the answer
 * @param {string} value value to start from
 * @param {string} action action the form posts to; if omitted, the one it was rendered with
 * @returns {Promise} promise
 */
async function promptSubmit(id, label, submit, value, action) {
  const answer = await promptDialog(label, submit, value);
  if(!answer) return;
  const input = document.getElementById(id);
  if(action) input.form.action = action;
  input.value = answer;
  input.form.submit();
}

/**
 * Writes the note that says what can be done with what is shown, and why. A note that reports
 * something the user did not ask for is marked as a warning.
 * @param {string} id id of the note element
 * @param {string} message message (can be empty)
 */
function showNote(id, message) {
  const note = document.getElementById(id);
  if(!note) return;
  note.classList.toggle("warn", Boolean(message));
  // a note that is cut off to a single line is read in full from its title
  note.textContent = note.title = message ?? "";
}

/**
 * Stores what the editor holds and reports the outcome.
 * @param {string} path path of the endpoint that stores it
 * @param {object} params query parameters that name what is stored
 * @param {string} info message that reports the success
 * @param {Function} done called once it has been stored
 * @returns {Promise} promise, resolved with true if it was stored
 */
async function saveEditor(path, params, info, done) {
  try {
    await request(`${path}?${new URLSearchParams(params)}`, editorValue());
    setText(info, "info");
    done?.();
    return true;
  } catch(response) {
    showError(response);
    return false;
  }
}

/**
 * Displays an error message.
 * @param {response|string} response HTTP response, or an error message
 * @param {string} info optional info
 * @param {object} position optional error position ({ line, column })
 */
function showError(response, info, position) {
  // a panel that was asked for will not arrive
  for(const pane of document.querySelectorAll(".loading")) pane.classList.remove("loading");
  if(response.status === 460) return;
  // an expired session is reported by the dialog of request
  if(response === "" || response.status === 403) return setText("", "");

  // normalize error message
  let msg = typeof response === "string" ? response :
    response.statusText.match(/\[\w+\]/g) ? response.statusText : response.responseText;
  const match = info ? null : msg.match(/(\d+)\/(\d+):/);
  const line = position?.line ?? match?.[1], column = position?.column ?? match?.[2];
  // isolate the error-code line ([XPST0003] …, [db:get] …); match a real code, not any '[' in the text
  const s = msg.search(/\[([A-Z]\w*|[a-z][\w-]*:[\w-]+)\]/), e1 = msg.indexOf("\n", s);
  if(s > -1) msg = msg.substring(s, e1 > s ? e1 : msg.length);
  msg = msg.replace(/^\[.*?\] /, "").replace(/\s*Stack Trace:[\s\S]*/, "").replace(/\s+/g, " ");
  if(info) msg = `${info}: ${msg}`;

  // decode HTML entities via an inert parse (no scripts run, no resources load)
  const decoded = new DOMParser().parseFromString(msg, "text/html").documentElement.textContent;
  setText(decoded, "error");

  // with a line/column and an open editor, make a click on the message jump there
  const el = document.getElementById("info"), locatable = Boolean(line && _locate);
  el.classList.toggle("locatable", locatable);
  if(locatable) {
    el.dataset.line = line;
    el.dataset.column = column;
  } else {
    delete el.dataset.line;
    delete el.dataset.column;
  }
}

/**
 * Moves the editor cursor to the line/column of a clickable error message.
 */
function jumpToError() {
  const info = document.getElementById("info");
  if(info.classList.contains("locatable")) {
    _locate(Number(info.dataset.line), Number(info.dataset.column));
  }
}

/**
 * Indicates whether the 'Live' checkbox of the current page is ticked.
 * @returns {boolean} live state
 */
function liveOn() {
  return document.getElementById("live")?.checked === true;
}

/**
 * Restores the stored state of the 'Live' checkbox. What it controls is started by the page,
 * which knows if the first request is already on its way.
 */
function initLive() {
  const live = document.getElementById("live");
  if(!live) return;
  const state = stored(pageKey(LIVE_KEY));
  if(state !== null) live.checked = state === "true";
}

/**
 * Persists the state of the 'Live' checkbox and starts what it controls.
 */
function liveChanged() {
  const live = document.getElementById("live");
  store(pageKey(LIVE_KEY), live.checked);
  // a repeat that was already scheduled must not slip through after unticking
  clearTimeout(_live);
  if(live.checked) _live_actions[live.dataset.live]?.();
}

/**
 * Schedules the next run of what the 'Live' checkbox controls. Refreshes are chained: the next
 * one follows the answer that arrived, so a slow request cannot queue up others.
 * @param {Function} action action to repeat
 * @param {boolean} live whether the refresh is still on; the checkbox decides if it is omitted
 */
function scheduleLive(action, live = liveOn()) {
  clearTimeout(_live);
  if(live) _live = setTimeout(() => runLive(action), REFRESH_INTERVAL);
}

/**
 * Runs what the 'Live' checkbox controls, or holds it while a table is pointed at, clicked, or
 * worked with by keys.
 * @param {Function} action action to run
 */
function runLive(action) {
  // a row that is chosen with the keys would be replaced, and the choice lost with it. While a
  // filter or search field is focused, what is typed is waited for: the list is updated
  const typing = document.activeElement?.matches("input[type=text], input[type=search]");
  if(!typing && (_overTable || _pressed || _row?.isConnected)) {
    _live = setTimeout(() => runLive(action), HOLD_DELAY);
  } else {
    action();
  }
}

/** Tracks what holds a live refresh: a table under the pointer, and a pressed button. */
document.addEventListener("pointerover", event => {
  const table = event.target.closest(".content table");
  _overTable = table !== null;
  if(table) useTable(table);
  // a button released outside the window reports no 'pointerup'
  _pressed = event.buttons !== 0;
});
document.addEventListener("pointerout", event => {
  // the pointer has left the window
  if(!event.relatedTarget) _overTable = false;
});
document.addEventListener("pointerdown", () => {
  _pressed = true;
  // the pointer takes over from the keys: a live view need not wait for the chosen row
  selectRow(null);
});
for(const type of [ "pointerup", "pointercancel" ]) {
  document.addEventListener(type, () => _pressed = false);
}

/**
 * Keeps a dialog open when Escape is pressed in one of its editors: there, Escape is how the
 * focus leaves the editor (Escape, then Tab), not how the dialog is dismissed.
 */
document.addEventListener("cancel", (event) => {
  if(document.activeElement?.closest(".cm-editor")) event.preventDefault();
}, true);

/**
 * Opens a modal dialog: a form that needs more room than a question can be asked in.
 * @param {string} id id of the dialog, without its suffix
 */
function showDialog(id) {
  document.getElementById(`${id}-dialog`)?.showModal();
}

/**
 * Indicates whether a dialog is open. A dialog is answered by clicking the button it was
 * opened from, so a view that refreshes itself must leave that button in the document.
 * @returns {boolean} dialog state
 */
function dialogOpen() {
  return document.querySelector("dialog[open]") !== null;
}

/**
 * Opens one of the dialogs that answer a question, and waits for the answer. Their forms are
 * submitted with 'method=dialog', so the clicked button's value is the answer; Escape closes
 * the dialog with an empty one.
 * @param {string} id id of the dialog, without its suffix
 * @returns {Promise} promise, resolved with the value of the clicked button
 */
function askDialog(id) {
  const dialog = document.getElementById(`${id}-dialog`);
  dialog.returnValue = "";
  dialog.showModal();
  return new Promise(resolve => dialog.addEventListener("close",
    () => resolve(dialog.returnValue), { once: true }));
}

/**
 * Asks a question and waits for one of the answers it offers. The last answer is the way out:
 * it is the one that Escape and a dismissed dialog give, so it carries an empty value.
 * @param {string} message question to be answered
 * @param {Array} answers answers, as [ value, label, class ] triples; the class is optional
 * @param {string} detail consequence of the answer (optional)
 * @returns {Promise} promise, resolved with the value of the chosen answer
 */
function askQuestion(message, answers, detail = "") {
  document.getElementById("confirm-text").textContent = message;
  document.getElementById("confirm-detail").textContent = detail;
  const dialog = document.getElementById("confirm-dialog");
  const keys = new Set();
  dialog.querySelector(".buttons").replaceChildren(...answers.map(([ value, label, cls ]) => {
    const button = document.createElement("button");
    button.value = value;
    button.textContent = label;
    if(cls) button.className = cls;
    // an answer is chosen with its first letter, unless an earlier answer has taken it
    const key = label.charAt(0).toLowerCase();
    if(!keys.has(key)) {
      keys.add(key);
      button.dataset.key = key;
    }
    return button;
  }));
  return askDialog("confirm");
}

/**
 * Chooses the answer of a question whose key was pressed, with or without Alt.
 * @param {Event} event keydown event
 */
function answerKey(event) {
  if(event.ctrlKey || event.metaKey) return;
  const button = event.currentTarget.querySelector(`button[data-key='${event.key.toLowerCase()}']`);
  if(button) {
    event.preventDefault();
    button.click();
  }
}

/**
 * Asks for the confirmation of an action that cannot be undone.
 * @param {string} message question to be answered
 * @param {string} action label of the action, which is the label of the confirming answer
 * @returns {Promise} promise, resolved with true if the action was confirmed
 */
async function confirmDialog(message, action) {
  return await askQuestion(message, [ [ "ok", action, "danger" ], [ "", "Cancel" ] ],
    "This cannot be undone.") === "ok";
}

/**
 * Announces a change to screen readers, without showing it.
 * @param {string} text text to be announced
 */
function announce(text) {
  const region = document.getElementById("announce");
  if(region) region.textContent = text;
}

/**
 * Asks for a text value.
 * @param {string} message question to be answered
 * @param {string} submit label of the button that submits the answer
 * @param {string} value value to start from
 * @returns {Promise} promise, resolved with the entered text, or null if it was cancelled
 */
async function promptDialog(message, submit, value) {
  const input = document.getElementById("prompt-input");
  document.getElementById("prompt-text").textContent = message;
  document.getElementById("prompt-submit").textContent = submit;
  input.value = value ?? "";
  const answer = askDialog("prompt");
  // the dialog is open now: the text is offered for replacement, as a prompt does
  input.select();
  return await answer === "ok" ? input.value : null;
}

/**
 * Publishes the width of a scrollbar, so that the collapse button of a panel can sit beside
 * one instead of on top of it. It is the same for every panel, and is measured once.
 */
function measureScrollbar() {
  const probe = document.createElement("div");
  probe.style.cssText = "position:absolute; visibility:hidden; overflow:scroll; width:100px";
  document.body.append(probe);
  document.documentElement.style.setProperty("--scrollbar",
    `${probe.offsetWidth - probe.clientWidth}px`);
  probe.remove();
}

/**
 * Opens a file chooser; choosing files submits the form it belongs to.
 * @param {string} id id of the file input
 */
function chooseUpload(id) {
  document.getElementById(id).click();
}

/**
 * Enables or disables an element by id.
 * @param {string} id element id
 * @param {boolean} disabled disabled state
 */
function setDisabled(id, disabled) {
  const el = document.getElementById(id);
  if(el) el.disabled = disabled;
}

/**
 * Handles global keyboard shortcuts.
 * @param {Event} event keydown event
 */
function shortcuts(event) {
  if(event.key === "Escape") {
    setText("", "");
    selectRow(null);
    // an editor of the page is left with Escape, so that the keys of the page work again; the
    // editor may need the key itself, and the one of a dialog is left by closing the dialog
    if(!event.defaultPrevented && !dialogOpen() && event.target.closest(".cm-editor, #editor")) {
      document.activeElement.blur();
    }
    return;
  }
  const target = event.target;
  // Ctrl+S saves what is edited, wherever the focus is; the browser must not offer to save the
  // page
  if((event.ctrlKey || event.metaKey) && !event.altKey && !event.shiftKey &&
     event.key.toLowerCase() === "s") {
    event.preventDefault();
    saveButton(target)?.click();
    return;
  }
  // a single-line field has no use for the arrow keys: they leave it for the rows of its table,
  // or of the table of its panel
  if((event.key === "ArrowDown" || event.key === "ArrowUp") && !dialogOpen() &&
     !(event.ctrlKey || event.metaKey || event.altKey || event.shiftKey) &&
     target.matches("input[type=text], input[type=search], input:not([type])")) {
    const table = target.closest("table") ||
      target.closest(".panel")?.querySelector("table:has(tbody tr)");
    if(table) {
      event.preventDefault();
      target.blur();
      if(_row?.closest("table") !== table) selectRow(null);
      useTable(table);
      moveRow(event.key === "ArrowDown" ? 1 : -1);
    }
    return;
  }
  // ignore key presses while typing, combined with modifier keys, or while a dialog is open;
  // a checkbox or a button is no place to type in
  if(event.ctrlKey || event.metaKey || event.altKey || dialogOpen() ||
     target.matches("textarea, select, input:not([type=checkbox], [type=button], [type=submit], " +
       "[type=file])") || target.closest(".cm-editor")) return;
  // a focused control keeps what Enter and Space do to it
  const control = target.matches("a, button, input");
  // 'g' and a letter go to a view
  if(_go && Date.now() - _go < GO_DELAY) {
    _go = 0;
    const view = GO_VIEWS[event.key];
    if(view) {
      event.preventDefault();
      window.location.href = view;
    }
    return;
  }
  // a shortcut may move the focus to a field, which must not receive the key as well
  if([ "g", "n", "e", "l", "j", "k", "Delete" ].includes(event.key)) event.preventDefault();
  if(event.key === "g") {
    _go = Date.now();
  } else if(event.key === "n") {
    newButton()?.click();
  } else if(event.key === "Delete") {
    dropRows();
  } else if(event.key === "Backspace" && !control) {
    event.preventDefault();
    pageButton(text => text === "..")?.click();
  } else if(event.key === "e") {
    _editor?.focus();
  } else if(event.key === "l") {
    const live = document.getElementById("live");
    if(live && !live.disabled) live.click();
  } else if(event.key === "j" || event.key === "k") {
    moveRow(event.key === "j" ? 1 : -1);
  } else if(event.key === "Home" || event.key === "End") {
    event.preventDefault();
    moveRow(event.key === "End" ? Infinity : -Infinity);
  } else if(event.key === "PageDown" || event.key === "PageUp") {
    // the table that is worked with scrolls, not the one that was scrolled last
    event.preventDefault();
    moveRow((event.key === "PageDown" ? 1 : -1) * pageRows(rowTable()));
  } else if(event.key === "/") {
    // prefer the main search field (right panel) over column and log-file filters
    for(const selector of [ "#input", "#resource-filter", "input.filter", "#log-filter" ]) {
      const field = document.querySelector(selector);
      if(field) {
        event.preventDefault();
        field.focus();
        break;
      }
    }
  } else if(event.key === "?") {
    event.preventDefault();
    showShortcuts();
  } else if(event.key === "ArrowDown" || event.key === "ArrowUp") {
    event.preventDefault();
    moveRow(event.key === "ArrowDown" ? 1 : -1);
  } else if(event.key === "ArrowLeft" || event.key === "ArrowRight") {
    event.preventDefault();
    moveTable(event.key === "ArrowRight" ? 1 : -1);
  } else if(event.key === "Enter" && _row?.isConnected && !control) {
    // the row is opened by the link that names it
    event.preventDefault();
    _row.querySelector("a[href]")?.click();
  } else if(event.key === " " && _row?.isConnected && !control) {
    event.preventDefault();
    _row.querySelector("input[type=checkbox]")?.click();
  }
}

/** Views that 'g' and a key go to. */
const GO_VIEWS = { l: "logs", a: "activity", d: "databases", s: "stores", u: "users",
  w: "workspace", x: "settings" };

/** Time in which the key that follows 'g' is expected, in milliseconds. */
const GO_DELAY = 1000;

/** Time at which 'g' was pressed, or 0. */
let _go = 0;

/**
 * Returns the first enabled button of the page whose label is accepted.
 * @param {Function} accept function that tests a label
 * @returns {HTMLElement} button (can be null)
 */
function pageButton(accept) {
  return [ ...document.querySelectorAll(".content button:not(:disabled)") ]
    .find(button => button.offsetParent && accept(button.textContent.trim())) ?? null;
}

/**
 * Returns the button of the page that creates a new entry.
 * @returns {HTMLElement} button (can be null)
 */
function newButton() {
  return pageButton(text => text.startsWith("New"));
}

/**
 * Returns the visible Save buttons below an element, enabled or not.
 * @param {ParentNode} root element or document
 * @returns {HTMLElement[]} buttons
 */
function saveButtons(root) {
  return [ ...root.querySelectorAll("button") ].filter(button =>
    button.offsetParent && button.textContent.trim() === "Save");
}

/**
 * Returns the Save button that Ctrl+S clicks: the one of the open dialog, else the one of the
 * panel that holds the focus, else the first one of the page.
 * @param {HTMLElement} target element that has the focus
 * @returns {HTMLElement} enabled button (can be null)
 */
function saveButton(target) {
  // an open dialog is all that can be saved; a panel with a Save button of its own saves
  // nothing else, even while there is nothing to save
  const dialogs = document.querySelectorAll("dialog[open]");
  const panel = dialogs[dialogs.length - 1] ?? target.closest?.(".panel");
  const own = panel ? saveButtons(panel) : [];
  return (own.length || dialogs.length ? own : saveButtons(document)).
    find(button => !button.disabled) ?? null;
}

/**
 * Indicates whether a button drops or deletes the ticked rows of its table.
 * @param {HTMLElement} button button
 * @returns {boolean} result of check
 */
function dropButton(button) {
  return button.matches("[onclick*=confirmAction]") &&
    /^(Drop|Delete)$/.test(button.textContent.trim());
}

/**
 * Drops or deletes the ticked rows of the table that is worked with, or else the chosen row.
 */
function dropRows() {
  const table = (_row?.isConnected && _row.closest("table")) || (_rowTable?.isConnected && _rowTable);
  const form = table?.closest("form");
  if(!form) return;
  // without a ticked row, the chosen one is ticked; the button asks before it drops anything
  if(!form.querySelector("tbody input[type=checkbox]:checked")) {
    _row?.closest("form") === form && _row.querySelector("input[type=checkbox]")?.click();
  }
  [ ...form.querySelectorAll("button:not(:disabled)") ].find(dropButton)?.click();
}

/** Shortcuts of the editor of a page, as [ key, description ] pairs; a page registers its own. */
const _editor_shortcuts = [];

/** Table row that is chosen with the arrow keys. */
let _row = null;

/** Selector of the chosen row, by which it is found again in a table that was replaced. */
let _rowKey = null;

/** Table that the pointer was last over: the arrow keys move through its rows. */
let _rowTable = null;

/** Id of the panel of the table that was last worked with. */
let _rowPanel = null;

/**
 * Chooses a table row, or none.
 * @param {HTMLElement} row row (can be null)
 */
function selectRow(row) {
  _row?.classList.remove("current");
  _row = row;
  // what names the row, so that it is chosen again when its table is replaced
  const value = row?.querySelector("td input[type=checkbox]")?.value;
  _rowKey = row?.id ? `tr#${CSS.escape(row.id)}` : value !== undefined ?
    `tr:has(> td input[type=checkbox][value="${CSS.escape(value)}"])` : null;
  if(row) {
    row.classList.add("current");
    row.scrollIntoView({ block: "nearest" });
    // a focus outside the row would take the keys back to it: Space would tick another row
    const focused = document.activeElement;
    if(focused?.closest(".content table") && !row.contains(focused)) focused.blur();
  }
}

/**
 * Returns the tables of the page that have rows to choose, in the order of their panels.
 * @returns {Array} tables
 */
function rowTables() {
  return [ ...document.querySelectorAll(".content table:has(tbody tr)") ].filter(t => t.offsetParent);
}

/**
 * Returns the table that is worked with: the one with the focus, the one of the chosen row, the
 * one pointed at last, or else the widest one, which is the main list of the page.
 * @returns {HTMLElement} table (can be undefined)
 */
function rowTable() {
  return document.activeElement?.closest(".content table") ||
    (_row?.isConnected && _row.closest("table")) || (_rowTable?.isConnected && _rowTable) ||
    rowTables().sort((a, b) => b.offsetWidth - a.offsetWidth)[0];
}

/**
 * Makes a table the one that is worked with, and remembers the block that holds it.
 * @param {HTMLElement} table table
 */
function useTable(table) {
  _rowTable = table;
  _rowPanel = table.closest("[id]")?.id ?? null;
}

/**
 * Returns the rows of a table that can be chosen.
 * @param {HTMLElement} table table (can be undefined)
 * @returns {Array} rows
 */
function tableRows(table) {
  // rows that a filter in the client hides are skipped
  return [ ...table?.querySelectorAll("tbody tr") ?? [] ].filter(row => row.offsetParent);
}

/**
 * Moves the chosen row of the table that is worked with.
 * @param {number} step 1 for the next row, -1 for the previous one, ±Infinity for the last or first
 */
function moveRow(step) {
  const rows = tableRows(rowTable());
  if(!rows.length) return;
  // the chosen row, or else the row with the focus, is where the move starts
  const focused = document.activeElement?.closest("tbody tr");
  const index = rows.includes(_row) ? rows.indexOf(_row) : rows.indexOf(focused);
  selectRow(rows[Math.abs(step) === Infinity ? (step > 0 ? rows.length - 1 : 0) :
    index === -1 ? (step > 0 ? 0 : rows.length - 1) :
    Math.min(Math.max(index + step, 0), rows.length - 1)]);
}

/**
 * Returns the number of rows of a table that one page of its panel shows.
 * @param {HTMLElement} table table (can be undefined)
 * @returns {number} number of rows, at least 1
 */
function pageRows(table) {
  const pane = table?.closest(".pane"), row = tableRows(table)[0];
  if(!pane || !row) return 1;
  // the pinned heads and the header take their share of the panel; one row is kept in view
  const visible = pane.clientHeight - (table.tHead?.offsetHeight ?? 0) -
    (parseFloat(getComputedStyle(table).getPropertyValue("--sticky-height")) || 0);
  return Math.max(1, Math.floor(visible / row.offsetHeight) - 1);
}

/**
 * Chooses the first row of the next or the previous table of the page.
 * @param {number} step 1 for the next table, -1 for the previous one
 */
function moveTable(step) {
  const tables = rowTables(), index = tables.indexOf(rowTable());
  const table = tables[Math.min(Math.max(index + step, 0), tables.length - 1)];
  if(table) {
    useTable(table);
    selectRow(tableRows(table)[0] ?? null);
  }
}

/** Shortcuts of the page, as [ key, description, test ] entries; a shortcut with a test is only
    listed if the page offers what it works on. */
const PAGE_SHORTCUTS = [
  [ "G L/A/D/S/U/W/X", "Go to a view (X: Settings)" ],
  [ "/", "Search or filter" ],
  [ "Enter", "Open the chosen row" ],
  [ "Space", "Tick the chosen row" ],
  [ "Del", "Drop or delete the ticked rows, or the chosen one" ],
  [ "Backspace", "Go up one level" ],
  [ "N", "Create a new entry", newButton ],
  [ "L", "Switch the live view on or off", () => document.getElementById("live") ],
  [ "Ctrl+S", "Save the changes", () => saveButtons(document).length ],
  [ "Esc", "Close, clear the message" ],
  [ "?", "Show these shortcuts" ]
];

/** Shortcuts of an editor, as [ key, description ] pairs; see _editor_shortcuts for more. */
const EDITOR_SHORTCUTS = [
  [ "E", "Go to the editor" ],
  [ "Ctrl+F", "Find and replace" ],
  [ "Ctrl+[/]", "Indent less or more" ],
  [ "Alt+↑/↓", "Move the lines up or down" ],
  [ "Ctrl+Shift+K", "Delete the lines" ],
  [ "Ctrl+Space", "Complete the input" ],
  [ "Esc", "Leave the editor" ]
];

/**
 * Shows the keyboard shortcuts: those of the page, and those of its editor if it has one.
 */
function showShortcuts() {
  document.getElementById("shortcuts")?.remove();
  const dialog = document.createElement("dialog");
  dialog.id = "shortcuts";
  const column = (title, shortcuts) => `<div><h3>${title}</h3>` + shortcuts.
    filter(([ , , test ]) => !test || test()).map(([ key, text ]) =>
    `<div class='field'><span><kbd>${key}</kbd></span><div>${text}</div></div>`).join("") + "</div>";
  // laid out like the other dialogs: a heading, a field per shortcut, and a button that closes.
  // The editor is a page of its own, which is created after the page in some views
  const editor = document.querySelector(".content .cm-editor, .content #editor");
  dialog.innerHTML = "<form method='dialog'><h2>Keyboard Shortcuts</h2>" +
    `<div class='${editor ? "field-columns" : ""}'>${column("Page", PAGE_SHORTCUTS)}` +
    (editor ? column("Editor", [ EDITOR_SHORTCUTS[0], ..._editor_shortcuts,
      ...EDITOR_SHORTCUTS.slice(1) ]) : "") +
    "</div><div class='buttons'><button>Close</button></div></form>";
  document.body.append(dialog);
  dialog.showModal();
}

/**
 * Returns the panels that were folded by hand on the current page.
 * @returns {object} collapsed state, by panel label
 */
function storedPanels() {
  // a panel is named by its label, not by its position: a panel that is added, removed or moved
  // in a later version leaves the state of the others alone
  const state = storedJson(pageKey(PANELS_KEY), {}, isRecord);
  return Object.fromEntries(Object.entries(state).filter(([ label, collapse ]) =>
    typeof collapse === "boolean" && _panels.some(panel => panelLabel(panel) === label)));
}

/**
 * Returns the label of a collapsible content panel.
 * @param {HTMLElement} panel panel
 * @returns {string} label (can be null)
 */
function panelLabel(panel) {
  return panel.querySelector(":scope > button.collapse")?.dataset.title ?? null;
}

/**
 * Makes the side-by-side content panels of a page collapsible.
 */
function initPanels() {
  const content = document.querySelector(".content");
  if(!content) return;
  // panels spanning all columns have no track of their own and never collapse
  const panels = [ ...content.children ].filter(p => p.matches(".panel"));
  if(panels.length < 2) return;

  // every panel owns a grid track, whether or not it can be collapsed — unless the page
  // places them itself, which the declared grid area gives away
  _panels = panels;
  _tracked = panels.every(panel => !panel.style.gridArea);

  panels.forEach((panel, p) => {
    // the label of the collapsed strip is the panel's own, or the first word of its heading:
    // what follows a separator names the entry that is shown, which the panel outlives.
    // A panel with neither (the editor panes) stays as it is
    const heading = panel.querySelector("h2, h3");
    const label = panel.dataset.label ?? heading?.textContent.split(/[»:]/)[0].trim();
    if(!label) return;
    const button = document.createElement("button");
    button.type = "button";
    button.className = "collapse";
    // the last panel folds to the right, all others to the left; a panel at the right edge
    // of a page that ends with more than one of them says so itself
    button.dataset.right = panel.dataset.fold === "right" || p === panels.length - 1;
    button.dataset.title = label;
    button.addEventListener("click", () => togglePanel(panel));
    panel.prepend(button);
  });
  // the markup supplies the state of every panel that was not folded by hand
  const state = storedPanels();
  for(const panel of panels) {
    const label = panelLabel(panel);
    if(label) showPanel(panel, state[label] ?? panel.classList.contains("collapsed"));
  }
  applyColumns();
}

/**
 * Collapses or expands a content panel and persists the new state.
 * @param {HTMLElement} panel panel to be toggled
 */
function togglePanel(panel) {
  const collapse = !panel.classList.contains("collapsed");
  showPanel(panel, collapse);
  applyColumns();

  // what is written back is the state of the panels that exist: older entries are dropped
  const state = storedPanels();
  state[panelLabel(panel)] = collapse;
  store(pageKey(PANELS_KEY), JSON.stringify(state));

  remeasure();
  if(!collapse) _panel_opened?.(panel);
}

/**
 * Applies the collapsed state of a content panel.
 * @param {HTMLElement} panel panel
 * @param {boolean} collapse collapsed state
 */
function showPanel(panel, collapse) {
  panel.classList.toggle("collapsed", collapse);

  const button = panel.firstElementChild;
  const right = button.dataset.right === "true";
  const title = button.dataset.title;
  // the arrow points the way the panel will move
  button.textContent = right !== collapse ? "›" : "‹";
  if(collapse) {
    const label = document.createElement("span");
    label.className = "label";
    // the strip is drawn tight around its text: the trailing space keeps the rotated label
    // off the edge, as the one after a heading keeps it off the chevron
    label.textContent = `${title} `;
    button.append(label);
  }
  // a folded panel states what it holds, as its contents are not in view
  const description = collapse && panel.dataset.description;
  button.title = `${collapse ? "Expand" : "Collapse"} ${title}` +
    (description ? `: ${description}` : "");
  button.setAttribute("aria-expanded", !collapse);
}

/**
 * Resizes the grid tracks: a panel with nothing to show gets none, a collapsed one a strip,
 * and the rest share the freed space.
 */
function applyColumns() {
  // a page that places its panels by hand keeps the tracks it declared
  const content = document.querySelector(".content");
  if(!content || !_tracked) return;

  // on narrow screens the panels are stacked; the media query supplies the single column
  const state = p => p.classList.contains("hidden") ? null :
    p.classList.contains("collapsed") ? "min-content" : "";
  const tracks = _panels.map(state);
  if(!stacked() && tracks.some(t => t !== "")) {
    // the panels that stay open keep the width that '--columns' gives them — what the page
    // declared, or what a drag last wrote there — and 'min-content' sizes a folded strip
    // from its rotated label, whatever the font
    const widths = getComputedStyle(content).getPropertyValue("--columns").trim().split(/\s+/);
    content.style.gridTemplateColumns = tracks
      .map((t, i) => t === "" ? widths[i] || "1fr" : t)
      .filter(t => t !== null).join(" ");
  } else {
    // restores the track widths declared by the page
    content.style.removeProperty("grid-template-columns");
  }
}

window.addEventListener("resize", applyColumns);

/**
 * Initializes page-wide interactive behavior.
 */
function ready() {
  measureScrollbar();
  initPanels();
  // statically rendered tables are not marked by their own code
  markTruncated();
  document.addEventListener("keydown", shortcuts);
  document.getElementById("confirm-dialog")?.addEventListener("keydown", answerKey);
  // the labels of the buttons are complete once the page is parsed
  hintShortcuts(document.body);
  document.getElementById("info")?.addEventListener("click", jumpToError);
  initDialogInfo();
  initLive();
  noHistory(document.body);
}

/**
 * Turns off the input history of the browser for the fields of a block; a field that states a
 * value of its own keeps it.
 * @param {Element} block block
 */
function noHistory(block) {
  for(const input of matching(block, "input:not([autocomplete])")) input.autocomplete = "off";
}

/**
 * Prepares the dialogs that repeat the status message: a dialog that is opened starts with the
 * error that the page reports, or with no message; see setText for the messages that follow.
 */
function initDialogInfo() {
  const info = document.getElementById("info");
  new MutationObserver(records => {
    for(const { target } of records) {
      const output = target.matches("dialog[open]") && target.querySelector(".dialog-info");
      if(!output) continue;
      const error = info?.classList.contains("error");
      [ output.className, output.textContent ] = error ?
        [ "dialog-info error", info.textContent ] : [ "dialog-info", "" ];
    }
  }).observe(document.body, { subtree: true, attributeFilter: [ "open" ] });
}

/**
 * Removes query parameters from the address bar, so a page refresh
 * will not repeat outdated info and error messages.
 * @param {...string} names parameter names
 */
function hideParams(...names) {
  setParams(Object.fromEntries(names.map(name => [ name, "" ])));
}

/**
 * Writes query parameters to the address bar, replacing the current step. A parameter with an
 * empty value is dropped.
 * @param {object} params values, by parameter name
 */
function setParams(params) {
  window.history.replaceState(null, "", replaceParams(window.location.href, params));
}

/**
 * Replaces query parameters; parameters with empty values are removed.
 * @param {string} url URL
 * @param {object} params values, by parameter name
 * @returns {string} new url
 */
function replaceParams(url, params) {
  const u = new URL(url);
  for(const [ name, value ] of Object.entries(params)) {
    if(`${value}`) u.searchParams.set(name, value);
    else u.searchParams.delete(name);
  }
  return u.href;
}

/**
 * Writes a selection to the address bar, as a step of its own: the back button returns to what
 * was shown before. A parameter with an empty value is dropped.
 * @param {object} params selected values, by parameter name
 */
function pushParams(params) {
  window.history.pushState({}, "", replaceParams(window.location.href, params));
}

/**
 * Shows the table rows that pass a test, and restates the summary in the words it was rendered with.
 * @param {HTMLElement} container element that holds the table and its summary
 * @param {Iterable<HTMLTableRowElement>} rows rows to be filtered
 * @param {Function} visible tests whether a row is shown
 */
function filterRows(container, rows, visible) {
  let count = 0;
  for(const row of rows) {
    const shown = visible(row);
    row.style.display = shown ? null : "none";
    if(shown) count++;
  }
  const summary = container.querySelector("h3[data-singular]");
  if(summary) summary.textContent = plural(count, summary.dataset.singular, summary.dataset.plural);
}

/**
 * Returns the entry that the server opened as the address named none, and adds it to the address.
 * @param {string} id id of the panel that shows the entry
 * @returns {string} name of the entry, or an empty string
 */
function adoptOpened(id) {
  const name = document.querySelector(`#${id} input[name=name]`)?.value ?? "";
  if(name) setParams({ name });
  return name;
}

/**
 * Registers what a view reads from the address bar: the selection is adopted now, and again
 * whenever the browser steps through the history.
 * @param {Function} adopt reads the selection from the address bar
 * @param {Function} show requests what the selection names
 */
function initSelection(adopt, show) {
  adopt();
  window.addEventListener("popstate", () => { adopt(); show(); });
}

/**
 * Makes the panel grid resizable: a '.resizer' drags a split between two columns, a
 * '.resizer-row' one between two rows. 'data-split' numbers the split of its axis, so
 * handles that sit on the same split drag it together.
 */
function initResizers() {
  _content = document.querySelector(".content");
  if(!_content) return;

  // the page declares the initial tracks; a stored split wins, but only if it still fits the
  // grid: a page that changed its layout must not be sized by what an older one stored
  const split = storedJson(pageKey(SPLIT_KEY), {}, isRecord);
  const style = getComputedStyle(_content);
  const fitting = (tracks, count) =>
    Array.isArray(tracks) && tracks.length === count ? tracks : undefined;
  _split = {
    column: fitting(split.column, style.gridTemplateColumns.split(" ").length),
    // the first row holds the toolbar, which is not resized
    row: fitting(split.row, style.gridTemplateRows.split(" ").length - 1)
  };
  applySplit();
  window.addEventListener("resize", applySplit);

  for(const handle of _content.querySelectorAll(".resizer, .resizer-row")) {
    handle.addEventListener("pointerdown", event => {
      const drag = e => resize(e, handle);
      const stop = e => {
        document.removeEventListener("pointermove", drag);
        document.removeEventListener("pointerup", stop);
        handle.releasePointerCapture(e.pointerId);
        store(pageKey(SPLIT_KEY), JSON.stringify(_split));
      };
      document.addEventListener("pointermove", drag);
      document.addEventListener("pointerup", stop);
      handle.setPointerCapture(event.pointerId);
    });
  }
}

/**
 * Applies the dragged tracks. On narrow screens the panels are stacked, and the
 * tracks declared in style.css take over.
 */
function applySplit() {
  const apply = (name, tracks, prefix) => {
    // on narrow screens the media query stacks the panels; the tracks that the page declared
    // are left alone, as removing them would leave the grid without any at all
    if(tracks && !stacked()) {
      _content.style.setProperty(name, prefix + tracks.map(t => `${t}fr`).join(" "));
    }
  };
  apply("--columns", _split.column, "");
  // the first row holds the toolbar, which keeps the height it needs
  apply("--rows", _split.row, "auto ");
  // a dragged width is only a weight in '--columns'; what the grid renders is derived from it
  // by applyColumns, so that has to run again — its inline value would freeze the drag
  applyColumns();
}

/**
 * Moves a split to the pointer. What the dragged panel gains is taken from every panel behind
 * it, in proportion to the space each of them has: dragging the first split must not squeeze
 * its neighbour while the panels beyond it keep their width.
 * @param {Event} e pointer event
 * @param {HTMLElement} handle dragged handle
 */
function resize(e, handle) {
  const row = handle.matches(".resizer-row");
  const style = getComputedStyle(_content);
  // used track sizes, in pixels; written back as weights, which keeps the layout
  const tracks = (row ? style.gridTemplateRows : style.gridTemplateColumns).split(" ").map(parseFloat);
  const gap = parseFloat(row ? style.rowGap : style.columnGap) || 0;
  // the first row is the toolbar and keeps its height; all columns are resized
  const first = (row ? 1 : 0) + Number(handle.dataset.split ?? 0);

  const rect = _content.getBoundingClientRect();
  let start = row ? rect.top : rect.left;
  for(let t = 0; t < first; t++) start += tracks[t] + gap;

  // the tracks behind the split give way together and shrink in proportion, so the smallest
  // of them is the one that reaches the minimum first and sets the limit
  const after = tracks.slice(first + 1);
  const rest = after.reduce((a, b) => a + b, 0);
  const room = rest * (1 - MIN_PANEL_SIZE / Math.min(...after));
  const size = Math.min(tracks[first] + room, Math.max(MIN_PANEL_SIZE,
    (row ? e.clientY : e.clientX) - start));

  const delta = size - tracks[first];
  tracks[first] = size;
  after.forEach((track, t) => { tracks[first + 1 + t] = track - delta * track / rest; });

  _split[row ? "row" : "column"] = tracks.slice(row ? 1 : 0);
  applySplit();
}
