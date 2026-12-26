<script setup lang="ts">
import {computed, onActivated, onBeforeUnmount, onDeactivated, onMounted, ref, shallowRef, watch} from "vue";
import {useI18n} from "vue-i18n";
import LibraryTabs from "../LibraryTabs.vue";
import LogLines from "./LogLines.vue";
import {ContextMenu, type ContextMenuEntry} from "../../../../assets/zyneon/scripts";
import {openInstanceFolder} from "../../../../assets/zyneon/scripts/instances";
import {logFocus} from "../../../../assets/zyneon/scripts/libraryState";
import {forgetGameLog, gameLogFiles, gameLogSessions, readGameLog, readGameLogFile, type GameLogFile, type GameLogSession} from "../../../../assets/zyneon/scripts/gameLogs";

const props = defineProps<{
  /** The id of the instance whose logs are shown. */
  instance: string;
}>();

const {t, d} = useI18n();

/** How often the list of games is asked for, in milliseconds. */
const SESSION_POLL = 2000;

/** How often new lines of a running game are asked for, in milliseconds. */
const LINE_POLL = 500;

/** The most lines kept of a running game, like the backend. */
const MAX_LINES = 10_000;

/** The output sessions of the games, oldest first. */
const sessions = ref<GameLogSession[]>([]);

/** The loaded lines of a session. */
interface SessionLines {
  /** The lines. */
  lines: string[];
  /** The number of the next line to ask for. */
  next: number;
}

/** The loaded lines by session id; replaced on every change so the view updates. */
const sessionLines = shallowRef<Record<string, SessionLines>>({});

/** A log file that was opened. */
interface OpenedFile {
  /** The path in the game directory. */
  path: string;
  /** The file name. */
  name: string;
  /** Its lines, `null` while loading. */
  lines: string[] | null;
  /** `true` if only the end of a very large file is shown. */
  truncated: boolean;
  /** `true` if it couldn't be read. */
  failed: boolean;
}

/** The opened files, in the order they were opened. */
const files = shallowRef<OpenedFile[]>([]);

/** The shown tab: `s:<session id>` or `f:<path>`. */
const active = ref("");

/** The search text. */
const filter = ref("");

/** The lowest shown level. */
const level = ref<"all" | "warn" | "error">("all");

/** Keeps the view at the end while lines arrive. */
const follow = ref(true);

/** The message below the bar, empty without one. */
const notice = ref("");

/** The log files of the game directory, `null` until they are listed. */
const available = ref<GameLogFile[] | null>(null);

/**
 * @param session a session
 * @returns its tab label: the game number, "starting" before it has one
 */
const sessionLabel = (session: GameLogSession): string => {
  const name = session.game > 0 ? "#" + session.game : t("pages.library.instance.console.starting");
  if (session.ended === null) return name;
  return t("pages.library.instance.console.ended", {name});
};

/** The tabs: the games, then the opened files. */
const tabs = computed(() => [
  ...sessions.value.map(session => ({
    id: "s:" + session.id,
    icon: session.ended === null ? "icon-terminal" : session.exitCode ? "icon-octagon-alert" : "icon-square-terminal",
    label: sessionLabel(session),
    live: session.ended === null,
    closable: session.ended !== null
  })),
  ...files.value.map(file => ({id: "f:" + file.path, icon: file.path.startsWith("crash-reports/") ? "icon-bug" : "icon-file-text", label: file.name, closable: true}))
]);

/** The session of the shown tab, `undefined` for a file. */
const activeSession = computed(() => sessions.value.find(session => "s:" + session.id === active.value));

/** The file of the shown tab, `undefined` for a session. */
const activeFile = computed(() => files.value.find(file => "f:" + file.path === active.value));

/** The lines of the shown tab. */
const activeLines = computed<readonly string[]>(() => {
  if (activeSession.value) return sessionLines.value[activeSession.value.id]?.lines ?? [];
  return activeFile.value?.lines ?? [];
});

/** Loads the list of games; a new game is shown at once. */
async function loadSessions() {
  let next: GameLogSession[];
  try {
    next = await gameLogSessions(props.instance);
  } catch {
    return;
  }
  const known = new Set(sessions.value.map(session => session.id));
  sessions.value = next;
  sessionsLoaded = true;
  const started = next.find(session => !known.has(session.id) && session.ended === null);
  if (started && (active.value === "" || active.value.startsWith("s:"))) {
    active.value = "s:" + started.id;
    follow.value = true;
  }
  if (active.value === "" && next.length > 0) active.value = "s:" + next[next.length - 1]!.id;
  if (active.value.startsWith("s:") && !next.some(session => "s:" + session.id === active.value)) {
    active.value = tabs.value[0]?.id ?? "";
  }
  takeFocus();
}

/**
 * Loads new lines of a session.
 *
 * @param session the session
 */
