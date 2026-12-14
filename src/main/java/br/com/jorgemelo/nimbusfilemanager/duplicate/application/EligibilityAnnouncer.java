package br.com.jorgemelo.nimbusfilemanager.duplicate.application;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import br.com.jorgemelo.nimbusfilemanager.shared.application.dto.EligibilityChanged;

/**
 * What an operation calls, once, when what it just did changed what a
 * published duplicate analysis was computed over.
 *
 * <p>
 * The operations that can do that are spread over quarantine, the file
 * explorer, organization, reconciliation, the inventory and the library switch,
 * and every one of them would otherwise repeat the same two lines: build the
 * event, publish it. Having one collaborator instead is what makes "who
 * announces this" a question with one place to look.
 *
 * <p>
 * A move counts as much as a deletion. The analysis records the folder of each
 * file it compared, because that is what an exclusion is decided on, so a file
 * in a new folder leaves the published result reading as outdated until a
 * regroup over the stored relations - seconds, not a comparison - brings it up
 * to date.
 *
 * <p>
 * <b>Announced at the boundary of the operation, never per file.</b> A
 * quarantine batch moves thousands of files and announces once, and so does an
 * organization run of a hundred thousand. The caller keeps a local count and
 * calls this at the end, which is why nothing here accumulates: the accumulator
 * belongs to the run, not to a singleton two runs would share.
 *
 * <p>
 * {@link DuplicateExclusionService} publishes directly rather than through
 * this: editing the exclusion list is its own change, announced where it is
 * made.
 */
@Service
public class EligibilityAnnouncer {

	private final ApplicationEventPublisher eventPublisher;

	public EligibilityAnnouncer(ApplicationEventPublisher eventPublisher) {
		this.eventPublisher = eventPublisher;
	}

	/**
	 * Says that the set changed, naming the operation that changed it.
	 *
	 * @param origin what happened, in words, and the only thing the failure path
	 * has to explain itself with. It is not read by any decision
	 */
	public void announce(String origin) {
		eventPublisher.publishEvent(new EligibilityChanged(origin));
	}
}