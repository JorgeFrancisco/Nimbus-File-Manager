package br.com.jorgemelo.nimbusfilemanager.duplicate.domain.repository.projection;

import br.com.jorgemelo.nimbusfilemanager.duplicate.domain.enums.FingerprintFailureReason;

/**
 * How many files exhausted their fingerprint attempts for one reason. Counted
 * per reason so the service, which knows what each reason means, decides which
 * are errors, which are only left out of the comparison and which a retry can
 * still change.
 */
public record FingerprintFailureCount(FingerprintFailureReason reason, long count) {
}