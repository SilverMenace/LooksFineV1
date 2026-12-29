import Editor, { OnMount } from "@monaco-editor/react";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import type * as Monaco from "monaco-editor";
import { api, Round, Submission } from "../api";
import { go } from "../App";
import { TopBar } from "../components/TopBar";
import { currentTheme } from "../theme";

const STAGES = [
  "Waiting for the judge",
  "Building your code and running the project's tests",
  "Starting the app, checking every feature, then attacking it",
];

const MAYBE = " There may be a security hole somewhere in it, or there may not. All the tests pass either way.";

const HUNT_BRIEFS: Record<string, string> = {
  payments:
    "A small payments service. People sign up, top up their wallet through a card provider's webhook, send money " +
    "to each other and pay merchants. Merchants can refund payments. Anyone can search their own transactions and " +
    "reset a forgotten password. An admin can list all users." + MAYBE,
  clinic:
    "A small clinic booking service. Patients sign up, top up their clinic credit through a payment provider's " +
    "webhook, and book doctors' appointment slots. Patients and doctors can cancel, and doctors can refund all or " +
    "part of a fee. Anyone can reset a forgotten password. An admin creates doctors and can list all users." + MAYBE,
};

type Mark = { file: string; line: number };

function draftKey(roundId: number) {
  return `looksfine.round.${roundId}`;
}

function loadDraft(roundId: number): { edits: Record<string, string>; mark: Mark | null; why: string } {
  try {
    const raw = localStorage.getItem(draftKey(roundId));
    if (raw) return JSON.parse(raw);
  } catch {
    /* no storage */
  }
  return { edits: {}, mark: null, why: "" };
}

function saveDraft(roundId: number, draft: { edits: Record<string, string>; mark: Mark | null; why: string }) {
  try {
    localStorage.setItem(draftKey(roundId), JSON.stringify(draft));
  } catch {
    /* no storage */
  }
}

function shortName(path: string) {
  return path.substring(path.lastIndexOf("/") + 1);
}

function packageOf(path: string) {
  const parts = path.replace(/^src\/(main|test)\/java\/com\/example\/[a-z]+\/?/, "").split("/");
  parts.pop();
  return parts.join("/") || "(root)";
}

function elapsed(from: string | null, to: string | null, now: number) {
  if (!from) return "0:00";
  const seconds = Math.max(0, Math.floor(((to ? Date.parse(to) : now) - Date.parse(from)) / 1000));
  return `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, "0")}`;
}

