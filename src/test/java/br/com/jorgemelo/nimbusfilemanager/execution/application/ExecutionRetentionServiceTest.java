package br.com.jorgemelo.nimbusfilemanager.execution.application;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;

import br.com.jorgemelo.nimbusfilemanager.shared.domain.enums.ExecutionType;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.repository.ExecutionRepository;

@ExtendWith(MockitoExtension.class)
class ExecutionRetentionServiceTest {

	private static final Set<ExecutionType> ALL = EnumSet.allOf(ExecutionType.class);
	private static final Set<ExecutionType> PREVIEWS = EnumSet.of(ExecutionType.ORGANIZATION_PREVIEW);

	@Mock
	private ExecutionRepository executionRepository;

	private ExecutionRetentionService service() {
		return new ExecutionRetentionService(executionRepository, Clock.systemDefaultZone());
	}

	@Test
	void deleteOlderThanDaysUsesCutoffInThePast() {
		when(executionRepository.deleteFinishedBefore(any(), any(), any())).thenReturn(4);

		LocalDateTime before = LocalDateTime.now();

		int removed = service().deleteOlderThanDays(30, null);

		ArgumentCaptor<LocalDateTime> cutoff = ArgumentCaptor.forClass(LocalDateTime.class);

		verify(executionRepository).deleteFinishedBefore(cutoff.capture(), eq(ALL), any());

		Assertions.assertThat(removed).isEqualTo(4);
		Assertions.assertThat(cutoff.getValue()).isBefore(before.minusDays(29)).isAfter(before.minusDays(31));
	}

	@Test
	void deleteOlderThanDaysOfOneTypeTouchesOnlyThatType() {
		when(executionRepository.deleteFinishedBefore(any(), eq(PREVIEWS), any())).thenReturn(6);

		Assertions.assertThat(service().deleteOlderThanDays(30, ExecutionType.ORGANIZATION_PREVIEW)).isEqualTo(6);
	}

	@Test
	void deleteOlderThanZeroDaysStillDeletesFinishedBeforeNow() {
		when(executionRepository.deleteFinishedBefore(any(), any(), any())).thenReturn(2);

		Assertions.assertThat(service().deleteOlderThanDays(0, null)).isEqualTo(2);
	}

	@Test
	void deleteOlderThanRejectsNegativeDays() {
		Assertions.assertThatIllegalArgumentException().isThrownBy(() -> service().deleteOlderThanDays(-1, null));

		verify(executionRepository, never()).deleteFinishedBefore(any(), any(), any());
	}

	@Test
	void keepLatestZeroDeletesAllFinished() {
		when(executionRepository.deleteAllFinished(eq(ALL), any())).thenReturn(7);

		Assertions.assertThat(service().keepLatest(0, null)).isEqualTo(7);

		verify(executionRepository, never()).findFinishedIdsByStartedAtDesc(any(), any());
	}

	@Test
	void keepLatestZeroOfOneTypeDeletesOnlyThatType() {
		when(executionRepository.deleteAllFinished(eq(PREVIEWS), any())).thenReturn(3);

		Assertions.assertThat(service().keepLatest(0, ExecutionType.ORGANIZATION_PREVIEW)).isEqualTo(3);
	}

	@Test
	void keepLatestDeletesEverythingExceptTheMostRecentIds() {
		when(executionRepository.findFinishedIdsByStartedAtDesc(eq(ALL), any(Pageable.class)))
				.thenReturn(List.of(10L, 9L, 8L));
		when(executionRepository.deleteFinishedNotIn(eq(List.of(10L, 9L, 8L)), eq(ALL), any())).thenReturn(5);

		Assertions.assertThat(service().keepLatest(3, null)).isEqualTo(5);
	}

	/** The ones kept and the ones removed come from the same type. */
	@Test
	void keepLatestOfOneTypeCountsAndDeletesWithinThatType() {
		when(executionRepository.findFinishedIdsByStartedAtDesc(eq(PREVIEWS), any(Pageable.class)))
				.thenReturn(List.of(4L));
		when(executionRepository.deleteFinishedNotIn(eq(List.of(4L)), eq(PREVIEWS), any())).thenReturn(2);

		Assertions.assertThat(service().keepLatest(1, ExecutionType.ORGANIZATION_PREVIEW)).isEqualTo(2);
	}

	@Test
	void keepLatestDoesNothingWhenThereAreNoFinishedExecutions() {
		when(executionRepository.findFinishedIdsByStartedAtDesc(any(), any(Pageable.class))).thenReturn(List.of());

		Assertions.assertThat(service().keepLatest(3, null)).isZero();

		verify(executionRepository, never()).deleteFinishedNotIn(any(), any(), any());
	}

	@Test
	void keepLatestRejectsNegativeCount() {
		Assertions.assertThatIllegalArgumentException().isThrownBy(() -> service().keepLatest(-1, null));

		verify(executionRepository, never()).deleteAllFinished(any(), any());
		verify(executionRepository, never()).findFinishedIdsByStartedAtDesc(any(), any());
	}
}