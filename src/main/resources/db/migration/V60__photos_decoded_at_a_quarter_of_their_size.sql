-- ============================================================
-- media_fingerprint: validate the payload of the reduced-decode photo algorithm
-- FFMPEG_LANCZOS_PHASH_256_V2 stores exactly what V1 stored - one row per photo,
-- a 32-byte 256-bit pHash in hash_bytes and a 1024-byte 32x32 luminance sample
-- in sample_bytes - and differs only in how the photo was decoded: at a quarter
-- of its size where the decoder can, instead of at full size. The sample is
-- close to V1's but not the same, which is why the identifier changed.
--
-- Without this the new rows would pass the CHECK untested - an algorithm the
-- constraint does not name satisfies every branch of it.
--
-- Purely additive, as V56 was for the video algorithm: no row is read,
-- rewritten or deleted. The V1 rows stay valid V1 rows - the backlog treats a
-- photo without a V2 row as pending, so the photos fingerprinted under V1 come
-- back on their own, and until they do their old rows stay what they are.
-- ============================================================
ALTER TABLE media_fingerprint DROP CONSTRAINT ck_media_fingerprint_phash_payload;

ALTER TABLE media_fingerprint ADD CONSTRAINT ck_media_fingerprint_phash_payload
    CHECK (
        (algorithm <> 'FFMPEG_LANCZOS_PHASH_256_V1'
            OR (hash_bytes IS NOT NULL AND sample_bytes IS NOT NULL
                AND octet_length(hash_bytes) = 32 AND octet_length(sample_bytes) = 1024))
        AND
        (algorithm <> 'FFMPEG_LANCZOS_PHASH_256_V2'
            OR (hash_bytes IS NOT NULL AND sample_bytes IS NOT NULL
                AND octet_length(hash_bytes) = 32 AND octet_length(sample_bytes) = 1024))
        AND
        (algorithm <> 'FFMPEG_LANCZOS_PHASH_256_FRAMES_V1'
            OR (hash_bytes IS NOT NULL AND sample_bytes IS NOT NULL
                AND octet_length(hash_bytes) = 32 AND octet_length(sample_bytes) = 1024))
        AND
        (algorithm <> 'FFMPEG_LANCZOS_PHASH_256_FRAMES_V2'
            OR (hash_bytes IS NOT NULL AND sample_bytes IS NOT NULL
                AND octet_length(hash_bytes) = 32 AND octet_length(sample_bytes) = 1024))
    );