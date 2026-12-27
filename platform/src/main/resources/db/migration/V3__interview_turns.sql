-- The interview became a conversation of turns: three main questions, one at a time, each possibly followed
-- by one follow-up. Each turn keeps its question, the code it is about, the answer and the feedback.
alter table interviews rename column questions to turns;
alter table interviews drop column answers;
alter table interviews drop column feedback;
alter table interviews drop column mark_millis;
