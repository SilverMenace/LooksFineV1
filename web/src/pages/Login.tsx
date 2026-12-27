import { FormEvent, useState } from "react";
import { api, Player } from "../api";
import { ThemeToggle } from "../components/TopBar";

export function Login({ onLogin }: { onLogin: (player: Player) => void }) {
  const [mode, setMode] = useState<"login" | "signup">("login");
  const [name, setName] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const submit = async (event: FormEvent) => {
    event.preventDefault();
    setBusy(true);
    setError(null);
    try {
      onLogin(await api.post<Player>(`/api/auth/${mode}`, { name, password }));
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <main className="page" style={{ maxWidth: 440, paddingTop: "12vh" }}>
      <div className="row" style={{ justifyContent: "space-between", marginBottom: "1.5rem" }}>
        <span className="brand" style={{ fontSize: "1.6rem" }}>
          Looks<span style={{ color: "var(--accent)" }}>Fine</span>
        </span>
        <ThemeToggle />
      </div>
      <p className="muted" style={{ fontSize: "1.05rem" }}>
        Find the security holes in code that passes its tests.
      </p>
      <form className="card stack" onSubmit={submit} style={{ marginTop: "1.5rem" }}>
        <h2>{mode === "login" ? "Log in" : "Make an account"}</h2>
        <div>
          <label htmlFor="name">Name</label>
          <input id="name" value={name} onChange={(e) => setName(e.target.value)} autoComplete="username" required minLength={2} maxLength={40} />
        </div>
        <div>
          <label htmlFor="password">Password</label>
          <input
            id="password"
            type="password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            autoComplete={mode === "login" ? "current-password" : "new-password"}
            required
            minLength={8}
          />
          {mode === "signup" && <p className="faint" style={{ fontSize: "0.82rem", margin: "0.3rem 0 0" }}>At least 8 characters.</p>}
        </div>
        {error && <p className="error-text" role="alert">{error}</p>}
        <div className="row" style={{ justifyContent: "space-between" }}>
          <button className="primary" type="submit" disabled={busy}>
            {mode === "login" ? "Log in" : "Start playing"}
          </button>
          <button type="button" className="quiet" onClick={() => setMode(mode === "login" ? "signup" : "login")}>
            {mode === "login" ? "New here? Make an account" : "I have an account"}
          </button>
        </div>
      </form>
    </main>
  );
}
