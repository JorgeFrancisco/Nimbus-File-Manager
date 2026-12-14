package br.com.jorgemelo.nimbusfilemanager.conversion.infrastructure.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.assertj.core.api.Assertions;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.Authentication;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.ui.Model;

import br.com.jorgemelo.nimbusfilemanager.conversion.application.ConversionCandidateService;
import br.com.jorgemelo.nimbusfilemanager.conversion.application.ConversionLauncherService;
import br.com.jorgemelo.nimbusfilemanager.conversion.application.ConversionProgressService;
import br.com.jorgemelo.nimbusfilemanager.conversion.application.HardwareEncoderProbe;
import br.com.jorgemelo.nimbusfilemanager.conversion.application.constants.ConversionConstants;
import br.com.jorgemelo.nimbusfilemanager.conversion.application.dto.ConversionCandidateView;
import br.com.jorgemelo.nimbusfilemanager.conversion.application.dto.ConversionOptions;
import br.com.jorgemelo.nimbusfilemanager.conversion.application.dto.ConversionProgress;
import br.com.jorgemelo.nimbusfilemanager.conversion.application.dto.ConversionRequest;
import br.com.jorgemelo.nimbusfilemanager.conversion.domain.enums.AudioHandling;
import br.com.jorgemelo.nimbusfilemanager.conversion.domain.enums.ConversionQuality;
import br.com.jorgemelo.nimbusfilemanager.conversion.domain.enums.NameAffixPosition;
import br.com.jorgemelo.nimbusfilemanager.conversion.domain.enums.OriginalDisposition;
import br.com.jorgemelo.nimbusfilemanager.execution.application.ExecutionCancellationService;
import br.com.jorgemelo.nimbusfilemanager.execution.application.dto.EtaEstimate;
import br.com.jorgemelo.nimbusfilemanager.preferences.application.UserPagePreferenceService;
import br.com.jorgemelo.nimbusfilemanager.quarantine.application.QuarantineRetentionPolicy;
import br.com.jorgemelo.nimbusfilemanager.settings.application.QuarantineFolderPolicy;
import br.com.jorgemelo.nimbusfilemanager.shared.application.constants.SharedConstants;
import br.com.jorgemelo.nimbusfilemanager.shared.domain.model.Execution;

class ConversionWebControllerTest {

	private final ConversionCandidateService conversionCandidateService = mock(ConversionCandidateService.class);
	private final ConversionLauncherService launcher = mock(ConversionLauncherService.class);
	private final ConversionProgressService conversionProgressService = mock(ConversionProgressService.class);
	private final ExecutionCancellationService executionCancellationService = mock(ExecutionCancellationService.class);
	private final QuarantineFolderPolicy quarantineFolderPolicy = mock(QuarantineFolderPolicy.class);
	private final QuarantineRetentionPolicy quarantineRetentionPolicy = mock(QuarantineRetentionPolicy.class);
	private final UserPagePreferenceService preferences = mock(UserPagePreferenceService.class);
	private final HardwareEncoderProbe hardwareEncoderProbe = mock(HardwareEncoderProbe.class);
	private final ConversionWebController controller = new ConversionWebController(conversionCandidateService, launcher,
			conversionProgressService, executionCancellationService, quarantineFolderPolicy, quarantineRetentionPolicy,
			preferences, hardwareEncoderProbe);

	private final Authentication authentication = mock(Authentication.class);

	ConversionWebControllerTest() {
		when(authentication.getName()).thenReturn("jorge");
		when(preferences.find(any(), any())).thenReturn(Map.of());
		when(conversionCandidateService.candidates(any())).thenReturn(new PageImpl<>(List.of()));
	}

	/**
	 * The browser keeps the selection across pagination, so it can name files a
	 * finished batch already converted. Which of them survive is the server's call.
	 */
	@Test
	void answersWhichStoredIdsAreStillConvertible() {
		UUID alive = UUID.randomUUID();
		UUID gone = UUID.randomUUID();

		when(conversionCandidateService.convertible(List.of(alive, gone))).thenReturn(List.of(alive));

		ConversionRequest request = new ConversionRequest(List.of(alive, gone), null, null, null, null, null);

		Assertions.assertThat(controller.selection(request)).containsExactly(alive);
	}

