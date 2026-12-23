/** Workspace: file handling, queries and their results. */

/** Path of the endpoint that runs the queries of this view and serves its file panel. */
const WORKSPACE_WS = "/workspace";

/** Id of the job of the query that is currently evaluated in the editor panel. */
let _job;

/** File names that are treated as XQuery. The suffixes are the server's ($utils:XQUERY-REGEX);
    a list of its own here would go stale the day one is added. */
const XQUERY_SUFFIXES =
  new RegExp(document.documentElement.dataset.xquery ?? "^$", "i");

/** localStorage key prefix for unsaved editor drafts; see draftKey. */
const DRAFT = "dba-draft:";

/** localStorage key for the directory of the file panel. */
const DIR_KEY = "dba-dir";

/** localStorage keys for the open documents and the one that is shown. */
const TABS_KEY = "dba-tabs";
const TAB_KEY = "dba-tab";

/** localStorage key for the 'Query Info' preference. */
const QUERY_INFO_KEY = "dba-query-info";

/** Documents that are open in the editor, in tab order. A tab is { dir, name, id, saved,
    edited, state }: its identity, the number that tells unnamed documents apart, its on-disk
    content, whether the user typed in it, and the editor state that restores it (undefined
    until the file has been read; a plain string if CodeMirror is unavailable). */
let _tabs = [];

/** Number of the next document. */
let _nextId = 1;

/** Index of the active tab. */
let _tab = 0;

/** What the tab strip currently shows, so that typing does not rebuild it. */
let _strip;

/** Whether the editor is currently written to by the code, not by the user. */
let _writing = false;

/** Document whose content is awaited; a response for another one is outdated. */
let _opening;

/** Document whose file was last scrolled into view in the file panel. */
let _revealed;

/** State of the listed files when the imported modules were last read. */
let _stamp;

/** Requests for imported modules that are not answered yet, by their parameters. */
const _modules = new Map();
/** Modules that were answered, by request: their content is not sent again while they stay the same. */
const _contents = new Map();
/** Number of modules that are kept; the one that was not asked for the longest is dropped first. */
const CONTENTS = 100;

/**
 * Returns the active document.
 * @returns {object} tab
 */
function tab() {
  return _tabs[_tab];
}

/**
 * Creates a document.
 * @param {string} dir directory; ignored for an unnamed document, which has none yet
 * @param {string} name file name; empty for an unnamed document
 * @returns {object} tab
 */
function newTab(dir, name) {
  return { dir: name ? dir : "", name, id: _nextId++, saved: "", edited: false,
    state: undefined };
}

/**
 * Opens an empty document.
 */
function newFile() {
  captureTab();
  _tabs.push(newTab("", ""));
  _tab = _tabs.length - 1;
  applyTab();
  storeTabs();
  setText("", "");
}

/**
 * Returns the text of a document: the editor holds the active one, the others their state.
 * @param {object} t tab
 * @returns {string} text
 */
function tabText(t) {
  if(t === tab()) return editorValue();
  return typeof t.state === "string" ? t.state : t.state?.doc.toString() ?? "";
}

/**
 * Indicates whether a document holds unsaved work.
 * @param {object} t tab
 * @returns {boolean} modified state
 */
function tabModified(t) {
  return t.edited && tabText(t) !== t.saved;
}

/**
 * Persists the open documents. Only their identity is stored: the contents are read again,
 * and unsaved work is already kept as a draft.
 */
function storeTabs() {
  store(TABS_KEY, JSON.stringify(_tabs.map(t => ({ dir: t.dir, name: t.name, id: t.id }))));
  store(TAB_KEY, _tab);
}

/**
 * Returns the label of a document: its file name, or a name that one could be saved under.
 * The first unnamed document is 'file', the ones after it are numbered.
 * @param {object} t tab
 * @returns {string} label
 */
function tabLabel(t) {
  if(t.name) return t.name;
  const n = _tabs.filter(u => !u.name).indexOf(t);
  return n > 0 ? `file${n + 1}` : "file";
}

/**
 * Draws the tab strip.
 */
