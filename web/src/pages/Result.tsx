import { DiffEditor } from "@monaco-editor/react";
import { useEffect, useState } from "react";
import { api, Exchange, Player, Result } from "../api";
import { Interview } from "../components/Interview";
import { PlayerNav, TopBar } from "../components/TopBar";
import { currentTheme, prefersReducedMotion } from "../theme";

function pretty(body: string | null): string {
  if (!body) return "";
  try {
    return JSON.stringify(JSON.parse(body), null, 2);
  } catch {
    return body;
  }
}

function ExchangeCard({ exchange, tone, hidden }: { exchange: Exchange; tone: "leaked" | "blocked"; hidden: boolean }) {
  return (
    <div className={`exchange ${hidden ? "hidden" : ""}`} aria-hidden={hidden}>
      <div className="request">
        <div className="who">{exchange.actor} sends</div>
        <div className="line">{exchange.method} {exchange.path}</div>
        {Object.entries(exchange.requestHeaders).map(([name, value]) => (
          <div key={name} className="header">{name}: {value}</div>
        ))}
        {exchange.requestBody && <div style={{ marginTop: "0.3rem" }}>{pretty(exchange.requestBody)}</div>}
      </div>
      <div className={`response ${tone}`}>
        <span className="status-code">HTTP {exchange.status}</span>
        {"\n"}
        {pretty(exchange.responseBody)}
      </div>
    </div>
  );
}

/** Shows the exchanges one by one, the way they happened; all at once if motion is reduced. */
function Replay({ result }: { result: Result }) {
  const total = Math.max(result.replay.before.length, result.replay.after.length);
  const [shown, setShown] = useState(prefersReducedMotion() ? total : 0);

  useEffect(() => {
    if (shown >= total) return;
    const timer = setTimeout(() => setShown((n) => n + 1), shown === 0 ? 400 : 900);
    return () => clearTimeout(timer);
  }, [shown, total]);

  return (
    <section style={{ marginTop: "2.5rem" }}>
      <div className="row" style={{ justifyContent: "space-between", marginBottom: "0.8rem" }}>
        <h2 style={{ margin: 0 }}>Attack replay</h2>
        <button className="quiet" onClick={() => setShown(prefersReducedMotion() ? total : 0)}>Play again</button>
      </div>
      <p className="muted" style={{ fontSize: "0.9rem" }}>
        Real requests from the judge's sandbox. Each run uses new random people and ids, so a fix can't target one request.
      </p>
      <div className="replay">
        <div className="replay-column">
          <h3><span className="pill bad">before</span> The code you were given</h3>
          {result.replay.story && <p className="replay-story">{result.replay.story}</p>}
          {result.replay.before.map((exchange, i) => (
            <ExchangeCard key={i} exchange={exchange} tone="leaked" hidden={i >= shown} />
          ))}
        </div>
        <div className="replay-column">
          <h3><span className="pill good">after</span> Your fix</h3>
          {result.replay.after.length > 0 ? (
            <>
              <p className="replay-story">{result.replay.afterHeadline}</p>
              {result.replay.after.map((exchange, i) => (
                <ExchangeCard key={i} exchange={exchange} tone={result.outcome === "FIXED" ? "blocked" : "leaked"} hidden={i >= shown} />
              ))}
            </>
          ) : (
            <p className="muted">No fix was checked in this round.</p>
          )}
        </div>
      </div>
    </section>
  );
}

const OUTCOME_TEXT: Record<string, string> = {
  FIXED: "You fixed it.",
  REVEALED: "Revealed.",
  CLEAN_CORRECT: "Right: nothing was wrong.",
  CLEAN_FALSE_CLAIM: "This one was clean.",
};

