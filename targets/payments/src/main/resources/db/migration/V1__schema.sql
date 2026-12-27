create table users (
    id            bigint generated always as identity primary key,
    email         varchar(254) not null,
    password_hash varchar(100) not null,
    display_name  varchar(80)  not null,
    role          varchar(16)  not null check (role in ('USER', 'MERCHANT', 'ADMIN')),
    created_at    timestamptz  not null default now()
);
create unique index users_email_key on users (lower(email));

-- One wallet per user, plus SYSTEM accounts that represent money entering from outside.
create table accounts (
    id         bigint generated always as identity primary key,
    user_id    bigint references users (id),
    kind       varchar(16)    not null check (kind in ('USER', 'SYSTEM')),
    name       varchar(40),
    balance    numeric(19, 2) not null default 0,
    created_at timestamptz    not null default now(),
    constraint accounts_owner check ((kind = 'USER' and user_id is not null) or (kind = 'SYSTEM' and user_id is null)),
    constraint accounts_no_overdraft check (kind = 'SYSTEM' or balance >= 0)
);
create unique index accounts_user_key on accounts (user_id);

insert into accounts (kind, name) values ('SYSTEM', 'top-up-clearing');

-- Double-entry ledger. Every journal's entries sum to zero; entries are never changed.
create table journals (
    id         bigint generated always as identity primary key,
    kind       varchar(16) not null check (kind in ('TRANSFER', 'REFUND', 'TOP_UP')),
    created_at timestamptz not null default now()
);

create table ledger_entries (
    id         bigint generated always as identity primary key,
    journal_id bigint         not null references journals (id),
    account_id bigint         not null references accounts (id),
    amount     numeric(19, 2) not null check (amount <> 0),
    created_at timestamptz    not null default now()
);
create index ledger_entries_account_idx on ledger_entries (account_id);
create index ledger_entries_journal_idx on ledger_entries (journal_id);

create function ledger_entries_append_only() returns trigger as $$
begin
    raise exception 'ledger entries are append-only';
end;
$$ language plpgsql;

create trigger ledger_entries_no_update
    before update or delete on ledger_entries
    for each row execute function ledger_entries_append_only();

create table transfers (
    id                   bigint generated always as identity primary key,
    sender_account_id    bigint         not null references accounts (id),
    recipient_account_id bigint         not null references accounts (id),
    amount               numeric(19, 2) not null,
    note                 varchar(140),
    idempotency_key      varchar(64),
    journal_id           bigint         not null references journals (id),
    created_at           timestamptz    not null default now()
);
create index transfers_sender_idx on transfers (sender_account_id, created_at);
create index transfers_recipient_idx on transfers (recipient_account_id, created_at);
create index transfers_idempotency_idx on transfers (sender_account_id, idempotency_key);

create table refunds (
    id          bigint generated always as identity primary key,
    transfer_id bigint         not null references transfers (id),
    amount      numeric(19, 2) not null,
    journal_id  bigint         not null references journals (id),
    created_at  timestamptz    not null default now()
);
create index refunds_transfer_idx on refunds (transfer_id);

create table top_ups (
    id         bigint generated always as identity primary key,
    event_id   varchar(64)    not null unique,
    account_id bigint         not null references accounts (id),
    amount     numeric(19, 2) not null check (amount > 0),
    journal_id bigint         not null references journals (id),
    created_at timestamptz    not null default now()
);

create table password_reset_tokens (
    id         bigint generated always as identity primary key,
    user_id    bigint      not null references users (id),
    token_hash varchar(64) not null unique,
    expires_at timestamptz not null,
    used_at    timestamptz,
    created_at timestamptz not null default now()
);

-- Outgoing email. A separate process would deliver these; here they just wait.
create table outbox_emails (
    id         bigint generated always as identity primary key,
    recipient  varchar(254)  not null,
    subject    varchar(200)  not null,
    body       varchar(4000) not null,
    created_at timestamptz   not null default now()
);