	@Test
	void treatsAMissingSelectionBodyAsAnEmptySelection() {
		when(conversionCandidateService.convertible(List.of())).thenReturn(List.of());

		Assertions.assertThat(controller.selection(null)).isEmpty();
	}

	@Test
	void rendersTheScreenWithTheRecommendedOptionsOnAFirstVisit() {
		Model model = new ExtendedModelMap();

		when(quarantineFolderPolicy.root()).thenReturn(Optional.of(Path.of("D:", "trash")));

		Assertions.assertThat(controller.conversion(null, null, authentication, model)).isEqualTo("app/conversion");

		Assertions.assertThat(model.getAttribute("quality")).isEqualTo(ConversionQuality.BALANCED.name());
		Assertions.assertThat(model.getAttribute("audio")).isEqualTo(AudioHandling.AUTO.name());
		Assertions.assertThat(model.getAttribute("disposition")).isEqualTo(OriginalDisposition.KEEP.name());
		Assertions.assertThat(model.getAttribute("quarantineConfigured")).isEqualTo(true);
	}

	@Test
	void tellsHowLongAQuarantinedOriginalSurvivesBeforeThePurgeTakesIt() {
		Model model = new ExtendedModelMap();

		when(quarantineRetentionPolicy.retentionDays()).thenReturn(90);

		controller.conversion(null, null, authentication, model);

		Assertions.assertThat(model.getAttribute("quarantineRetentionDays")).isEqualTo(90);
	}

	@Test
	void promisesNoDeadlineWhenNoPurgeIsScheduled() {
		Model model = new ExtendedModelMap();

		when(quarantineRetentionPolicy.retentionDays()).thenReturn(0);

		controller.conversion(null, null, authentication, model);

		Assertions.assertThat(model.getAttribute("quarantineRetentionDays")).isEqualTo(0);
	}

	@Test
	void reopensTheScreenWithTheOptionsTheUserLastUsed() {
		Model model = new ExtendedModelMap();

		when(preferences.find("jorge", ConversionConstants.PAGE_KEY)).thenReturn(Map.of(ConversionConstants.QUALITY_KEY,
				ConversionQuality.HIGH_QUALITY.name(), ConversionConstants.AUDIO_KEY, AudioHandling.COPY.name(),
				ConversionConstants.DISPOSITION_KEY, OriginalDisposition.QUARANTINE.name()));
		when(quarantineFolderPolicy.root()).thenReturn(Optional.of(Path.of("D:", "trash")));

		controller.conversion(null, null, authentication, model);

		Assertions.assertThat(model.getAttribute("quality")).isEqualTo(ConversionQuality.HIGH_QUALITY.name());
		Assertions.assertThat(model.getAttribute("audio")).isEqualTo(AudioHandling.COPY.name());
		Assertions.assertThat(model.getAttribute("disposition")).isEqualTo(OriginalDisposition.QUARANTINE.name());
	}

	/**
	 * Without a quarantine folder the original can only be kept, so the screen
	 * shows that - not the quarantine chosen back when there was one.
	 */
	@Test
	void showsTheOriginalKeptWhenThereIsNoQuarantineToMoveItTo() {
		Model model = new ExtendedModelMap();

		when(preferences.find("jorge", ConversionConstants.PAGE_KEY)).thenReturn(
				Map.of(ConversionConstants.DISPOSITION_KEY, OriginalDisposition.QUARANTINE.name()));
		when(quarantineFolderPolicy.root()).thenReturn(Optional.empty());

		controller.conversion(null, null, authentication, model);

		Assertions.assertThat(model.getAttribute("disposition")).isEqualTo(OriginalDisposition.KEEP.name());
		Assertions.assertThat(model.getAttribute("quarantineConfigured")).isEqualTo(false);
	}