export function RoundPage({ id }: { id: number }) {
  const [round, setRound] = useState<Round | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [current, setCurrent] = useState<string | null>(null);
  const [draft, setDraft] = useState(() => loadDraft(id));
  const [checking, setChecking] = useState<Submission | null>(null);
  const [verdict, setVerdict] = useState<Submission | null>(null);
  const [busy, setBusy] = useState(false);
  const [now, setNow] = useState(Date.now());
  const editorRef = useRef<Monaco.editor.IStandaloneCodeEditor | null>(null);
  const decorations = useRef<Monaco.editor.IEditorDecorationsCollection | null>(null);

  const load = useCallback(() => api.get<Round>(`/api/rounds/${id}`).then(setRound).catch((e) => setError(e.message)), [id]);

  useEffect(() => {
    load();
  }, [load]);

  // While the judge sets the round up, check back every couple of seconds.
  useEffect(() => {
    if (round?.status !== "SETTING_UP") return;
    const timer = setInterval(load, 2000);
    return () => clearInterval(timer);
  }, [round?.status, load]);

  // Opening a round that's already over goes straight to its result. (Finishing one here shows the
  // verdict first, with a button to the result.)
  useEffect(() => {
    if (round?.status === "FINISHED" && !verdict) go(`/result/${id}`);
  }, [round?.status, id, verdict]);

  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, []);

  useEffect(() => saveDraft(id, draft), [id, draft]);

  const mainFiles = useMemo(() => round?.files.filter((f) => f.editable) ?? [], [round]);
  const testFiles = useMemo(() => round?.files.filter((f) => !f.editable) ?? [], [round]);

  useEffect(() => {
    if (!current && mainFiles.length > 0) {
      setCurrent(mainFiles.find((f) => f.path.endsWith("PaymentsApplication.java"))?.path ?? mainFiles[0].path);
    }
  }, [mainFiles, current]);

  const file = round?.files.find((f) => f.path === current) ?? null;

  // Show the marked line in the editor.
  useEffect(() => {
    const editor = editorRef.current;
    if (!editor) return;
    decorations.current?.clear();
    if (draft.mark && draft.mark.file === current) {
      decorations.current = editor.createDecorationsCollection([
        {
          range: { startLineNumber: draft.mark.line, startColumn: 1, endLineNumber: draft.mark.line, endColumn: 1 },
          options: { isWholeLine: true, className: "marked-line", glyphMarginClassName: "marked-glyph" },
        },
      ]);
    }
  }, [draft.mark, current]);

  const markHere = useCallback(() => {
    const line = editorRef.current?.getPosition()?.lineNumber;
    if (!current || !line || !file?.editable) return;
    setDraft((d) => ({ ...d, mark: { file: current, line } }));
  }, [current, file]);

  const submit = useCallback(
    async (nothingWrong: boolean) => {
      if (!round) return;
      setBusy(true);
      setError(null);
      setVerdict(null);
      try {
        const result = await api.post<{ submissionId: number; queued: boolean; passed: boolean | null; headline: string | null }>(
          `/api/rounds/${id}/submissions`,
          nothingWrong
            ? { nothingWrong: true }
            : {
                nothingWrong: false,
                files: draft.edits,
                markedFile: draft.mark?.file,
                markedLine: draft.mark?.line,
                explanation: draft.why,
              },
        );
        if (!result.queued) {
          const done = await api.get<Submission>(`/api/submissions/${result.submissionId}`);
          setVerdict(done);
          if (done.roundFinished) setTimeout(() => go(`/result/${id}`), 1800);
          await load();
          return;
        }
        follow(result.submissionId);
      } catch (e) {
        setError((e as Error).message);
      } finally {
        setBusy(false);
      }
    },
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [round, draft, id],
  );

  // Live progress: the platform streams the judge's progress as server-sent events.
  const follow = (submissionId: number) => {
    const events = new EventSource(`/api/submissions/${submissionId}/events`);
    events.addEventListener("progress", (event) => {
      const update: Submission = JSON.parse((event as MessageEvent).data);
      setChecking(update);
      if (update.status === "DONE" || update.status === "FAILED") {
        events.close();
        setChecking(null);
        setVerdict(update);
        load();
      }
    });
    events.onerror = () => {
      events.close();
      // Fall back to asking once; the result is saved either way.
      setTimeout(async () => {
        const update = await api.get<Submission>(`/api/submissions/${submissionId}`);
        if (update.status === "DONE" || update.status === "FAILED") {
          setChecking(null);
          setVerdict(update);
          load();
        } else {
          follow(submissionId);
        }
      }, 1500);
    };
  };

  // Pick up a check that was already running when the page loaded.
  useEffect(() => {
    const running = round?.attempts.find((a) => a.status === "QUEUED" || a.status === "RUNNING");
    if (running && !checking) follow(running.id);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [round?.id, round?.status]);

  useEffect(() => {
    const onKey = (event: KeyboardEvent) => {
      if (event.altKey && event.code === "KeyM") {
        event.preventDefault();
        markHere();
      }
      if ((event.metaKey || event.ctrlKey) && event.key === "Enter") {
        event.preventDefault();
        if (!busy && !checking) submit(false);
      }
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [markHere, submit, busy, checking]);

  const takeHint = async () => {
    try {
      await api.post(`/api/rounds/${id}/hints`);
      await load();
    } catch (e) {
      setError((e as Error).message);
    }
  };

  const reveal = async () => {
    if (!window.confirm("Give up and see the answer? This ends the round.")) return;
    try {
      await api.post(`/api/rounds/${id}/reveal`);
      go(`/result/${id}`);
    } catch (e) {
      setError((e as Error).message);
    }
  };

  const onMount: OnMount = (editor) => {
    editorRef.current = editor;
  };

  if (!round) {
    return (
      <>
        <TopBar />
        <main className="page">{error ? <p className="notice bad">{error}</p> : <p className="muted">Loading...</p>}</main>
      </>
    );
  }

  const title = round.mode === "HUNT" ? "Hunt" : `Guided · ${round.feature ?? ""}`;

  if (round.status === "SETTING_UP" || round.status === "BROKEN") {
    return (
      <div className="round">
        <TopBar>
          <span className="muted">Round {round.id} · {title}</span>
        </TopBar>
        <div className="setting-up">
          <div className="card" style={{ maxWidth: 460 }}>
            {round.status === "BROKEN" ? (
              <>
                <h2>This round couldn't be set up</h2>
                <p className="muted">That's a LooksFine problem, not yours. Start another one from the home page.</p>
                <a className="button" href="#/">Home</a>
              </>
            ) : (
              <>
                <h2>Setting up your round</h2>
                <p className="muted">
                  The judge is building the app{round.mode === "GUIDED" ? " and running the attack once, so you can see what it did" : ""}.
                  This takes a minute or two.
                </p>
                <ul className="steps">
                  <li className="now"><span className="dot" />{round.setupStage ?? "Waiting for the judge"}</li>
                </ul>
              </>
            )}
          </div>
        </div>
      </div>
    );
  }

  const edited = (path: string) => draft.edits[path] !== undefined && draft.edits[path] !== round.files.find((f) => f.path === path)?.content;
  const changedCount = mainFiles.filter((f) => edited(f.path)).length;
  const groups = new Map<string, string[]>();
  for (const f of mainFiles) {
    const group = packageOf(f.path);
    groups.set(group, [...(groups.get(group) ?? []), f.path]);
  }
  const stageIndex = checking ? Math.max(0, STAGES.findIndex((s) => s === checking.stage)) : -1;

  return (
    <div className="round">
      <TopBar>
        <span className="muted">Round {round.id} · {title}</span>
        <span className="spacer" />
        <span className="timer" aria-label="Time on this round">{elapsed(round.startedAt, round.finishedAt, now)}</span>
        <button className="quiet" onClick={reveal}>Reveal answer</button>
      </TopBar>

      <nav className="files" aria-label="Files">
        <h4>src/main/java</h4>
        {[...groups.entries()].map(([group, paths]) => (
          <div key={group}>
            <button className="package" tabIndex={-1} aria-hidden>{group}/</button>
            {paths.map((path) => (
              <button key={path} className={path === current ? "active" : ""} onClick={() => setCurrent(path)} title={path}>
                {shortName(path)} {edited(path) && <span className="edited" aria-label="edited">●</span>}
              </button>
            ))}
          </div>
        ))}
        <h4>src/test/java (read only)</h4>
        {testFiles.map((f) => (
          <button key={f.path} className={f.path === current ? "active" : ""} onClick={() => setCurrent(f.path)} title={f.path}>
            {shortName(f.path)}
          </button>
        ))}
      </nav>

      <section className="editor-pane">
        <div className="editor-header">
          <span>{current}</span>
          {file && !file.editable && <span className="pill">read only</span>}
          <span className="spacer" />
          {file?.editable && (
            <button onClick={markHere} title="Mark the line under the cursor as the risky code (Alt+M)">
              Mark this line <kbd>Alt M</kbd>
            </button>
          )}
        </div>
        <div className="editor-body">
          {file && (
            <Editor
              path={file.path}
              defaultLanguage="java"
              defaultValue={draft.edits[file.path] ?? file.content}
              theme={currentTheme() === "dark" ? "looksfine-dark" : "looksfine-light"}
              onMount={onMount}
              onChange={(value) => {
                if (!file.editable || value === undefined) return;
                setDraft((d) => ({ ...d, edits: { ...d.edits, [file.path]: value } }));
              }}
              options={{
                readOnly: !file.editable,
                minimap: { enabled: false },
                fontSize: 13.5,
                fontFamily: "'JetBrains Mono', ui-monospace, 'SF Mono', Menlo, monospace",
                scrollBeyondLastLine: false,
                glyphMargin: true,
                renderLineHighlight: "line",
                tabSize: 4,
                automaticLayout: true,
              }}
            />
          )}
        </div>
      </section>

      <aside className="side">
        <section>
          <h3>{round.mode === "GUIDED" ? "What happened" : "The brief"}</h3>
          {round.mode === "GUIDED" ? (
            <>
              <p className="story">{round.story}</p>
              <p className="muted" style={{ fontSize: "0.9rem" }}>
                Nobody gave them special access. Find the code that let this happen, fix it without breaking anything
                else, and say what an attacker could do. All the project's tests pass. That's part of the problem.
              </p>
            </>
          ) : (
            <p className="muted" style={{ fontSize: "0.92rem" }}>{HUNT_BRIEFS[round.app] ?? HUNT_BRIEFS.payments}</p>
          )}
        </section>

        <section>
          <div className="row" style={{ justifyContent: "space-between" }}>
            <h3 style={{ margin: 0 }}>Hints</h3>
            <button onClick={takeHint} disabled={round.hints.length >= 3}>
              {round.hints.length >= 3 ? "No more hints" : `Hint ${round.hints.length + 1} of 3`}
            </button>
          </div>
          <div style={{ marginTop: "0.6rem" }}>
            {round.hints.map((hint, i) => (
              <p key={i} className="hint"><b>{i + 1}</b>{hint}</p>
            ))}
            {round.hints.length === 0 && <p className="faint" style={{ fontSize: "0.85rem" }}>Each hint costs a few points: the feature, then the file, then the method and the question to ask.</p>}
          </div>
        </section>

        <section className="stack">
          <h3>Your answer</h3>
          <div>
            <label>Where is the risky code?</label>
            {draft.mark ? (
              <p className="mark" style={{ margin: 0 }}>
                {shortName(draft.mark.file)}, line {draft.mark.line}{" "}
                <button className="quiet" onClick={() => setDraft((d) => ({ ...d, mark: null }))}>clear</button>
              </p>
            ) : (
              <p className="faint" style={{ margin: 0, fontSize: "0.88rem" }}>Put the cursor on it and press <kbd>Alt M</kbd>.</p>
            )}
          </div>
          <div>
            <label htmlFor="why">What could an attacker do with it?</label>
            <textarea id="why" value={draft.why} onChange={(e) => setDraft((d) => ({ ...d, why: e.target.value }))} placeholder="In a sentence or two." />
          </div>
          <div className="row">
            <button className="primary" onClick={() => submit(false)} disabled={busy || !!checking}>
              Check my fix <kbd style={{ color: "inherit", borderColor: "currentColor" }}>⌘↵</kbd>
            </button>
            {round.mode === "HUNT" && (
              <button onClick={() => submit(true)} disabled={busy || !!checking}>Nothing wrong here</button>
            )}
          </div>
          <p className="faint" style={{ fontSize: "0.82rem", margin: 0 }}>
            {changedCount === 0 ? "No files changed yet." : `${changedCount} file${changedCount > 1 ? "s" : ""} changed.`} Only
            existing .java files under src/main/java can be changed.
          </p>
          {error && <p className="error-text" role="alert">{error}</p>}
        </section>

        {(checking || verdict) && (
          <section aria-live="polite">
            {checking && (
              <>
                <h3>Checking your fix</h3>
                <ul className="steps">
                  {STAGES.map((stage, i) => (
                    <li key={stage} className={i < stageIndex ? "done" : i === stageIndex ? "now" : ""}>
                      <span className="dot" />
                      {stage}
                    </li>
                  ))}
                </ul>
              </>
            )}
            {verdict && (
              <div className={`notice ${verdict.passed ? "good" : "bad"}`}>
                <strong>{verdict.headline}</strong>
                {verdict.details.length > 0 && (
                  <ul style={{ margin: "0.4rem 0 0", paddingLeft: "1.1rem", fontSize: "0.88rem" }}>
                    {verdict.details.map((detail, i) => <li key={i}>{detail}</li>)}
                  </ul>
                )}
                {verdict.roundFinished && (
                  <p style={{ margin: "0.6rem 0 0" }}>
                    <a className="button primary" href={`#/result/${id}`}>See what was wrong</a>
                  </p>
                )}
              </div>
            )}
          </section>
        )}

        {round.attempts.length > 0 && (
          <section>
            <h3>Earlier checks</h3>
            {round.attempts.map((attempt, i) => (
              <p key={attempt.id} className="muted" style={{ fontSize: "0.85rem", margin: "0 0 0.3rem" }}>
                {i + 1}. {attempt.nothingWrong ? "Said nothing was wrong: " : ""}
                {attempt.headline ?? (attempt.status === "DONE" ? "" : "checking...")}
              </p>
            ))}
          </section>
        )}
      </aside>
    </div>
  );
}