function renderTabs() {
  const strip = document.getElementById("tabs");
  if(!strip) return;
  // this runs on every keystroke: rebuild only when something it shows has changed
  const signature = JSON.stringify(_tabs.map((t, i) =>
    [ t.dir, t.name, i === _tab, tabModified(t) ]));
  if(signature === _strip) return;
  _strip = signature;

  strip.replaceChildren(..._tabs.map((t, i) => {
    const button = document.createElement("button");
    button.type = "button";
    button.className = "tab";
    button.setAttribute("role", "tab");
    const edited = tabModified(t);
    button.classList.toggle("active", i === _tab);
    button.setAttribute("aria-selected", i === _tab);
    button.title = t.name ? t.dir + t.name : "New file";
    // file names are user input: they are text, never markup
    const label = document.createElement("span");
    label.textContent = tabLabel(t);
    const close = document.createElement("span");
    close.className = "close";
    close.textContent = "\u00d7";
    // a pointer control: the keyboard closes a document with its shortcut
    close.setAttribute("aria-hidden", "true");
    close.addEventListener("click", event => {
      event.stopPropagation();
      closeTab(i);
    });
    button.append(label);
    // unsaved work is marked after the name, in a span of its own: a name that is too long
    // is clipped, and would take the marker with it
    if(edited) {
      const mark = document.createElement("span");
      mark.textContent = "*";
      button.append(mark);
    }
    button.append(close);
    button.addEventListener("click", () => selectTab(i));
    // a middle click closes the tab, as it does in the browser itself
    button.addEventListener("auxclick", event => {
      if(event.button === 1) closeTab(i);
    });
    return button;
  }));
  markOpenFiles();
}

/**
 * Marks the files of the file panel that are open in a tab, and scrolls the file of the active
 * document into view once it has been activated.
 */
function markOpenFiles() {
  const dir = filesDir(), active = tab();
  const open = new Map(_tabs.filter(t => t.name && t.dir === dir).map(t => [ t.name, t ]));
  let selected;
  for(const link of document.querySelectorAll("#files-panel a[data-name]")) {
    const t = open.get(link.dataset.name);
    link.classList.toggle("open", Boolean(t));
    link.classList.toggle("modified", Boolean(t && tabModified(t)));
    link.classList.toggle("selected", Boolean(t) && t === active);
    if(t && t === active) selected = link;
  }
  // a document is revealed once: the panel is refreshed while a job runs, and must not jump
  const key = active ? active.dir + active.name : "";
  if(selected && key !== _revealed) {
    _revealed = key;
    selected.closest("tr")?.scrollIntoView({ block: "nearest" });
  }
}

/**
 * Keeps what the editor shows in the active document, so that switching back restores it,
 * with its undo history.
 */
function captureTab() {
  const t = tab();
  if(t) t.state = _editor.view?.state ?? editorValue();
}

/**
 * Shows the state of the active document in the editor.
 */
function applyTab() {
  const t = tab();
  // an unnamed document that was never shown holds its unsaved draft, if it kept one; a file
  // that was never shown is read from disk, and its draft is applied there
  const draft = t.state === undefined && !t.name ? stored(draftKey(t)) : null;
  writing(() => {
    if(_editor.view && t.state && typeof t.state !== "string") {
      _editor.view.setState(t.state);
    } else {
      _editor.setValue(typeof t.state === "string" ? t.state : draft ?? "");
      _editor.clearHistory();
    }
  });
  if(draft) t.edited = true;
  showTab();
  // the imports of this document may read like those of the last one, but lead elsewhere
  _editor.refreshModules?.();
}

/**
 * Refreshes what the strip shows of the active document, and returns the focus to the editor.
 */
function showTab() {
  refreshTab();
  _editor.focus();
}

/**
 * Refreshes the strip, the buttons and the language of the editor for the active document.
 */
function refreshTab() {
  _editor.setLanguage?.(fileLanguage(tab()?.name, editorValue()));
  renderTabs();
  checkButtons();
}

/**
 * Shows another document, reading its content if this is the first time it is shown.
 * @param {number} index tab index
 * @param {string} [content] content of the file, if it has just been read
 * @returns {Promise|undefined} promise if the content is being read
 */
function selectTab(index, content) {
  if(index === _tab || !_tabs[index]) return;
  captureTab();
  _tab = index;
  const t = tab();
  // show the document before its content arrives: while the editor still held the previous one,
  // an edit would be saved as a draft of this one
  applyTab();
  const loading = t.state === undefined && t.name ? loadTab(t, content) : undefined;
  storeTabs();
  return loading;
}

/**
 * Closes a document, asking what to do with unsaved work: whether to keep it, throw it away,
 * or leave the document open after all.
 * @param {number} index tab index
 * @returns {Promise} promise
 */
