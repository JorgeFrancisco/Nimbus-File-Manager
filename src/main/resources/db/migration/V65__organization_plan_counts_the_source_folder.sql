-- ============================================================
-- organization_plan: how much of the source folder a plan covers
--
-- A plan takes the first files of the source folder up to the limit and said
-- nothing of the rest, so the only way to know when a folder would be done
-- was to run it and see. The plan now keeps every file under the source and
-- the ones the limit left for a later run.
--
-- Additive: a plan stored before has no count, and the screen says nothing
-- about it rather than a zero. Plans expire within hours, so none of them is
-- worth recounting.
-- ============================================================
ALTER TABLE organization_plan ADD COLUMN source_file_count BIGINT;
ALTER TABLE organization_plan ADD COLUMN source_files_left BIGINT;