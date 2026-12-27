-- Bumped whenever the password changes. Login tokens carry it, so older tokens stop working.
alter table users add column session_version integer not null default 0;
