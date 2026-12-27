// Every call goes to the same origin. The session lives in an HttpOnly cookie; the X-LooksFine header
// is what the server requires on every request that changes something (its CSRF defence).

export class ApiError extends Error {
  constructor(public status: number, message: string) {
    super(message);
  }
}

async function call<T>(method: string, path: string, body?: unknown): Promise<T> {
  const response = await fetch(path, {
    method,
    credentials: "same-origin",
    headers: {
      "X-LooksFine": "1",
      ...(body === undefined ? {} : { "Content-Type": "application/json" }),
    },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  if (!response.ok) {
    let message = `Something went wrong (HTTP ${response.status})`;
    try {
      const problem = await response.json();
      if (problem?.detail) message = problem.detail;
    } catch {
      /* not JSON */
    }
    throw new ApiError(response.status, message);
  }
  if (response.status === 204) return undefined as T;
  return response.json() as Promise<T>;
}

export const api = {
  get: <T>(path: string) => call<T>("GET", path),
  post: <T>(path: string, body?: unknown) => call<T>("POST", path, body ?? {}),
};

export type Player = { id: number; name: string };

export type Challenges = {
  app: string;
  apps: { id: string; description: string }[];
  guided: { number: number; feature: string; level: string; solved: boolean }[];
  huntUnlocked: boolean;
  guidedFinished: number;
  huntUnlocksAfter: number;
};

export type RoundSummary = {
  id: number;
  app: string;
  mode: "GUIDED" | "HUNT";
  status: string;
  outcome: string | null;
  challenge: number | null;
  feature: string | null;
  points: number | null;
  createdAt: string;
};

export type CodeFile = { path: string; content: string; editable: boolean };

export type Attempt = {
  id: number;
  nothingWrong: boolean;
  status: string;
  stage: string | null;
  passed: boolean | null;
  headline: string | null;
};

export type Round = {
  id: number;
  app: string;
  mode: "GUIDED" | "HUNT";
  status: "SETTING_UP" | "READY" | "FINISHED" | "BROKEN";
  setupStage: string | null;
  story: string | null;
  feature: string | null;
  level: string | null;
  challenge: number | null;
  startedAt: string | null;
  finishedAt: string | null;
  hints: string[];
  files: CodeFile[];
  attempts: Attempt[];
  outcome: string | null;
};

export type Submission = {
  id: number;
  roundId: number;
  status: "QUEUED" | "RUNNING" | "DONE" | "FAILED";
  stage: string | null;
  passed: boolean | null;
  headline: string | null;
  details: string[];
  roundFinished: boolean;
};

export type Exchange = {
  actor: string;
  method: string;
  path: string;
  requestHeaders: Record<string, string>;
  requestBody: string | null;
  status: number;
  responseBody: string | null;
};

export type Result = {
  roundId: number;
  app: string;
  mode: string;
  outcome: string;
  clean: boolean;
  habit: {
    number: number;
    title: string;
    level: string;
    feature: string;
    description: string;
    explanation: string;
    rule: string;
  } | null;
  changes: { path: string; original: string; given: string }[];
  replay: { story: string | null; before: Exchange[]; afterHeadline: string | null; after: Exchange[] };
  mark: { file: string; line: number; correct: boolean; explanation: string } | null;
  points: number | null;
  breakdown: Record<string, number>;
  seconds: number;
  hintsUsed: number;
};

export type HabitStats = {
  app: string;
  number: number;
  title: string;
  feature: string;
  rule: string;
  rounds: number;
  fixed: number;
  revealed: number;
  averageHints: number;
  strength: "solid" | "shaky" | "weak";
};

export type Profile = {
  name: string;
  joined: string;
  totals: {
    points: number;
    finished: number;
    fixed: number;
    revealed: number;
    cleanSpotted: number;
    wrongClaims: number;
    hints: number;
  };
  rank: number | null;
  habits: HabitStats[];
  weakAreas: HabitStats[];
  notTried: number;
};

export type LeaderboardEntry = {
  rank: number;
  name: string;
  points: number;
  rounds: number;
  fixed: number;
  huntsFixed: number;
  cleanSpotted: number;
  you: boolean;
};

export type InterviewTurn = {
  kind: "main" | "followup";
  question: string;
  file: string;
  method: string;
  startLine: number;
  endLine: number;
  code: string;
  answer: string | null;
  verdict: "solid" | "partly" | "missed" | null;
  comment: string | null;
  seconds: number | null;
};

export type Interview = {
  status: "NONE" | "ASKING" | "READY" | "MARKING" | "DONE" | "FAILED";
  available: boolean;
  model: string;
  turns: InterviewTurn[];
  error: string | null;
  askSeconds: number | null;
};

/** The app picked on the home page, remembered in this browser only. */
export const APP_KEY = "looksfine.app";

export function savedApp(): string {
  try {
    return localStorage.getItem(APP_KEY) ?? "payments";
  } catch {
    return "payments";
  }
}

export function saveApp(app: string) {
  try {
    localStorage.setItem(APP_KEY, app);
  } catch {
    /* private window: remember nothing */
  }
}

export const APP_NAMES: Record<string, string> = { payments: "Payments", clinic: "Clinic" };
