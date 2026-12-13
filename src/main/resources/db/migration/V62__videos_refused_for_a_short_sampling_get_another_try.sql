-- ============================================================
-- fingerprint_failure: videos refused for a short sampling get another try
--
-- A phone clip's picture often stops before the duration the catalog holds:
-- an edit list cuts its last frames and leaves them in the file marked to be
-- discarded, or its sound runs past the last frame. Sampling planned over the
-- catalog's duration then found no frame at the tail, and the video was
-- refused as unsupported - a terminal reason, so no later pass would try it.
-- Sampling now plans again over where the picture really ends.
--
-- The failures of that one kind are forgotten, so the next video fingerprint
-- pass picks those videos up on its own. Only rows whose message is the short
-- sampling's are touched; every other failure keeps its record and its budget.
-- ============================================================
DELETE FROM fingerprint_failure
WHERE kind = 'VIDEO_PHASH'
  AND last_error LIKE 'Sampling produced % frames planned for video: %';