async function closeTab(index) {
  const t = _tabs[index];
  // closing the only, empty unnamed document would just open another one
  if(!t || _tabs.length === 1 && !t.name && !tabModified(t)) return;
  if(tabModified(t)) {
    // ask about the document the user is looking at
    if(index !== _tab) selectTab(index);
    const answer = await askQuestion(`Save changes to ${tabLabel(t)}?`,
      [ [ "yes", "Save" ], [ "no", "Don’t Save" ], [ "", "Cancel" ] ]);
    // the question was about closing as much as about saving: cancelling closes nothing
    if(!answer) return;
    if(answer === "yes") {
      // a failed save must not take the document with it
      if(!await saveFile()) return;
    } else {
      store(draftKey(t), null);
    }
    index = _tabs.indexOf(t);
  }
  const active = index === _tab;
  if(active) captureTab();
  _tabs.splice(index, 1);
  // there is always a document: the last one that closes leaves an unnamed one
  if(!_tabs.length) _tabs.push(newTab("", ""));
  if(index < _tab) _tab--;
  if(_tab >= _tabs.length) _tab = _tabs.length - 1;
  if(active) applyTab();
  else renderTabs();
  storeTabs();
  setText("", "");
}

/**
 * Shows the details of the running query over the view; a click with Ctrl or Cmd opens them in
 * the activity view, in a browser tab of its own.
 * @param {Event} event click event
 */
function openJob(event) {
  if(!_job) return;
  if(event.ctrlKey || event.metaKey) {
    window.open(`activity?job=${encodeURIComponent(_job)}`, "_blank");
  } else {
    selectJob(_job);
  }
}

/**
 * Remembers the job of the running query; the Job button jumps to its details.
 * @param {string} id job id; if omitted, no query is running
 */
function setJob(id) {
  _job = id;
  setDisabled("job", !id);
}

/**
 * Returns the directory of the file panel. It is remembered by the browser and outlives the
 * session; the server resolves what is sent and answers with the directory it resolved.
 * @returns {string} directory, empty before the first panel was rendered
 */
function filesDir() {
  return stored(DIR_KEY, "");
}

/**
 * Shows another directory in the file panel.
 * @param {string} dir directory
 */
function changeDir(dir) {
  refreshFiles(undefined, dir);
}

/**
 * Enters a directory next to the shown one; the server resolves the step.
 * @param {string} name name of a subdirectory, or '..' for the parent
 */
function enterDir(name) {
  changeDir(`${filesDir()}/${name}`);
}

/**
 * Renames an entry of the file panel in place: the chosen row, or else the single ticked one.
 */
function renameEntry() {
  const panel = document.getElementById("files-panel");
  const ticked = [ ...panel.querySelectorAll("tbody input[type=checkbox]:checked") ];
  const row = _row?.isConnected && panel.contains(_row) ? _row :
    ticked.length === 1 ? ticked[0].closest("tr") : null;
  const label = row?.querySelector("a[data-name], .too-large");
  if(!label) {
    showError("Choose or tick a single entry to rename it.");
    return;
  }
  const name = row.querySelector("input[type=checkbox]").value;
  const field = document.createElement("input");
  field.type = "text";
  field.className = "rename";
  field.value = name;
  field.setAttribute("aria-label", `New name of ${name}`);
  label.replaceWith(field);
  field.focus();
  // the name is selected without its suffix, as in a file manager
  const dot = name.lastIndexOf(".");
  field.setSelectionRange(0, dot > 0 ? dot : name.length);

  let done = false;
  const finish = async commit => {
    if(done) return;
    done = true;
    const to = field.value.trim();
    if(!commit || !to || to === name) {
      field.replaceWith(label);
      return;
    }
    try {
      await request(`workspace/rename?${new URLSearchParams({ name, to, dir: filesDir() })}`);
      renamed(name, to);
      setText(`“${name}” was renamed to “${to}”.`, "info");
    } catch(response) {
      field.replaceWith(label);
      showError(response);
    }
    refreshFiles();
  };
  field.addEventListener("keydown", event => {
    // the keys must neither submit the form nor reach the shortcuts of the page
    event.stopPropagation();
    if(event.key === "Enter" || event.key === "Escape") {
      event.preventDefault();
      finish(event.key === "Enter");
    }
  });
  field.addEventListener("blur", () => finish(true));
}

/**
 * Adopts a renamed entry of the file panel in the open documents and their drafts.
 * @param {string} name old name
 * @param {string} to new name
 */
function renamed(name, to) {
  const dir = filesDir(), from = dir + name, sep = dir.slice(-1);
  for(const t of _tabs) {
    // a renamed file, or a file below a renamed directory
    const moved = t.name && t.dir === dir && t.name === name ? { name: to } :
      t.dir.startsWith(from + sep) ? { dir: dir + to + t.dir.slice(from.length) } : null;
    if(!moved) continue;
    const key = draftKey(t), draft = stored(key);
    Object.assign(t, moved);
    if(draft !== null) {
      store(key, null);
      store(draftKey(t), draft);
    }
  }
  storeTabs();
  refreshTab();
  modulesChanged();
}

