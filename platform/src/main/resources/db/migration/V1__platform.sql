create table players (
    id            bigint generated always as identity primary key,
    name          varchar(40)  not null,
    password_hash varchar(100) not null,
    created_at    timestamptz  not null default now()
);
create unique index players_name_key on players (lower(name));

-- Login sessions. Only a hash of the token is stored; the token itself lives in the player's cookie.
create table sessions (
    token_hash char(64)    primary key,
    player_id  bigint      not null references players (id),
    created_at timestamptz not null default now(),
    expires_at timestamptz not null
);

create table rounds (
    id               bigint generated always as identity primary key,
    player_id        bigint      not null references players (id),
    mode             varchar(8)  not null check (mode in ('GUIDED', 'HUNT')),
    habit_id         varchar(8),
    plant_id         varchar(16),
    status           varchar(12) not null default 'SETTING_UP'
                         check (status in ('SETTING_UP', 'READY', 'FINISHED', 'BROKEN')),
    story            text,
    planted_evidence text,
    hints_used       int         not null default 0 check (hints_used between 0 and 3),
    wrong_nothing    int         not null default 0,
    outcome          varchar(24),
    started_at       timestamptz,
    finished_at      timestamptz,
    created_at       timestamptz not null default now(),
    constraint rounds_clean_only_in_hunt check (plant_id is not null or mode = 'HUNT')
);
create index rounds_player_idx on rounds (player_id, id);

-- What the player sent: only the files they changed, where they said the hole was, and why.
create table submissions (
    id            bigint generated always as identity primary key,
    round_id      bigint        not null references rounds (id),
    nothing_wrong boolean       not null,
    files         text          not null default '{}',
    marked_file   varchar(300),
    marked_line   int,
    explanation   varchar(2000),
    place_correct boolean       not null default false,
    created_at    timestamptz   not null default now()
);
create index submissions_round_idx on submissions (round_id, id);

-- The job queue. The judge claims work with FOR UPDATE SKIP LOCKED and holds a lease that it keeps
-- renewing; if the judge dies, the lease runs out and the job is claimed again.
create table jobs (
    id            bigint generated always as identity primary key,
    kind          varchar(8)  not null check (kind in ('SETUP', 'CHECK')),
    round_id      bigint      not null references rounds (id),
    submission_id bigint      unique references submissions (id),
    status        varchar(8)  not null default 'QUEUED' check (status in ('QUEUED', 'RUNNING', 'DONE', 'FAILED')),
    stage         varchar(160),
    attempts      int         not null default 0,
    locked_by     varchar(64),
    locked_until  timestamptz,
    last_error    text,
    created_at    timestamptz not null default now(),
    updated_at    timestamptz not null default now(),
    finished_at   timestamptz,
    constraint jobs_check_has_submission check ((kind = 'CHECK') = (submission_id is not null))
);
create index jobs_waiting_idx on jobs (id) where status in ('QUEUED', 'RUNNING');
create unique index jobs_one_setup_per_round on jobs (round_id) where kind = 'SETUP';

-- One verdict per submission and one score per round, enforced by primary keys: a job that runs twice
-- (because the judge crashed after finishing the work) can never record a second result.
create table verdicts (
    submission_id bigint      primary key references submissions (id),
    passed        boolean     not null,
    headline      text        not null,
    details       text        not null,
    evidence      text        not null,
    report        text,
    created_at    timestamptz not null default now()
);

create table scores (
    round_id   bigint      primary key references rounds (id),
    player_id  bigint      not null references players (id),
    points     int         not null,
    breakdown  text        not null,
    created_at timestamptz not null default now()
);
