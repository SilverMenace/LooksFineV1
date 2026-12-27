import { useEffect, useState } from "react";
import { api, APP_NAMES, Player, Profile } from "../api";
import { go } from "../App";
import { PlayerNav, TopBar } from "../components/TopBar";

const STRENGTH_TEXT = { solid: "solid", shaky: "shaky", weak: "weak" } as const;
const STRENGTH_TONE = { solid: "good", shaky: "", weak: "bad" } as const;

export function ProfilePage({ player, onLogout }: { player: Player; onLogout: () => void }) {
  const [profile, setProfile] = useState<Profile | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [starting, setStarting] = useState(false);

  useEffect(() => {
    api.get<Profile>("/api/profile").then(setProfile).catch((e) => setError(e.message));
  }, []);

  const practise = async (app: string, challenge: number) => {
    setStarting(true);
    try {
      const { id } = await api.post<{ id: number }>("/api/rounds", { app, mode: "GUIDED", challenge });
      go(`/round/${id}`);
    } catch (e) {
      setError((e as Error).message);
      setStarting(false);
    }
  };

  const totals = profile?.totals;

  return (
    <>
      <TopBar>
        <PlayerNav name={player.name} current="profile" onLogout={onLogout} />
      </TopBar>
      <main className="page">
        {error && <p className="notice bad" role="alert">{error}</p>}
        {profile && totals && (
          <>
            <h1>{profile.name}</h1>
            <p className="muted">
              Playing since {new Date(profile.joined).toLocaleDateString()}
              {profile.rank !== null && <> · <a href="#/leaderboard">rank {profile.rank}</a></>}
            </p>

            <dl className="stats">
              <div><dt>Points</dt><dd>{totals.points}</dd></div>
              <div><dt>Rounds finished</dt><dd>{totals.finished}</dd></div>
              <div><dt>Fixed</dt><dd>{totals.fixed}</dd></div>
              <div><dt>Revealed</dt><dd>{totals.revealed}</dd></div>
              <div><dt>Clean rounds spotted</dt><dd>{totals.cleanSpotted}</dd></div>
              <div><dt>Hints taken</dt><dd>{totals.hints}</dd></div>
            </dl>

            <section style={{ marginTop: "2.5rem" }}>
              <h2>Weak areas</h2>
              {totals.finished === 0 ? (
                <p className="muted">Finish a round and this fills in.</p>
              ) : profile.weakAreas.length === 0 ? (
                <p className="muted">
                  Nothing shaky so far: your latest round on every habit you've played was fixed in the right place
                  with at most one hint.
                  {profile.notTried > 0 && <> {profile.notTried} habit{profile.notTried === 1 ? "" : "s"} not tried yet.</>}
                </p>
              ) : (
                <>
                  <p className="muted" style={{ maxWidth: "65ch" }}>
                    Based on your latest round on each habit. Playing one again plants it somewhere else when there's
                    more than one version, so it shows whether the idea stuck.
                  </p>
                  <ul className="weak">
                    {profile.weakAreas.map((habit) => (
                      <li key={habit.app + habit.number}>
                        <div>
                          <div className="row">
                            <span className="mono faint">#{String(habit.number).padStart(2, "0")}</span>
                            <strong>{habit.title}</strong>
                            <span className="pill">{APP_NAMES[habit.app] ?? habit.app}</span>
                            <span className={`pill ${STRENGTH_TONE[habit.strength]}`}>{STRENGTH_TEXT[habit.strength]}</span>
                          </div>
                          <p className="muted" style={{ margin: "0.3rem 0 0" }}>{habit.rule}</p>
                        </div>
                        <button disabled={starting} onClick={() => practise(habit.app, habit.number)}>Play again</button>
                      </li>
                    ))}
                  </ul>
                </>
              )}
            </section>

            {profile.habits.length > 0 && (
              <section style={{ marginTop: "2.5rem" }}>
                <h2>By habit</h2>
                <table className="history">
                  <thead>
                    <tr>
                      <th>App</th>
                      <th>Habit</th>
                      <th>Feature</th>
                      <th style={{ textAlign: "right" }}>Rounds</th>
                      <th style={{ textAlign: "right" }}>Fixed</th>
                      <th style={{ textAlign: "right" }}>Hints per round</th>
                      <th>Latest</th>
                    </tr>
                  </thead>
                  <tbody>
                    {profile.habits.map((habit) => (
                      <tr key={habit.app + habit.number}>
                        <td>{APP_NAMES[habit.app] ?? habit.app}</td>
                        <td>#{String(habit.number).padStart(2, "0")} {habit.title}</td>
                        <td>{habit.feature}</td>
                        <td className="mono" style={{ textAlign: "right" }}>{habit.rounds}</td>
                        <td className="mono" style={{ textAlign: "right" }}>{habit.fixed}</td>
                        <td className="mono" style={{ textAlign: "right" }}>{habit.averageHints}</td>
                        <td><span className={`pill ${STRENGTH_TONE[habit.strength]}`}>{STRENGTH_TEXT[habit.strength]}</span></td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </section>
            )}
          </>
        )}
      </main>
    </>
  );
}