/**
 * Requests the file panel, keeping the sort order it shows. The answer is pushed back over the
 * connection that the view already opened for its queries; showMessage fills the panel.
 * @param {string} sort sort key; if omitted, the shown order is kept
 * @param {string} dir directory; if omitted, the shown directory is kept
 */
function refreshFiles(sort, dir) {
  requestPanel(WORKSPACE_WS, "files-panel", { type: "files", dir: dir ?? filesDir() }, sort);
}

/**
 * Evaluates a query in the editor panel. The query is sent to the server, which pushes back the
 * result or the error; see showMessage.
 */
function runQuery() {
  if(document.getElementById("run").disabled) return;
  _editor?.focus();

  setDisabled("stop", true);
  setText("", "");
  setRunInfo("");
  hidePreview();

  sendRequest(WORKSPACE_WS, {
    type: "run",
    query: editorValue(),
    indent: indentOn(),
    // relative paths in the query resolve against the opened file, or against the directory
    dir: tabDir(),
    file: tab()?.name ?? ""
  });
}

/**
 * Shows the result of a query.
 * @param {object} json message with the result, its number of items, and its evaluation time
 */
function showResult(json) {
  setText("Query was successful.", "info");
  _output.setLanguage?.(contentLanguage(json.result, "text"));
  _output.setValue(json.result);
  document.getElementById("output-hint").hidden = true;
  const items = json.items;
  document.getElementById("result-label").textContent =
    items === undefined ? "Result" : `Result (${plural(items, "item")})`;
  setRunInfo(json.time ? `Runtime: ${json.time}` : "");
  showInfo(json.info);
}

/**
 * Shows an image in the result panel, or a note if it cannot be displayed.
 * @param {object} t tab of the file
 */
function showPreview(t) {
  const preview = document.getElementById("output-preview");
  _output.setValue("");
  preview.onerror = () => {
    hidePreview();
    _output.setValue(`${t.name}: no preview available.`);
  };
  preview.alt = t.name;
  preview.src = `file-raw?${new URLSearchParams({ name: t.name, dir: t.dir })}`;
  preview.hidden = false;
  document.getElementById("output-hint").hidden = true;
  document.getElementById("result-label").textContent = `Preview: ${t.name}`;
  setRunInfo("");
}

/**
 * Hides the preview of a file, and gives the result panel back to the query results.
 */
function hidePreview() {
  const preview = document.getElementById("output-preview");
  preview.onerror = null;
  preview.removeAttribute("src");
  preview.hidden = true;
  document.getElementById("result-label").textContent = "Result";
}

/**
 * Reports a failed query at the end of the toolbar, with the position that showError found.
 * @param {string} info rendered query information (empty if none was collected)
 */
function showRunError(info) {
  const { line, column } = document.getElementById("info").dataset;
  setRunInfo(line ? `Error in line ${line}, column ${column}` : "Error", true,
    line ? { line: Number(line), column: Number(column) } : undefined);
  showInfo(info);
}

/**
 * Shows the outcome of the last run at the end of the toolbar.
 * @param {string} text outcome (empty to clear it)
 * @param {boolean} failed whether the run failed
 * @param {object} position error position ({ line, column }), if a click should jump to it
 */
function setRunInfo(text, failed, position) {
  const info = document.getElementById("run-info");
  info.textContent = text;
  info.classList.toggle("failed", Boolean(failed));
  const locatable = Boolean(position && _locate);
  info.classList.toggle("locatable", locatable);
  info.onclick = locatable ? () => _locate(position.line, position.column) : null;
}

/**
 * Adopts the information of the last query.
 * @param {string} info rendered query information (empty if none was collected)
 */
function showInfo(info) {
  document.getElementById("info-panel").innerHTML = info ?? "";
}

/**
 * Opens or closes the query information.
 */
function showInfoPanel() {
  const on = document.getElementById("query-info").checked;
  // a panel is folded away by its class: the layout gives every panel a 'display'
  document.getElementById("info-view").classList.toggle("hidden", !on);
  document.getElementById("info-resizer").hidden = !on;
  document.querySelector(".content").classList.toggle("info-closed", !on);
}

/**
 * Indicates whether the query information is shown.
 * @returns {boolean} state of the switch
 */
function queryInfoOn() {
  return stored(QUERY_INFO_KEY) === "yes";
}

/**
 * Persists the 'Query Info' preference and opens or closes the information panel.
 */
function queryInfoChanged() {
  store(QUERY_INFO_KEY, document.getElementById("query-info").checked ? "yes" : "no");
  showInfoPanel();
}

