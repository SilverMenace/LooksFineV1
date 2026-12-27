import { useEffect, useState } from "react";
import { api, ApiError, Player } from "./api";
import { Login } from "./pages/Login";
import { Home } from "./pages/Home";
import { RoundPage } from "./pages/Round";
import { ResultPage } from "./pages/Result";
import { ProfilePage } from "./pages/Profile";
import { LeaderboardPage } from "./pages/Leaderboard";

type Route =
  | { name: "home" }
  | { name: "profile" }
  | { name: "leaderboard" }
  | { name: "round"; id: number }
  | { name: "result"; id: number };

function parse(hash: string): Route {
  const round = hash.match(/^#\/round\/(\d+)$/);
  if (round) return { name: "round", id: Number(round[1]) };
  const result = hash.match(/^#\/result\/(\d+)$/);
  if (result) return { name: "result", id: Number(result[1]) };
  if (hash === "#/profile") return { name: "profile" };
  if (hash === "#/leaderboard") return { name: "leaderboard" };
  return { name: "home" };
}

export function go(path: string) {
  window.location.hash = path;
}

export function App() {
  const [player, setPlayer] = useState<Player | null | undefined>(undefined);
  const [route, setRoute] = useState<Route>(() => parse(window.location.hash));

  useEffect(() => {
    const onHash = () => setRoute(parse(window.location.hash));
    window.addEventListener("hashchange", onHash);
    return () => window.removeEventListener("hashchange", onHash);
  }, []);

  useEffect(() => {
    api
      .get<Player>("/api/auth/me")
      .then(setPlayer)
      .catch((e) => setPlayer(e instanceof ApiError && e.status === 401 ? null : null));
  }, []);

  if (player === undefined) return null;
  if (player === null) return <Login onLogin={setPlayer} />;

  const logout = async () => {
    await api.post("/api/auth/logout");
    setPlayer(null);
    go("/");
  };

  switch (route.name) {
    case "round":
      return <RoundPage key={route.id} id={route.id} />;
    case "result":
      return <ResultPage key={route.id} id={route.id} player={player} onLogout={logout} />;
    case "profile":
      return <ProfilePage player={player} onLogout={logout} />;
    case "leaderboard":
      return <LeaderboardPage player={player} onLogout={logout} />;
    default:
      return <Home player={player} onLogout={logout} />;
  }
}
