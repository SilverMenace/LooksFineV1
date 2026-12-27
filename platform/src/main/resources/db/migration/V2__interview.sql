-- The follow-up interview after a finished round: three questions about the round's code, the player's
-- answers, and the model's feedback. It has no link to scores: the interview can never change points.
create table interviews (
    round_id      bigint      primary key references rounds (id),
    status        varchar(8)  not null check (status in ('ASKING', 'READY', 'MARKING', 'DONE', 'FAILED')),
    model         varchar(80) not null,
    questions     text,
    answers       text,
    feedback      text,
    error         text,
    ask_millis    int,
    mark_millis   int,
    created_at    timestamptz not null default now(),
    updated_at    timestamptz not null default now()
);
