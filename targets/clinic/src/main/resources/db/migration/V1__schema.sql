create table users (
    id              bigint generated always as identity primary key,
    email           varchar(254) not null,
    password_hash   varchar(100) not null,
    display_name    varchar(80)  not null,
    role            varchar(16)  not null check (role in ('PATIENT', 'DOCTOR', 'ADMIN')),
    active          boolean      not null default true,
    session_version integer      not null default 0,
    created_at      timestamptz  not null default now()
);
create unique index users_email_key on users (lower(email));

-- Extra details for users with the DOCTOR role.
create table doctors (
    user_id   bigint      primary key references users (id),
    specialty varchar(80) not null
);

-- A time a doctor can be booked. Capacity is how many patients can book it.
create table slots (
    id               bigint generated always as identity primary key,
    doctor_id        bigint         not null references doctors (user_id),
    starts_at        timestamptz    not null,
    duration_minutes integer        not null check (duration_minutes between 5 and 240),
    capacity         integer        not null check (capacity between 1 and 20),
    fee              numeric(19, 2) not null,
    created_at       timestamptz    not null default now()
);
create index slots_doctor_idx on slots (doctor_id, starts_at);
create index slots_starts_idx on slots (starts_at);

create table appointments (
    id              bigint generated always as identity primary key,
    slot_id         bigint         not null references slots (id),
    patient_id      bigint         not null references users (id),
    doctor_id       bigint         not null references doctors (user_id),
    fee             numeric(19, 2) not null,
    status          varchar(16)    not null check (status in ('BOOKED', 'CANCELLED')),
    idempotency_key varchar(64),
    created_at      timestamptz    not null default now(),
    cancelled_at    timestamptz
);
create index appointments_slot_idx on appointments (slot_id, status);
create index appointments_patient_idx on appointments (patient_id, created_at);
create index appointments_doctor_idx on appointments (doctor_id, created_at);
create index appointments_idempotency_idx on appointments (patient_id, idempotency_key);

-- Clinic credit: one account per patient, plus an append-only list of everything that ever changed it.
create table credit_accounts (
    patient_id bigint         primary key references users (id),
    balance    numeric(19, 2) not null default 0,
    constraint credit_accounts_no_overdraft check (balance >= 0)
);

create table credit_entries (
    id             bigint generated always as identity primary key,
    patient_id     bigint         not null references credit_accounts (patient_id),
    amount         numeric(19, 2) not null check (amount <> 0),
    kind           varchar(16)    not null check (kind in ('TOP_UP', 'BOOKING', 'REFUND')),
    appointment_id bigint         references appointments (id),
    created_at     timestamptz    not null default now()
);
create index credit_entries_patient_idx on credit_entries (patient_id);
create index credit_entries_appointment_idx on credit_entries (appointment_id);

create function credit_entries_append_only() returns trigger as $$
begin
    raise exception 'credit entries are append-only';
end;
$$ language plpgsql;

create trigger credit_entries_no_update
    before update or delete on credit_entries
    for each row execute function credit_entries_append_only();

create table refunds (
    id             bigint generated always as identity primary key,
    appointment_id bigint         not null references appointments (id),
    amount         numeric(19, 2) not null,
    entry_id       bigint         not null references credit_entries (id),
    created_at     timestamptz    not null default now()
);
create index refunds_appointment_idx on refunds (appointment_id);

create table top_ups (
    id         bigint generated always as identity primary key,
    event_id   varchar(64)    not null unique,
    patient_id bigint         not null references credit_accounts (patient_id),
    amount     numeric(19, 2) not null check (amount > 0),
    entry_id   bigint         not null references credit_entries (id),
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
