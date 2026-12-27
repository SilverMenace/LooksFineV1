import { useEffect, useState } from "react";
import { api, APP_NAMES, Challenges, Player, RoundSummary, saveApp, savedApp } from "../api";
import { go } from "../App";
import { PlayerNav, TopBar } from "../components/TopBar";

const OUTCOMES: Record<string, string> = {
  FIXED: "Fixed",
  REVEALED: "Revealed",
  CLEAN_CORRECT: "Clean, spotted",
  CLEAN_FALSE_CLAIM: "Clean, missed",
  abandoned: "Left",
};

export function Home({ player, onLogout }: { player: Player; onLogout: () => void }) {
  const [challenges, setChallenges] = useState<Challenges | null>(null);
  const [rounds, setRounds] = useState<RoundSummary[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [starting, setStarting] = useState(false);
  const [app, setApp] = useState(savedApp());

  useEffect(() => {
    api.get<Challenges>(`/api/challenges?app=${encodeURIComponent(app)}`).then(setChallenges).catch((e) => setError(e.message));
  }, [app]);

  useEffect(() => {
    api.get<RoundSummary[]>("/api/rounds").then(setRounds).catch(() => {});
  }, []);

  const pickApp = (next: string) => {
    saveApp(next);
    setApp(next);
  };

  const start = async (mode: "GUIDED" | "HUNT", challenge?: number) => {
    setStarting(true);
    setError(null);
    try {
      const { id } = await api.post<{ id: number }>("/api/rounds", { app, mode, challenge });
      go(`/round/${id}`);
    } catch (e) {
      setError((e as Error).message);
      setStarting(false);
    }
  };

  const total = rounds.reduce((sum, round) => sum + (round.points ?? 0), 0);

  return (
    <>
      <TopBar>
        <PlayerNav name={player.name} current="home" onLogout={onLogout} />
      </TopBar>
      <main className="page">
        <section className="hero">
          <h1>The tests pass. The code works. Something is still wrong.</h1>
          <p className="muted" style={{ maxWidth: "60ch", fontSize: "1.05rem" }}>
            Each round plants one lazy mistake in a small sample app: a payments service or a clinic. Find the risky code, say what an attacker
            could do with it, and fix it. Real attacks then run against your fix, and the app still has to work.
          </p>
        </section>

        {error && <p className="notice bad" role="alert">{error}</p>}

        {challenges && challenges.apps.length > 1 && (
          <div className="app-switch" role="radiogroup" aria-label="Sample app">
            {challenges.apps.map((choice) => (
              <button
                key={choice.id}
                role="radio"
                aria-checked={choice.id === app}
                className={choice.id === app ? "active" : undefined}
                onClick={() => pickApp(choice.id)}
              >
                <strong>{APP_NAMES[choice.id] ?? choice.id}</strong>
                <span className="muted">{choice.description}</span>
              </button>
            ))}
          </div>
        )}

        <section className="stack">
          <div className="row" style={{ justifyContent: "space-between" }}>
            <h2>Guided rounds</h2>
            <span className="muted">You see the damage first. There is always a hole.</span>
          </div>
          <div className="challenges">
            {challenges?.guided.map((challenge) => (
              <button
                key={challenge.number}
                className="challenge"
                disabled={starting}
                onClick={() => start("GUIDED", challenge.number)}
                aria-label={`Start guided round ${challenge.number}: ${challenge.feature}, ${challenge.level}`}
              >
                <span className="number">#{String(challenge.number).padStart(2, "0")}</span>
                <span className="feature">{challenge.feature}</span>
                <span className="row">
                  <span className={`pill ${challenge.level === "hard" ? "accent" : ""}`}>{challenge.level}</span>
                  {challenge.solved && <span className="pill good">solved</span>}
                </span>
              </button>
            ))}
          </div>
        </section>

        <section className="card" style={{ marginTop: "2.25rem" }}>
          <div className="row" style={{ justifyContent: "space-between" }}>
            <div>
              <h2>Hunt</h2>
              <p className="muted" style={{ margin: 0 }}>
                No clues. Any feature. Sometimes there's nothing wrong, and saying so is the right answer. Worth
                more points.
              </p>
            </div>
            <button
              className="primary"
              disabled={starting || !challenges?.huntUnlocked}
              onClick={() => start("HUNT")}
            >
              Start a hunt
            </button>
          </div>
          {challenges && !challenges.huntUnlocked && (
            <p className="faint" style={{ margin: "0.7rem 0 0", fontSize: "0.88rem" }}>
              Opens after {challenges.huntUnlocksAfter} finished guided rounds ({challenges.guidedFinished} so far).
            </p>
          )}
        </section>

        {rounds.length > 0 && (
          <section style={{ marginTop: "2.5rem" }}>
            <div className="row" style={{ justifyContent: "space-between" }}>
              <h2>Your rounds</h2>
              <span className="muted mono">{total} points</span>
            </div>
            <table className="history">
              <thead>
                <tr>
                  <th>Round</th>
                  <th>App</th>
                  <th>Mode</th>
                  <th>Feature</th>
                  <th>Result</th>
                  <th style={{ textAlign: "right" }}>Points</th>
                </tr>
              </thead>
              <tbody>
                {rounds.map((round) => (
                  <tr key={round.id}>
                    <td>
                      <a href={round.status === "FINISHED" ? `#/result/${round.id}` : `#/round/${round.id}`}>#{round.id}</a>
                    </td>
                    <td>{APP_NAMES[round.app] ?? round.app}</td>
                    <td>{round.mode === "HUNT" ? "Hunt" : "Guided"}</td>
                    <td>{round.feature ?? <span className="faint">hidden until finished</span>}</td>
                    <td>
                      {round.status === "FINISHED"
                        ? OUTCOMES[round.outcome ?? ""] ?? round.outcome
                        : round.status === "BROKEN"
                          ? "Couldn't be set up"
                          : "In progress"}
                    </td>
                    <td className="mono" style={{ textAlign: "right" }}>{round.points ?? ""}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </section>
        )}
      </main>
    </>
  );
}
