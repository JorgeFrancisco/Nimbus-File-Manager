-- ============================================================
-- fingerprint_failure: videos too short to compare are told apart
--
-- A video that shows fewer frames than a fingerprint compares - a clip of a
-- fraction of a second, a GIF turned into two frames - was refused as if its
-- sampling had failed, recorded as an unsupported format and counted as an
-- error of the run. It now has a reason of its own, which the run does not
-- count as an error.
--
-- The reason comes from the file's packets, which only a new attempt reads, so
-- the failures of the short sampling are forgotten and the next video
-- fingerprint pass records the right reason for each one. A video whose
-- sampling really fell short is refused again, as it was.
-- ============================================================
DELETE FROM fingerprint_failure
WHERE kind = 'VIDEO_PHASH'
  AND last_error LIKE 'Sampling produced % frames planned for video: %';