async function loadLines(session: GameLogSession) {
  const current = sessionLines.value[session.id] ?? {lines: [], next: 0};
  let next = current.next;
  let lines = current.lines;
  for (let round = 0; round < 6; round++) {
    let chunk;
    try {
      chunk = await readGameLog(props.instance, session.id, next);
    } catch {
      return;
    }
    if (chunk.first > next) {
      lines = [];
    }
    if (chunk.lines.length > 0) {
      lines = lines.concat(chunk.lines);
      if (lines.length > MAX_LINES) lines = lines.slice(lines.length - MAX_LINES);
    }
    next = chunk.next;
    if (chunk.lines.length < 2000) break;
  }
  if (next !== current.next || lines !== current.lines) {
    sessionLines.value = {...sessionLines.value, [session.id]: {lines, next}};
  }
}

/**
 * Opens a log file in a tab, or shows its tab if it is open.
 *
 * @param path a path as `gameLogFiles` lists it
 * @param name the file name
 */
async function openFile(path: string, name: string) {
  active.value = "f:" + path;
  if (files.value.some(file => file.path === path)) return;
  files.value = [...files.value, {path, name, lines: null, truncated: false, failed: false}];
  follow.value = true;
  try {
    const result = await readGameLogFile(props.instance, path);
    const lines = result.text.split(/\r?\n/);
    if (lines.length > 0 && lines[lines.length - 1] === "") lines.pop();
    files.value = files.value.map(file => file.path === path ? {...file, lines, truncated: result.truncated} : file);
  } catch {
    files.value = files.value.map(file => file.path === path ? {...file, lines: [], failed: true} : file);
  }
}

/**
 * Closes a tab: an opened file is unloaded, an ended game is forgotten.
 *
 * @param id the tab id
 */
async function closeTab(id: string) {
  const index = tabs.value.findIndex(tab => tab.id === id);
  if (id.startsWith("f:")) {
    files.value = files.value.filter(file => "f:" + file.path !== id);
  } else {
    const session = id.slice(2);
    await forgetGameLog(props.instance, session).catch(() => undefined);
    const rest = {...sessionLines.value};
    delete rest[session];
    sessionLines.value = rest;
    sessions.value = sessions.value.filter(entry => entry.id !== session);
  }
  if (active.value === id) {
    const remaining = tabs.value;
    active.value = remaining[Math.min(index, remaining.length - 1)]?.id ?? "";
  }
}

/**
 * Lists the log files and opens a menu with them below a button.
 *
 * @param event the click on the button
 */
async function openFileMenu(event: MouseEvent) {
  const anchor = (event.currentTarget as HTMLElement).getBoundingClientRect();
  try {
    available.value = await gameLogFiles(props.instance);
  } catch {
    available.value = [];
  }
  const entry = (file: GameLogFile): ContextMenuEntry => ({
    id: "file-" + file.path,
    label: file.name + " · " + d(new Date(file.modified), {dateStyle: "short", timeStyle: "short"}),
    icon: file.folder === "crash-reports" ? "icon-bug" : file.name.endsWith(".gz") ? "icon-file-archive" : "icon-file-text",
    action: () => void openFile(file.path, file.name)
  });
  const logs = available.value.filter(file => file.folder === "logs").slice(0, 40);
  const crashes = available.value.filter(file => file.folder !== "logs").slice(0, 20);
  const entries: ContextMenuEntry[] = [];
  if (logs.length > 0) entries.push({id: "logs", labelKey: "pages.library.instance.console.logFiles", icon: "icon-notebook-text", children: logs.map(entry)});
  if (crashes.length > 0) entries.push({id: "crashes", labelKey: "pages.library.instance.console.crashReports", icon: "icon-bug", children: crashes.map(entry)});
  if (entries.length === 0) entries.push({id: "none", labelKey: "pages.library.instance.console.noFiles", icon: "icon-circle-minus", disabled: true, action: () => undefined});
  entries.push({separator: true});
  entries.push({id: "folder", labelKey: "pages.library.instance.console.openFolder", icon: "icon-folder-open", action: () => void openInstanceFolder(props.instance)});
  ContextMenu.openAt(anchor.left, anchor.bottom + 4, entries);
}

/** Copies the shown lines. */
async function copyLines() {
  try {
    await navigator.clipboard.writeText(activeLines.value.join("\n"));
    notice.value = t("pages.library.instance.console.copied");
  } catch {
    notice.value = t("pages.library.instance.console.copyFailed");
  }
  setTimeout(() => {
    notice.value = "";
  }, 2500);
}

/** Shows the session or file another part of the library asked for. */
function takeFocus() {
  const focus = logFocus.value;
  if (!focus || focus.instance !== props.instance) return;
  if (focus.path) {
    logFocus.value = null;
    void openFile(focus.path, focus.path.split("/").pop() ?? focus.path);
    return;
  }
  if (!focus.session) {
    logFocus.value = null;
    return;
  }
  if (sessions.value.some(session => session.id === focus.session)) {
    logFocus.value = null;
    active.value = "s:" + focus.session;
    follow.value = false;
  } else if (sessionsLoaded) {
    logFocus.value = null;
    void openFile("logs/latest.log", "latest.log");
  }
}

/** `true` once the list of games was loaded, so a missing session can be told apart from one not loaded yet. */
let sessionsLoaded = false;

