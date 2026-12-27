import { useEffect, useRef, useState } from "react";
import { api, Interview as InterviewData, InterviewTurn } from "../api";

const VERDICT_TEXT = { solid: "solid", partly: "partly there", missed: "missed" } as const;
const VERDICT_TONE = { solid: "good", partly: "", missed: "bad" } as const;
const READ_ALOUD_KEY = "looksfine.readAloud";

function Excerpt({ turn, open }: { turn: InterviewTurn; open: boolean }) {
  const file = turn.file.substring(turn.file.lastIndexOf("/") + 1);
  return (
    <details className="excerpt" open={open}>
      <summary>
        From <span className="mono">{turn.method}</span>
        <span className="faint"> · {file}, lines {turn.startLine}–{turn.endLine}</span>
      </summary>
      <pre>
        {turn.code.split("\n").map((line, i) => (
          <span key={i} className="code-line">
            <span className="line-number" aria-hidden="true">{turn.startLine + i}</span>
            {line + "\n"}
          </span>
        ))}
      </pre>
    </details>
  );
}

/** Seconds since waiting started, so it's clear that something is happening. */
function useElapsed(running: boolean) {
  const [seconds, setSeconds] = useState(0);
  useEffect(() => {
    if (!running) {
      setSeconds(0);
      return;
    }
    const timer = setInterval(() => setSeconds((s) => s + 1), 1000);
    return () => clearInterval(timer);
  }, [running]);
  return seconds;
}

/**
 * Read-aloud with the browser's own speech (nothing leaves the machine). Off by default; the choice is
 * remembered in this browser only.
 */
function useReadAloud() {
  const supported = typeof window !== "undefined" && "speechSynthesis" in window;
  const [on, setOn] = useState(() => {
    try {
      return localStorage.getItem(READ_ALOUD_KEY) === "on";
    } catch {
      return false;
    }
  });
  const toggle = () => {
    const next = !on;
    setOn(next);
    if (!next && supported) window.speechSynthesis.cancel();
    try {
      localStorage.setItem(READ_ALOUD_KEY, next ? "on" : "off");
    } catch {
      /* private window: remember nothing */
    }
  };
  const say = (text: string) => {
    if (!on || !supported) return;
    window.speechSynthesis.cancel();
    window.speechSynthesis.speak(new SpeechSynthesisUtterance(text));
  };
  useEffect(() => () => {
    if (supported) window.speechSynthesis.cancel();
  }, [supported]);
  return { supported, on, toggle, say };
}

/**
 * The interview after a round: three questions about this round's code, one at a time. After each answer the
 * local model gives feedback and, when the answer was only partly right, may ask one follow-up. It is shown
 * after the result and kept apart from it: the feedback never changes the score.
 */