	/**
	 * Paging is offered where there is a page to go to, and held while a batch
	 * runs.
	 */
	@Test
	void pagingIsOfferedOnlyWhereThereIsAPageAndNoBatchRunning() {
		when(conversionCandidateService.candidates(any()))
				.thenReturn(new PageImpl<>(List.of(), PageRequest.of(1, 50), 500));

		Model idle = new ExtendedModelMap();
		Model busy = new ExtendedModelMap();

		controller.conversion(1, 50, authentication, idle);

		when(conversionProgressService.running()).thenReturn(true);

		controller.conversion(1, 50, authentication, busy);

		Assertions.assertThat(idle.getAttribute("canGoBack")).isEqualTo(true);
		Assertions.assertThat(idle.getAttribute("canGoForward")).isEqualTo(true);
		Assertions.assertThat(busy.getAttribute("canGoBack")).isEqualTo(false);
		Assertions.assertThat(busy.getAttribute("canGoForward")).isEqualTo(false);
	}

	@Test
	void ignoresAStoredOptionThatIsNoLongerValid() {
		Model model = new ExtendedModelMap();

		when(preferences.find("jorge", ConversionConstants.PAGE_KEY))
				.thenReturn(Map.of(ConversionConstants.QUALITY_KEY, "ULTRA"));

		controller.conversion(null, null, authentication, model);

		Assertions.assertThat(model.getAttribute("quality")).isEqualTo(ConversionQuality.BALANCED.name());
	}

	@Test
	void remembersAValidPageSizeAndClampsAnythingElse() {
		Model model = new ExtendedModelMap();

		controller.conversion(null, 100, authentication, model);

		verify(preferences).save("jorge", ConversionConstants.PAGE_KEY, SharedConstants.PAGE_SIZE_KEY, "100");

		Assertions.assertThat(model.getAttribute(SharedConstants.PAGE_SIZE_KEY)).isEqualTo(100);

		Model other = new ExtendedModelMap();

		controller.conversion(-3, 999, authentication, other);

		Assertions.assertThat(other.getAttribute(SharedConstants.PAGE_SIZE_KEY)).isEqualTo(25);
		Assertions.assertThat(other.getAttribute("pageNumber")).isEqualTo(0);
	}

	/**
	 * The page is also the selection unit here - the user picks a whole page and
	 * converts it - so the larger sizes have to be offered and accepted, not
	 * clamped back to the default like an arbitrary number.
	 */
	@Test
	void offersAndAcceptsTheLargeSelectionPageSizes() {
		Model model = new ExtendedModelMap();

		controller.conversion(null, 300, authentication, model);

		Assertions.assertThat(model.getAttribute("pageSizes")).asInstanceOf(InstanceOfAssertFactories.LIST)
				.contains(150, 200, 250, 300);
		Assertions.assertThat(model.getAttribute(SharedConstants.PAGE_SIZE_KEY)).isEqualTo(300);
	}

	@Test
	void asksForTheRequestedPage() {
		controller.conversion(2, 50, authentication, new ExtendedModelMap());

		ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);

		verify(conversionCandidateService).candidates(pageable.capture());

