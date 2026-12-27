-- Which sample app a round is played on. Rounds from before the second app were all payments.
alter table rounds add column app varchar(16) not null default 'payments';