export function Interview({ roundId }: { roundId: number }) {
  const [data, setData] = useState<InterviewData | null>(null);
  const [answer, setAnswer] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const voice = useReadAloud();
  const spoken = useRef(-1);
  const answerBox = useRef<HTMLTextAreaElement>(null);

  const waiting = data?.status === "ASKING" || data?.status === "MARKING";
  const elapsed = useElapsed(waiting);
  const turns = data?.turns ?? [];
  const current = data?.status === "READY" ? turns.findIndex((t) => t.answer === null) : -1;

  useEffect(() => {
    api.get<InterviewData>(`/api/rounds/${roundId}/interview`).then(setData).catch((e) => setError(e.message));
  }, [roundId]);

  useEffect(() => {
    if (!waiting) return;
    const timer = setInterval(() => {
      api.get<InterviewData>(`/api/rounds/${roundId}/interview`).then(setData).catch(() => {});
    }, 2000);
    return () => clearInterval(timer);
  }, [waiting, roundId]);

  // When a new question appears: read it out (if wanted), with the feedback on the answer before it.
  useEffect(() => {
    if (current < 0 || current === spoken.current) return;
    spoken.current = current;
    const previous = turns[current - 1];
    const lead = previous?.comment ? `${previous.comment} ` : "";
    voice.say(`${lead}${turns[current].kind === "followup" ? "Follow-up. " : ""}${turns[current].question}`);
    answerBox.current?.focus({ preventScroll: true });
  }, [current, turns, voice]);

  useEffect(() => {
    if (data?.status === "DONE" && turns.length > 0) {
      const last = turns[turns.length - 1];
      if (last.comment && spoken.current !== turns.length) {
        spoken.current = turns.length;
        voice.say(last.comment);
      }
    }
  }, [data?.status, turns, voice]);

  const start = async () => {
    setBusy(true);
    setError(null);
    try {
      setData(await api.post<InterviewData>(`/api/rounds/${roundId}/interview`));
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  };

  const send = async () => {
    setBusy(true);
    setError(null);
    try {
      setData(await api.post<InterviewData>(`/api/rounds/${roundId}/interview/answers`, { answer }));
      setAnswer("");
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  };

  if (!data) return error ? <p className="notice bad">{error}</p> : null;

  const mainNumber = (index: number) => turns.slice(0, index + 1).filter((t) => t.kind === "main").length;
  const shown = turns.filter((t, i) => t.answer !== null || i === current);

  return (
    <section className="interview" aria-labelledby="interview-title">
      <div className="row" style={{ justifyContent: "space-between", alignItems: "baseline" }}>
        <h2 id="interview-title" style={{ margin: 0 }}>Interview</h2>
        <span className="row" style={{ gap: "0.75rem" }}>
          {voice.supported && data.status !== "NONE" && (
            <button className="quiet" aria-pressed={voice.on} onClick={voice.toggle}>
              Read aloud: {voice.on ? "on" : "off"}
            </button>
          )}
          <span className="faint" style={{ fontSize: "0.85rem" }}>{data.model}, on this machine · doesn't change your score</span>
        </span>
      </div>

      {data.status === "NONE" && !data.available && (
        <p className="muted">
          The interview needs the local model ({data.model}), and it isn't running right now. Everything else works
          without it. Start it with <kbd>ollama serve</kbd>, then reload this page.
        </p>
      )}

      {data.status === "NONE" && data.available && (
        <div className="row" style={{ justifyContent: "space-between", gap: "1rem" }}>
          <p className="muted" style={{ margin: 0, maxWidth: "62ch" }}>
            Three questions about this exact code, one at a time: the method with the hole and the code around it.
            Answer each in a few sentences. If an answer is halfway there, expect a follow-up. It's a check on whether
            the idea stuck, not a test.
          </p>
          <div className="row">
            {voice.supported && (
              <button className="quiet" aria-pressed={voice.on} onClick={voice.toggle}>
                Read aloud: {voice.on ? "on" : "off"}
              </button>
            )}
            <button className="primary" disabled={busy} onClick={start}>Start the interview</button>
          </div>
        </div>
      )}

      {data.status === "FAILED" && (
        <div className="notice bad" role="alert">
          {data.error}{" "}
          <button className="quiet" disabled={busy} onClick={start}>Try again</button>
        </div>
      )}

      {data.status === "ASKING" && (
        <p className="muted" role="status">Reading your round's code and writing questions… {elapsed} s</p>
      )}

      {shown.length > 0 && (
        <ol className="turns">
          {turns.map((turn, i) => {
            if (turn.answer === null && i !== current) return null;
            const isCurrent = i === current;
            return (
              <li key={i} className={turn.kind === "followup" ? "followup" : undefined}>
                <p className="turn-label faint">
                  {turn.kind === "followup" ? "Follow-up" : `Question ${mainNumber(i)} of 3`}
                </p>
                <p className="question" aria-live={isCurrent ? "polite" : undefined}>{turn.question}</p>
                {turn.kind === "main" && <Excerpt turn={turn} open={isCurrent && turn.endLine - turn.startLine < 25} />}
                {isCurrent ? (
                  <>
                    <label htmlFor="interview-answer" className="sr-only">Your answer</label>
                    <textarea
                      id="interview-answer"
                      ref={answerBox}
                      rows={3}
                      maxLength={1500}
                      value={answer}
                      placeholder="A few sentences"
                      onChange={(e) => setAnswer(e.target.value)}
                      onKeyDown={(e) => {
                        if (e.key === "Enter" && (e.metaKey || e.ctrlKey) && !busy) send();
                      }}
                    />
                    {data.error && <p className="notice bad" role="alert">{data.error}</p>}
                    <div className="row" style={{ justifyContent: "flex-end", marginTop: "0.5rem" }}>
                      <span className="faint" style={{ fontSize: "0.82rem" }}><kbd>Ctrl</kbd>/<kbd>⌘</kbd> + <kbd>Enter</kbd></span>
                      <button className="primary" disabled={busy} onClick={send}>Answer</button>
                    </div>
                  </>
                ) : (
                  <blockquote className="answer">{turn.answer || <span className="faint">No answer</span>}</blockquote>
                )}
                {turn.verdict && (
                  <p className="feedback">
                    <span className={`pill ${VERDICT_TONE[turn.verdict]}`}>{VERDICT_TEXT[turn.verdict]}</span>{" "}
                    {turn.comment}
                  </p>
                )}
              </li>
            );
          })}
        </ol>
      )}

      {data.status === "MARKING" && <p className="muted" role="status">Reading your answer… {elapsed} s</p>}

      {data.status === "DONE" && (
        <p className="faint" style={{ fontSize: "0.85rem" }}>
          That's the interview. Questions took {data.askSeconds?.toFixed(0)} s to write; each answer took{" "}
          {turns.filter((t) => t.seconds !== null).map((t) => `${t.seconds!.toFixed(0)} s`).join(", ")} to read. This is
          one model's opinion; your points come only from the judge.
        </p>
      )}

      {error && <p className="notice bad" role="alert">{error}</p>}
    </section>
  );
}
