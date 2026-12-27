import { useEffect, useState } from "react";
import { api, LeaderboardEntry, Player } from "../api";
import { PlayerNav, TopBar } from "../components/TopBar";

export function LeaderboardPage({ player, onLogout }: { player: Player; onLogout: () => void }) {
  const [entries, setEntries] = useState<LeaderboardEntry[] | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    api.get<LeaderboardEntry[]>("/api/leaderboard").then(setEntries).catch((e) => setError(e.message));
  }, []);

  return (
    <>
      <TopBar>
        <PlayerNav name={player.name} current="leaderboard" onLogout={onLogout} />
      </TopBar>
      <main className="page">
        <h1>Leaderboard</h1>
        <p className="muted" style={{ maxWidth: "65ch" }}>
          Points come only from the judge: the attacks, the app's own tests, hints taken and time. The interview's
          feedback never counts.
        </p>
        {error && <p className="notice bad" role="alert">{error}</p>}
        {entries && entries.length === 0 && <p className="muted">Nobody has finished a round yet.</p>}
        {entries && entries.length > 0 && (
          <table className="history leaderboard">
            <thead>
              <tr>
                <th style={{ textAlign: "right" }}>#</th>
                <th>Player</th>
                <th style={{ textAlign: "right" }}>Points</th>
                <th style={{ textAlign: "right" }}>Rounds</th>
                <th style={{ textAlign: "right" }}>Fixed</th>
                <th style={{ textAlign: "right" }}>Hunts fixed</th>
                <th style={{ textAlign: "right" }}>Clean spotted</th>
              </tr>
            </thead>
            <tbody>
              {entries.map((entry) => (
                <tr key={entry.name} className={entry.you ? "you" : undefined} aria-current={entry.you ? "true" : undefined}>
                  <td className="mono" style={{ textAlign: "right" }}>{entry.rank}</td>
                  <td>{entry.name}{entry.you && <span className="faint"> (you)</span>}</td>
                  <td className="mono" style={{ textAlign: "right" }}>{entry.points}</td>
                  <td className="mono" style={{ textAlign: "right" }}>{entry.rounds}</td>
                  <td className="mono" style={{ textAlign: "right" }}>{entry.fixed}</td>
                  <td className="mono" style={{ textAlign: "right" }}>{entry.huntsFixed}</td>
                  <td className="mono" style={{ textAlign: "right" }}>{entry.cleanSpotted}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </main>
    </>
  );
}
