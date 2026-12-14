package br.com.jorgemelo.nimbusfilemanager.duplicate.application;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import br.com.jorgemelo.nimbusfilemanager.shared.application.dto.EligibilityChanged;

/** How an operation says, once, that what an analysis read has changed. */
class EligibilityAnnouncerTest {

	private final ApplicationEventPublisher eventPublisher = mock(ApplicationEventPublisher.class);

	private final EligibilityAnnouncer announcer = new EligibilityAnnouncer(eventPublisher);

	@Test
	void announcesTheFactAndTheOperationThatCausedIt() {
		announcer.announce("quarantine restore");

		verify(eventPublisher).publishEvent(new EligibilityChanged("quarantine restore"));
	}
}