/**
 * Indicates whether the editor content can be run: an unnamed document, or a file that is
 * named like an XQuery file.
 * @returns {boolean} runnable state
 */
function runnable() {
  const t = tab();
  return !t || !t.name || XQUERY_SUFFIXES.test(t.name);
}

/**
 * Chooses the editor language from the file name: XQuery (see runnable), else by suffix or
 * compound template suffix, else by content for unnamed documents, else plain text.
 * @param {string} name file name (may be empty)
 * @param {string} text editor content
 * @returns {string} language for _editor.setLanguage
 */
function fileLanguage(name, text) {
  if(name) {
    const lower = name.toLowerCase();
    if(XQUERY_SUFFIXES.test(lower)) return "xquery";
    if(suffixed(lower, [ "xml", "xsd", "xsl", "xslt", "svg", "rng", "rdf", "wsdl", "xhtml" ])) return "xml";
    if(suffixed(lower, [ "html", "htm" ])) return "html";
    if(suffixed(lower, [ "json" ])) return "json";
  } else {
    return contentLanguage(text, "xquery");
  }
  return "text";
}

/**
 * Indicates whether a file name ends in or wraps a known suffix, as in index.html.template.
 * @param {string} name lower-case file name
 * @param {Array<string>} suffixes suffixes
 * @returns {boolean} result
 */
function suffixed(name, suffixes) {
  return suffixes.some(suffix => name.endsWith(`.${suffix}`) || name.includes(`.${suffix}.`));
}

/**
 * Guesses the language of a text from its first character: what is neither markup nor JSON is
 * an editor document, which is XQuery, or a serialized result, which is plain text.
 * @param {string} text text
 * @param {string} fallback language of a text that gives nothing away
 * @returns {string} language for setLanguage
 */
function contentLanguage(text, fallback) {
  const s = (text || "").replace(/^\s+/, "");
  if(s[0] === "{" || s[0] === "[") return "json";
  if(s[0] === "<") {
    // an HTML document announces itself; any other markup is XML
    return /^<!doctype\s+html\b/i.test(s) || /^<html(?:\s|>|$)/i.test(s) ? "html" : "xml";
  }
  return fallback;
}

/**
 * Opens a file in a tab of its own; a file that is already open is shown again.
 * @param {string} file file name
 * @param {string} dir directory of the file; if omitted, the one the file panel shows
 * @returns {Promise|undefined} promise if the content is being read
 */
function openFile(file, dir, content) {
  const from = dir ?? filesDir();
  const open = _tabs.findIndex(t => t.name === file && t.dir === from);
  if(open > -1) return selectTab(open, content);
  captureTab();
  const opened = newTab(from, file);
  // an unnamed document that was never used is replaced, rather than left behind
  if(tab() && !tab().name && !tab().edited && !editorValue()) {
    Object.assign(tab(), opened);
  } else {
    _tabs.push(opened);
    _tab = _tabs.length - 1;
  }
  // as in selectTab: the editor must not hold another document while this one is read
  applyTab();
  return loadTab(tab(), content);
}

/**
 * Reads the content of a document and shows it.
 * @param {object} t tab
 * @param {string} [content] content of the file, if it has just been read
 * @returns {Promise} promise
 */
async function loadTab(t, content) {
  const key = _opening = t.dir + t.name;
  try {
    const disk = content ?? await request(`editor-open?${new URLSearchParams({ name: t.name, dir: t.dir })}`);
    // drop the answer of a request that was superseded by a newer one
    if(_opening !== key || t !== tab()) return;
    // set the baseline before setValue, whose synchronous change event runs saveDraft
    t.saved = disk;
    writing(() => _editor.setValue(disk));
    _editor.clearHistory();
    // the editor normalizes line endings: take the baseline back from it, or every file that
    // is stored with CRLF would count as modified the moment it is opened
    t.saved = editorValue();
    t.edited = false;
    t.loaded = true;
    showTab();
    // apply a newer unsaved draft on top of the saved file (undo reverts to disk)
    applyDraft(t);
    storeTabs();
  } catch(response) {
    // the file is gone or unreadable. An unsaved draft stays in its tab, and can be saved again;
    // a tab without one is dropped, so it is not requested again. The tab is unedited, so
    // closing it asks nothing; its message is awaited, then replaced by the error
    t.saved = "";
    if(t === tab() && applyDraft(t)) storeTabs();
    else await closeTab(_tabs.indexOf(t));
    // an image is previewed instead
    if(response.status === 415) showPreview(t);
    else showError(response, t.name);
  }
}

/**
 * Shows the unsaved draft of the active document if it differs from the saved text.
 * @param {object} t tab
 * @returns {boolean} whether a draft was applied
 */