		Assertions.assertThat(pageable.getValue().getPageNumber()).isEqualTo(2);
		Assertions.assertThat(pageable.getValue().getPageSize()).isEqualTo(50);
	}

	@Test
	void queuesTheBatchAndRemembersTheChosenOptions() {
		List<UUID> ids = List.of(UUID.randomUUID());

		controller.convert(new ConversionRequest(ids, ConversionQuality.HIGH_QUALITY, AudioHandling.AAC,
				OriginalDisposition.QUARANTINE, "_X265", NameAffixPosition.PREFIX), authentication);

		verify(launcher).launch(ids, new ConversionOptions(ConversionQuality.HIGH_QUALITY, AudioHandling.AAC,
				OriginalDisposition.QUARANTINE, "_X265", NameAffixPosition.PREFIX));

		verify(preferences).save("jorge", ConversionConstants.PAGE_KEY, ConversionConstants.QUALITY_KEY,
				ConversionQuality.HIGH_QUALITY.name());
		verify(preferences).save("jorge", ConversionConstants.PAGE_KEY, ConversionConstants.AUDIO_KEY,
				AudioHandling.AAC.name());
		verify(preferences).save("jorge", ConversionConstants.PAGE_KEY, ConversionConstants.DISPOSITION_KEY,
				OriginalDisposition.QUARANTINE.name());
	}

	@Test
	void fallsBackToTheRecommendedOptionsWhenTheRequestOmitsThem() {
		controller.convert(new ConversionRequest(List.of(UUID.randomUUID()), null, null, null, null, null),
				authentication);

		verify(launcher).launch(any(), eq(ConversionOptions.defaults()));
	}

	/**
	 * Whether a second batch may run at once stopped being this screen's question:
	 * the worker answers it, by running one conversion at a time whatever is asked.
	 * What is refused here is only a request naming no files at all.
	 */
	@Test
	void queuesNothingForARequestThatNamesNoFiles() {
		controller.convert(new ConversionRequest(List.of(), null, null, null, null, null), authentication);

		verify(launcher, never()).launch(any(), any());
	}

	@Test
	void treatsAnEmptyRequestAsNothingToConvert() {
		controller.convert(new ConversionRequest(null, null, null, null, null, null), authentication);

		verify(launcher, never()).launch(any(), any());
	}

	@Test
	void storesTheOptionsAsSoonAsTheyChangeWithoutWaitingForAConversion() {
		ConversionOptions stored = controller.rememberOptions(new ConversionOptions(ConversionQuality.HIGH_QUALITY,
				AudioHandling.COPY, OriginalDisposition.QUARANTINE, "_X265", NameAffixPosition.SUFFIX), authentication);

		Assertions.assertThat(stored).isEqualTo(new ConversionOptions(ConversionQuality.HIGH_QUALITY,
				AudioHandling.COPY, OriginalDisposition.QUARANTINE, "_X265", NameAffixPosition.SUFFIX));

		verify(preferences).save("jorge", ConversionConstants.PAGE_KEY, ConversionConstants.QUALITY_KEY,
				ConversionQuality.HIGH_QUALITY.name());
		verify(preferences).save("jorge", ConversionConstants.PAGE_KEY, ConversionConstants.AUDIO_KEY,
				AudioHandling.COPY.name());
		verify(preferences).save("jorge", ConversionConstants.PAGE_KEY, ConversionConstants.DISPOSITION_KEY,
				OriginalDisposition.QUARANTINE.name());

		verify(launcher, never()).launch(any(), any());
	}

	@Test
	void storesTheRecommendedOptionsWhenTheRequestCarriesNone() {
		Assertions.assertThat(controller.rememberOptions(null, authentication)).isEqualTo(ConversionOptions.defaults());

		verify(preferences).save("jorge", ConversionConstants.PAGE_KEY, ConversionConstants.QUALITY_KEY,
				ConversionOptions.defaults().quality().name());
	}

	/**
	 * The snapshot is whatever the persisted progress says; this endpoint only
	 * hands it over, because the batch it describes is happening somewhere else.
	 */
	@Test
	void answersWithTheProgressThatWasPersisted() {
		ConversionProgress snapshot = new ConversionProgress(true, 1, 3, 45, 20, EtaEstimate.of(320), "clip.mp4", null);

		when(conversionProgressService.snapshot()).thenReturn(snapshot);

		Assertions.assertThat(controller.progress()).isSameAs(snapshot);
	}

	/**
	 * The cancel reaches the row, which is the only thing the process doing the
	 * encoding shares with this one.
	 */
	@Test
	void asksTheRunningBatchToStopByItsExecution() {
		Execution running = Execution.builder().id(7L).build();

		when(conversionProgressService.active()).thenReturn(Optional.of(running));

		controller.cancel();

		verify(executionCancellationService).requestCancellation(7L);
	}

	@Test
	void asksNothingToStopWhenNoBatchIsRunning() {
		when(conversionProgressService.active()).thenReturn(Optional.empty());

		controller.cancel();

		verify(executionCancellationService, never()).requestCancellation(any());
	}

	@Test
	void remembersAClearedAffixAsAnExplicitChoice() {
		controller.rememberOptions(new ConversionOptions(ConversionQuality.BALANCED, AudioHandling.AUTO,
				OriginalDisposition.KEEP, "", NameAffixPosition.SUFFIX), authentication);

		// Preferences never store a blank value, so "no affix" is stored as the marker
		// the affix itself can never contain.
		verify(preferences).save("jorge", ConversionConstants.PAGE_KEY, ConversionConstants.AFFIX_KEY,
				ConversionConstants.EMPTY_AFFIX_MARKER);
	}

	@Test
	void reopensTheScreenWithAnAffixThatWasClearedOnPurpose() {
		Model model = new ExtendedModelMap();

		when(preferences.find("jorge", ConversionConstants.PAGE_KEY))
				.thenReturn(Map.of(ConversionConstants.AFFIX_KEY, ConversionConstants.EMPTY_AFFIX_MARKER));

		controller.conversion(null, null, authentication, model);

		Assertions.assertThat(model.getAttribute("nameAffix")).isEqualTo("");
	}

	@Test
	void reopensTheScreenWithTheStoredAffix() {
		Model model = new ExtendedModelMap();

		when(preferences.find("jorge", ConversionConstants.PAGE_KEY)).thenReturn(
				Map.of(ConversionConstants.AFFIX_KEY, "_X265", ConversionConstants.AFFIX_POSITION_KEY, "PREFIX"));

		controller.conversion(null, null, authentication, model);

		Assertions.assertThat(model.getAttribute("nameAffix")).isEqualTo("_X265");
		Assertions.assertThat(model.getAttribute("affixPosition")).isEqualTo(NameAffixPosition.PREFIX.name());
	}

	@Test
	void offersTheDefaultAffixOnAFirstVisit() {
		Model model = new ExtendedModelMap();

		controller.conversion(null, null, authentication, model);

		Assertions.assertThat(model.getAttribute("nameAffix")).isEqualTo(ConversionConstants.DEFAULT_NAME_AFFIX);
		Assertions.assertThat(model.getAttribute("affixPosition")).isEqualTo(NameAffixPosition.SUFFIX.name());
	}

	@Test
	void rendersTheCandidatesItWasGiven() {
		Model model = new ExtendedModelMap();

		ConversionCandidateView candidate = new ConversionCandidateView(UUID.randomUUID(), "clip.mp4", "D:\\library",
				"D:\\library\\clip.mp4", 10L, "10 B", "H264", "MP4", "1:00", "1920 × 1080", false, true, false, false,
				false, "/api/media/x/content", "bi-film", "filetype.video");

		when(conversionCandidateService.candidates(any())).thenReturn(new PageImpl<>(List.of(candidate)));

		controller.conversion(null, null, authentication, model);

		Assertions.assertThat(model.getAttribute("candidates")).isEqualTo(List.of(candidate));
		Assertions.assertThat(model.getAttribute("totalElements")).isEqualTo(1L);
	}

	/**
	 * The hardware balanced profile matches the software one in size and perceived
	 * quality and finishes in a fraction of the time, so it is the recommendation
	 * wherever the machine can run it - and only there.
	 */
	@Test
	void recommendsTheHardwareProfileOnlyWhenTheMachineHasAnEncoder() {
		when(hardwareEncoderProbe.isAvailable()).thenReturn(true);

		Model withCard = new ExtendedModelMap();

		controller.conversion(null, null, authentication, withCard);

		Assertions.assertThat(withCard.getAttribute("recommendedQuality")).isEqualTo("FAST_BALANCED");
		Assertions.assertThat(withCard.getAttribute("quality")).isEqualTo("FAST_BALANCED");

		when(hardwareEncoderProbe.isAvailable()).thenReturn(false);

		Model withoutCard = new ExtendedModelMap();

		controller.conversion(null, null, authentication, withoutCard);

		Assertions.assertThat(withoutCard.getAttribute("recommendedQuality")).isEqualTo("BALANCED");
		Assertions.assertThat(withoutCard.getAttribute("quality")).isEqualTo("BALANCED");
	}

	/**
	 * A preference outlives the machine it was chosen on: opening the screen where
	 * there is no card must select the software profile of the same level, not
	 * leave the form with nothing marked.
	 */
	@Test
	void downgradesAStoredHardwareChoiceWhereThereIsNoEncoder() {
		when(hardwareEncoderProbe.isAvailable()).thenReturn(false);
		when(preferences.find("jorge", ConversionConstants.PAGE_KEY))
				.thenReturn(Map.of(ConversionConstants.QUALITY_KEY, "FAST_HIGH_QUALITY"));

		Model model = new ExtendedModelMap();

		controller.conversion(null, null, authentication, model);

		Assertions.assertThat(model.getAttribute("quality")).isEqualTo("HIGH_QUALITY");
	}
}