let sessionTimer: ReturnType<typeof setInterval> | undefined;
let lineTimer: ReturnType<typeof setInterval> | undefined;

/** Starts asking for games and lines. */
function startPolling() {
  stopPolling();
  void loadSessions();
  sessionTimer = setInterval(() => void loadSessions(), SESSION_POLL);
  lineTimer = setInterval(() => {
    const session = activeSession.value;
    if (session && (session.ended === null || !sessionLines.value[session.id])) void loadLines(session);
  }, LINE_POLL);
}

/** Stops asking while the view is hidden. */
function stopPolling() {
  clearInterval(sessionTimer);
  clearInterval(lineTimer);
}

onMounted(startPolling);
onActivated(startPolling);
onDeactivated(stopPolling);
onBeforeUnmount(stopPolling);

watch(activeSession, session => {
  if (session && !sessionLines.value[session.id]) void loadLines(session);
});

watch(logFocus, takeFocus);

watch(() => props.instance, () => {
  sessionsLoaded = false;
  sessions.value = [];
  sessionLines.value = {};
  files.value = [];
  available.value = null;
  active.value = "";
  startPolling();
});
</script>

<template>
  <div class="flex flex-col flex-1 min-h-0">
    <LibraryTabs v-if="tabs.length > 0" v-model="active" :tabs="tabs" labels @close="closeTab"/>
    <div class="logs-bar flex items-center gap-2">
      <input v-model="filter" type="text" class="zyn-input logs-filter" :placeholder="t('pages.library.instance.console.filter')" :aria-label="t('pages.library.instance.console.filter')">
      <select v-model="level" class="zyn-select logs-level" :aria-label="t('pages.library.instance.console.level')">
        <option value="all">{{ t("pages.library.instance.console.levels.all") }}</option>
        <option value="warn">{{ t("pages.library.instance.console.levels.warn") }}</option>
        <option value="error">{{ t("pages.library.instance.console.levels.error") }}</option>
      </select>
      <button type="button" class="zyn-btn compact transparent" :class="{'active-darker': follow}" v-tooltip="t('pages.library.instance.console.follow')" :aria-label="t('pages.library.instance.console.follow')" :aria-pressed="follow" @click="follow = !follow"><i class="icon-arrow-down-to-line"/></button>
      <button type="button" class="zyn-btn compact transparent" :disabled="activeLines.length === 0" v-tooltip="t('pages.library.instance.console.copy')" :aria-label="t('pages.library.instance.console.copy')" @click="copyLines"><i class="icon-clipboard"/></button>
      <button type="button" class="zyn-btn compact darker" @click="openFileMenu"><i class="icon-folder-open"/><span>{{ t("pages.library.instance.console.open") }}</span></button>
    </div>
    <p v-if="notice" class="logs-notice text-xs" role="status">{{ notice }}</p>
    <p v-if="activeFile?.truncated" class="logs-notice text-xs">{{ t("pages.library.instance.console.truncated") }}</p>
    <div v-if="tabs.length === 0" class="logs-empty flex flex-col items-center justify-center gap-2 text-center">
      <i class="icon-terminal text-3xl"/>
      <strong>{{ t("pages.library.instance.console.emptyTitle") }}</strong>
      <span class="text-sm opacity-60">{{ t("pages.library.instance.console.emptyText") }}</span>
      <div class="flex gap-2 mt-2">
        <button type="button" class="zyn-btn compact darker" @click="openFile('logs/latest.log', 'latest.log')"><i class="icon-file-text"/><span>{{ t("pages.library.instance.console.latest") }}</span></button>
        <button type="button" class="zyn-btn compact transparent" @click="openFileMenu"><i class="icon-folder-open"/><span>{{ t("pages.library.instance.console.open") }}</span></button>
      </div>
    </div>
    <div v-else-if="activeFile && activeFile.lines === null" class="logs-empty flex items-center justify-center opacity-60"><i class="icon-refresh-cw logs-spin"/></div>
    <div v-else-if="activeFile?.failed" class="logs-empty flex items-center justify-center zyn-text-danger-alt text-sm">{{ t("pages.library.instance.console.readFailed") }}</div>
    <LogLines v-else v-model:follow="follow" :lines="activeLines" :filter="filter" :level="level"/>
  </div>
</template>

<style scoped>
.logs-bar {
  flex-shrink: 0;
  padding: 0.275rem;
  background: var(--zyn-background-bright);
  border-top: 1px solid var(--zyn-border);
  border-bottom: 1px solid var(--zyn-border);
}

.logs-filter {
  flex: 1;
  min-width: 6rem;
}

.logs-level {
  width: auto;
}

.logs-notice {
  flex-shrink: 0;
  padding: 0.3rem 0.75rem;
  opacity: 0.7;
  border-bottom: 1px solid var(--zyn-border);
}

.logs-empty {
  flex: 1 1 auto;
  min-height: 0;
  padding: 1rem;
}

.logs-spin {
  display: inline-block;
  animation: logs-spin 1s linear infinite;
}

@keyframes logs-spin {
  to {
    transform: rotate(360deg);
  }
}
</style>