function applyDraft(t) {
  const draft = stored(draftKey(t));
  if(draft === null || draft === t.saved) return false;
  writing(() => _editor.setValue(draft));
  // the document differs from the file: mark it
  t.edited = true;
  showTab();
  return true;
}

/**
 * Fills the editor from the code, which is no edit of the user: what is written here brings no
 * draft with it, and leaves the document as modified as it was.
 * @param {Function} fill function that writes to the editor
 */
function writing(fill) {
  _writing = true;
  try {
    fill();
  } finally {
    _writing = false;
  }
}

/**
 * Saves the active document. An unnamed one is named first; it is stored in the directory
 * the file panel shows, as is a document that is saved under another name.
 * @param {boolean} saveAs ask for a name, whether or not the document has one
 * @returns {Promise} promise, resolved with true if the document was saved
 */
async function saveFile(saveAs) {
  const t = tab();
  if(!t) return false;
  let name = t.name;
  if(!name || saveAs) {
    // the label of an unnamed document is a name it can be saved under
    name = await promptDialog("Name of the file:", "Save", tabLabel(t));
    if(!name) return false;
    // append file suffix
    if(!name.includes(".")) name += ".xq";
  }
  const dir = saveAs ? filesDir() : tabDir();
  const text = editorValue();
  // the document is renamed below: its draft is dropped under both keys
  const key = draftKey(t);
  // the file of the document is replaced; any other one only if the user agrees
  let replace = dir === t.dir && name === t.name;
  try {
    const save = () => request(`editor-save?${new URLSearchParams({ name, dir, replace })}`, text);
    try {
      await save();
    } catch(response) {
      if(response.status !== 409) throw response;
      if(!await confirmDialog(`Replace “${name}”?`, "Replace")) return false;
      replace = true;
      await save();
    }
    Object.assign(t, { dir, name, saved: text, edited: false });
    store(key, null);
    store(draftKey(t), null);
    t.loaded = true;
    showTab();
    modulesChanged();
    setText("File was saved.", "info");
    storeTabs();
    refreshFiles();
    return true;
  } catch(response) {
    showError(response, name);
    return false;
  }
}

/**
 * Returns the directory of the active document: its own, or the one the file panel shows if
 * the document has no name yet. Not to be confused with filesDir, which is the panel's.
 * @returns {string} directory
 */
function tabDir() {
  return tab()?.dir || filesDir();
}

/**
 * Returns the modules of an import of the active document, for the editor: one for each location
 * hint, or the one in the repository. The relative hints refer to the location of the document.
 * @param {object} request namespace, hints, declared base URI, and path in the repository
 * @returns {Promise} promise, resolved with the modules; null where there is none
 */
function loadModules({ hints, baseUri, repositoryPath }) {
  // the editor shows the active document at the time of the call, not necessarily later on
  const location = { dir: tabDir(), base: baseUri ?? "" };
  const sites = hints.length ? hints.map(hint => ({ hint })) : [ { path: repositoryPath } ];
  return Promise.all(sites.map(site => loadModule(new URLSearchParams({ ...location, ...site }))));
}

/**
 * Returns a module. If it is open in a tab with unsaved changes, or has a draft, that is its
 * text, as unsaved changes count; otherwise it is the content of the file.
 * @param {URLSearchParams} params location of the importing document, and the import
 * @returns {Promise} promise, resolved with the module, or null
 */
async function loadModule(params) {
  const key = String(params);
  let answer = _modules.get(key);
  if(!answer) {
    const known = _contents.get(key);
    const query = known ? `${key}&${new URLSearchParams({ stamp: known.stamp })}` : key;
    answer = request(`editor-module?${query}`).then(JSON.parse).then(module => {
      // removed first: a map lists its keys in the order in which they were added
      _contents.delete(key);
      if(module.name !== undefined) {
        // the content is missing if the file is still the one that is known
        module.content ??= known.content;
        _contents.set(key, module);
        if(_contents.size > CONTENTS) _contents.delete(_contents.keys().next().value);
      }
      return module;
    });
    _modules.set(key, answer);
    // an answer is not kept: the file may be changed at any time
    // the map may have been cleared, and hold a newer request by now
    answer.finally(() => {
      if(_modules.get(key) === answer) _modules.delete(key);
    }).catch(() => {});
  }
  const { dir, name, content } = await answer;
  if(name === undefined) return null;
  const open = _tabs.find(t => t.dir === dir && t.name === name);
  // a tab that was restored, but never shown, has no text yet: it may have a draft
  const text = open?.loaded ? tabModified(open) ? tabText(open) : content
    : stored(draftKey({ dir, name })) ?? content;
  return { id: dir + name, dir, name, text, content };
}

