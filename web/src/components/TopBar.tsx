import { ReactNode, useState } from "react";
import { applyTheme, currentTheme, Theme } from "../theme";

export function ThemeToggle() {
  const [theme, setTheme] = useState<Theme>(currentTheme());
  const next: Theme = theme === "dark" ? "light" : "dark";
  return (
    <button
      className="quiet"
      aria-label={`Switch to ${next} theme`}
      title={`Switch to ${next} theme`}
      onClick={() => {
        applyTheme(next);
        setTheme(next);
      }}
    >
      {theme === "dark" ? "Light" : "Dark"}
    </button>
  );
}

/** The links on every page outside a round: play, profile, leaderboard, then who's logged in. */
export function PlayerNav({ name, current, onLogout }: { name: string; current?: "home" | "profile" | "leaderboard"; onLogout: () => void }) {
  const link = (page: "home" | "profile" | "leaderboard", href: string, label: string) => (
    <a className="nav-link" href={href} aria-current={current === page ? "page" : undefined}>{label}</a>
  );
  return (
    <>
      <nav className="nav" aria-label="Main">
        {link("home", "#/", "Play")}
        {link("profile", "#/profile", "Profile")}
        {link("leaderboard", "#/leaderboard", "Leaderboard")}
      </nav>
      <span className="spacer" />
      <span className="muted">{name}</span>
      <button className="quiet" onClick={onLogout}>Log out</button>
    </>
  );
}

/** The green tick: what a passing check looks like, and what the game teaches you not to trust. */
export function Logo({ size = 22 }: { size?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 26 26" aria-hidden="true">
      <rect x="1" y="1" width="24" height="24" rx="7" fill="var(--good)" />
      <path d="M7.5 13.5l3.6 3.6 7.4-8" fill="none" stroke="var(--surface)" strokeWidth="2.6" strokeLinecap="round" strokeLinejoin="round" />
    </svg>
  );
}

export function TopBar({ children }: { children?: ReactNode }) {
  return (
    <header className="topbar">
      <a className="brand" href="#/">
        <Logo />
        LooksFine
      </a>
      {children}
      <ThemeToggle />
    </header>
  );
}