export function ResultPage({ id, player, onLogout }: { id: number; player: Player; onLogout: () => void }) {
  const [result, setResult] = useState<Result | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    api.get<Result>(`/api/rounds/${id}/result`).then(setResult).catch((e) => setError(e.message));
  }, [id]);

  const minutes = result ? `${Math.floor(result.seconds / 60)}:${String(result.seconds % 60).padStart(2, "0")}` : "";

  return (
    <>
      <TopBar>
        <span className="muted">Round {id}</span>
        <PlayerNav name={player.name} onLogout={onLogout} />
      </TopBar>
      <main className="page" style={{ maxWidth: 1180 }}>
        {error && <p className="notice bad">{error}</p>}
        {result && (
          <>
            <div className="result-head">
              <div>
                <p className="muted" style={{ margin: 0 }}>{OUTCOME_TEXT[result.outcome] ?? result.outcome} · {minutes} · {result.hintsUsed} hint{result.hintsUsed === 1 ? "" : "s"}</p>
                {result.habit ? (
                  <>
                    <h1 style={{ marginTop: "0.3rem" }}>{result.habit.title}</h1>
                    <div className="row" style={{ marginBottom: "1rem" }}>
                      <span className="pill">{result.habit.feature}</span>
                      <span className={`pill ${result.habit.level === "hard" ? "accent" : ""}`}>{result.habit.level}</span>
                      <span className="pill">{result.mode === "HUNT" ? "hunt" : "guided"}</span>
                    </div>
                    <p style={{ maxWidth: "70ch" }}>{result.habit.explanation}</p>
                  </>
                ) : (
                  <>
                    <h1 style={{ marginTop: "0.3rem" }}>Nothing was wrong in this round</h1>
                    <p style={{ maxWidth: "70ch" }}>
                      About one hunt round in five is clean. Every check in this code holds up. Saying so when it's true is
                      a real skill: it means you checked instead of guessing.
                    </p>
                  </>
                )}
              </div>
              <div className="score">
                <div className="points">{result.points ?? 0}</div>
                <div className="muted">points</div>
                <table>
                  <tbody>
                    {Object.entries(result.breakdown).map(([line, points]) => (
                      <tr key={line}><td>{line}</td><td>{points > 0 ? `+${points}` : points}</td></tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </div>

            {result.mark && result.habit && (
              <div className={`notice ${result.mark.correct ? "good" : ""}`}>
                You marked <span className="mono">{result.mark.file.substring(result.mark.file.lastIndexOf("/") + 1)}</span>, line {result.mark.line}:{" "}
                {result.mark.correct ? "the right place." : "not quite the planted code."}
                {result.mark.explanation && <> You wrote: <em>"{result.mark.explanation}"</em></>}
              </div>
            )}

            {result.changes.map((change) => (
              <section key={change.path} style={{ marginTop: "2rem" }}>
                <h2>Where it was</h2>
                <div className="diff-labels">
                  <span>The safe original</span>
                  <span>The code you were given ({change.path.substring(change.path.lastIndexOf("/") + 1)})</span>
                </div>
                <div className="diff-frame">
                  <DiffEditor
                    original={change.original}
                    modified={change.given}
                    language="java"
                    theme={currentTheme() === "dark" ? "looksfine-dark" : "looksfine-light"}
                    options={{
                      readOnly: true,
                      renderSideBySide: true,
                      minimap: { enabled: false },
                      fontSize: 13,
                      fontFamily: "'JetBrains Mono', ui-monospace, 'SF Mono', Menlo, monospace",
                      scrollBeyondLastLine: false,
                      hideUnchangedRegions: { enabled: true, contextLineCount: 4, minimumLineCount: 3 },
                      automaticLayout: true,
                    }}
                  />
                </div>
              </section>
            ))}

            {result.habit && <Replay result={result} />}

            {result.habit && (
              <div className="rule">
                <small>Rule to remember</small>
                {result.habit.rule}
              </div>
            )}

            {result.habit && <Interview roundId={result.roundId} />}

            <div className="row" style={{ justifyContent: "center" }}>
              <a className="button primary" href="#/">Next round</a>
            </div>
          </>
        )}
      </main>
    </>
  );
}