/**
 * Opens an imported module in a tab of its own, and selects what was asked for.
 * @param {object} module module, as returned by loadModule
 * @param {number} begin start of the selection
 * @param {number} end end of the selection; 0 to show the module as it is
 * @returns {Promise} promise
 */
async function openModule({ dir, name, content }, begin, end) {
  // the offsets refer to the content that was read, which therefore is not read again
  await openFile(name, dir, content);
  // a tab without unsaved work that shows an older state of the file is brought up to date
  const t = tab();
  if(t?.dir === dir && t.name === name && t.loaded && !tabModified(t) &&
      t.saved !== content.replace(/\r\n?/g, "\n")) await loadTab(t, content);
  // another document may have been chosen while this one was read
  if(end && tab()?.dir === dir && tab().name === name) _editor.select(begin, end);
}

/**
 * Has the imported modules read again.
 */
function modulesChanged() {
  _modules.clear();
  _editor?.refreshModules?.();
}

/**
 * Returns the key under which the unsaved draft of a document is kept. A named document is
 * known by its path, so that reopening the file restores its draft, and files of the same name
 * in two directories keep two drafts; unnamed documents are told apart by their number.
 * @param {object} t tab
 * @returns {string} key
 */
function draftKey(t) {
  return DRAFT + (t.name ? t.dir + t.name : "#" + t.id);
}

/**
 * Persists the editor buffer as a local draft, or drops it once it matches the saved file.
 */
function saveDraft() {
  const t = tab();
  if(!t) return;
  const content = editorValue();
  store(draftKey(t), content === t.saved ? null : content);
}

/**
 * Refreshes the editor buttons.
 */
function checkButtons() {
  setDisabled("run", !runnable());
  // an unchanged document has nothing to save; a copy of it can be saved at any time
  setDisabled("save", !(tab() && tabModified(tab())));
  setDisabled("saveas", !editorValue());
}

/** An upload that replaces files of the listed directory asks first, as Save as does. The check
    runs before the form announces the upload, and the confirmed form is submitted again. */
document.addEventListener("submit", event => {
  const form = event.target;
  if(form.getAttribute("action") !== "workspace/upload") return;
  if(form.dataset.confirmed) {
    delete form.dataset.confirmed;
    return;
  }
  const listed = new Set([ ...document.querySelectorAll("#files-panel input[name=name]") ].
    map(input => input.value));
  const upload = document.getElementById("upload");
  const taken = [ ...upload.files ].filter(file => listed.has(file.name));
  if(!taken.length) return;
  event.preventDefault();
  event.stopImmediatePropagation();
  const message = taken.length === 1 ? `Replace “${taken[0].name}”?` :
    `Replace ${plural(taken.length, "file")}?`;
  confirmDialog(message, "Replace").then(ok => {
    if(ok) {
      form.dataset.confirmed = "true";
      form.requestSubmit();
    } else {
      upload.value = "";
    }
  });
}, true);

/** A double click on a name cell beside its link renames the entry: the link itself opens it. */
document.addEventListener("dblclick", event => {
  const cell = event.target.closest?.("#files-panel td");
  if(!cell?.querySelector("a[data-name], .too-large") || event.target.closest("a, input")) return;
  selectRow(cell.closest("tr"));
  renameEntry();
});

/** The queries of the view run on the endpoint that also serves its file panel; the job of a
    query that is given up is gone with it. */
_query_path = WORKSPACE_WS;
_query_stopped = () => {
  _editor?.focus();
  setJob();
};

/** The editor of the Workspace view runs queries, tracks edits and keeps drafts. */
_editor_run = runQuery;
_editor_modules = { load: loadModules, open: openModule };
_editor_changed = () => {
  // content the code wrote is not an edit, and must not be saved as a draft
  if(_writing) return;
  if(tab()) tab().edited = true;
  refreshTab();
  saveDraft();
};

/** The sort links of the file panel are followed in place; the panel lists a directory as a
    whole, so it has no pages. */
followPanelLinks({ "files-panel": sort => refreshFiles(sort) });

/** The chooser of a file panel that has just arrived shows the directory the server resolved:
    that is the one that is remembered. A file whose job is running offers to stop it until the
    job has ended: the panel is asked for again until then, as a live view would be. */
_panel_filled["files-panel"] = () => {
  store(DIR_KEY, document.getElementById("dir").value);
  markOpenFiles();
  // files may have been added, replaced or deleted. The panel is also filled again while a job
  // runs: the modules are only read again if a file has changed
  const { stamp } = document.querySelector("#files-panel form").dataset;
  if(stamp !== _stamp) {
    _stamp = stamp;
    modulesChanged();
  }
  scheduleLive(() => refreshFiles(),
    document.querySelector("#files-panel button.stop") !== null);
};

