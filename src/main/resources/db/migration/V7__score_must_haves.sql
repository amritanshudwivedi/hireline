-- Phase 3b: ranking puts everyone with all must-haves above anyone missing one,
-- so that fact gets its own column instead of living only inside breakdown.
ALTER TABLE resume_score
    ADD COLUMN must_haves_met boolean NOT NULL;