/** The file panel is filled by showMessage; what is left is the job of a query and its
    outcome. */
_handlers[WORKSPACE_WS] = json => {
  if(json.type === "job") {
    setJob(json.id);
  } else if(json.type !== "panel") {
    // the query has ended: the job is gone, and there is nothing left to jump to
    setJob();
    if(json.type === "result") showResult(json);
    // the error is reported by showMessage, which found its position; its information belongs
    // to the pane
    else if(json.type === "error") showRunError(json.info);
  }
};

/**
 * Handles the keyboard shortcuts of the view, which also work while the editor is focused.
 * @param {Event} event keydown event
 */
function workspaceKeys(event) {
  if(dialogOpen()) return;
  const key = event.key.toLowerCase();
  const ctrl = event.ctrlKey || event.metaKey;
  // Alt is the key of all actions of the view; Ctrl+S is the shortcut of every page (see
  // shortcuts), Ctrl+Shift+S and Ctrl+Enter are known from elsewhere
  let action;
  if((event.altKey ? !ctrl : ctrl && event.shiftKey) && key === "s") {
    // the browser must not offer to save the page, whether or not there is anything to save
    action = () => document.getElementById(event.shiftKey ? "saveas" : "save").click();
  } else if(event.altKey && !ctrl && key === "enter") {
    action = runQuery;
  } else if(event.altKey && !ctrl && key === "n") {
    action = newFile;
  } else if(event.altKey && !ctrl && key === "w") {
    action = () => closeTab(_tab);
  } else if(event.altKey && !ctrl && (key === "pageup" || key === "pagedown")) {
    action = () => selectTab(_tab + (key === "pagedown" ? 1 : -1));
  } else if(key === "f2" && !event.altKey && !ctrl &&
      !event.target.closest?.("input, select, textarea, .cm-editor")) {
    action = renameEntry;
  }
  if(action) {
    event.preventDefault();
    action();
  }
}

/** The shortcuts of the view, as the overview of the shortcuts lists them. */
_editor_shortcuts.push(
  [ "Alt+Enter", "Run the query (also Ctrl+Enter)" ],
  [ "Alt+S", "Save" ],
  [ "Alt+Shift+S", "Save as… (also Ctrl+Shift+S)" ],
  [ "Alt+N", "Open an empty tab" ],
  [ "Alt+W", "Close the tab" ],
  [ "Alt+PgUp/PgDn", "Show the previous or next tab" ],
  [ "F2", "Rename the chosen file or directory" ]
);

/**
 * Prepares the view: the editors, the draggable splits, the file panel, and the documents that
 * were left open. A deep link names the directory and the file it refers to; both are adopted,
 * so that following it and reloading the page show the same.
 */
function initWorkspace() {
  loadCodeMirror("xquery", true, "fill");
  // the details of a job arrive with the page; a running job is asked for again
  initJobDetails();
  watchJob();
  document.addEventListener("keydown", workspaceKeys);
  // files may have been changed elsewhere in the meantime
  window.addEventListener("focus", modulesChanged);

  // opened before the resizers are set up: they measure the rows of the grid
  document.getElementById("query-info").checked = queryInfoOn();
  showInfoPanel();
  initResizers();

  const params = new URLSearchParams(window.location.search);
  const dir = params.get("dir"), name = params.get("name");
  if(dir) store(DIR_KEY, dir);
  hideParams("dir", "name");

  refreshFiles();

  // the strip is restored as a whole; only the active document is read, the others when they
  // are selected. The file panel and the editor stay independent: a document is read from its
  // own directory, whichever one the panel is asked to show; an unnamed one has none yet
  _tabs = storedJson(TABS_KEY, [], Array.isArray)
    .filter(t => isRecord(t) && typeof t.dir === "string" && typeof t.name === "string")
    .map(t => Object.assign(newTab(t.dir, t.name), { id: Number.isInteger(t.id) ? t.id : 0 }));
  // numbers are handed out after the restored ones, so no draft of theirs is overwritten
  _nextId = Math.max(0, ..._tabs.map(t => t.id)) + 1;
  if(!_tabs.length) _tabs.push(newTab("", ""));
  _tab = Math.min(Math.max(0, Number(stored(TAB_KEY)) || 0), _tabs.length - 1);
  renderTabs();

  if(name) openFile(name, dir);
  else if(tab().name) loadTab(tab());
  else applyTab();
}
