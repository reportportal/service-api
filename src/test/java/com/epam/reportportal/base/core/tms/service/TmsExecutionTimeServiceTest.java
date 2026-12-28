package com.epam.reportportal.base.core.tms.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionRQ;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.TestItemRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItemResults;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TmsExecutionTimeServiceTest {

  private static final Instant NOW = Instant.parse("2026-12-25T12:00:00Z");
  private static final Instant LAUNCH_START = Instant.parse("2026-11-01T10:00:00Z");
  private static final Instant ITEM_START = Instant.parse("2026-11-01T10:05:00Z");
  private static final Long LAUNCH_ID = 7L;

  private final LaunchRepository launchRepository = mock(LaunchRepository.class);
  private final TestItemRepository testItemRepository = mock(TestItemRepository.class);
  private final TmsExecutionTimeService sut = new TmsExecutionTimeService(launchRepository,
      testItemRepository, Clock.fixed(NOW, ZoneOffset.UTC));

  private Launch launch;
  private TestItem item;

  @BeforeEach
  void setUp() {
    launch = new Launch();
    launch.setId(LAUNCH_ID);
    launch.setStartTime(LAUNCH_START);
    item = itemWith(StatusEnum.IN_PROGRESS, ITEM_START, null);
  }

  @Test
  void requestWithoutTimesIsNotChecked() {
    var result = sut.validate(request("PASSED", null, null), item, LAUNCH_ID);

    assertThat(result).isEmpty();
    verifyNoInteractions(launchRepository);
  }

  @Test
  void pastTimesInsideTheLaunchAreAccepted() {
    when(launchRepository.findById(LAUNCH_ID)).thenReturn(Optional.of(launch));

    var result = sut.validate(
        request("passed", "2026-11-01T10:01:00Z", "2026-11-01T10:09:00Z"), item, LAUNCH_ID);

    assertThat(result).contains(launch);
  }

  @Test
  void timeWithinTheClockSkewIsAccepted() {
    when(launchRepository.findById(LAUNCH_ID)).thenReturn(Optional.of(launch));
    var almostNow = NOW.plus(TmsExecutionTimeService.ALLOWED_CLOCK_SKEW);

    assertThat(sut.validate(request("PASSED", null, almostNow.toString()), item, LAUNCH_ID))
        .isPresent();
  }

  @Test
  void timeAfterTheClockSkewIsInTheFuture() {
    var later = NOW.plus(TmsExecutionTimeService.ALLOWED_CLOCK_SKEW).plusMillis(1);

    assertRejected(request("PASSED", null, later.toString()), "is in the future");
  }

  @Test
  void timesNeedAStatus() {
    assertRejected(request(null, "2026-11-01T10:01:00Z", null),
        "can be sent only together with a status");
  }

  @Test
  void endNeedsAFinalStatus() {
    assertRejected(request("TO_RUN", null, "2026-11-01T10:09:00Z"),
        "endTime can be sent only with a final status, not with TO_RUN");
  }

  @Test
  void startBeforeTheLaunchIsRejected() {
    when(launchRepository.findById(LAUNCH_ID)).thenReturn(Optional.of(launch));

    assertRejected(request("IN_PROGRESS", "2026-11-01T09:59:59Z", null),
        "is before the start of the launch");
  }

  @Test
  void endBeforeTheLaunchIsRejected() {
    when(launchRepository.findById(LAUNCH_ID)).thenReturn(Optional.of(launch));
    item.setStartTime(Instant.parse("2026-10-01T00:00:00Z"));

    assertRejected(request("PASSED", null, "2026-10-31T00:00:00Z"),
        "endTime 2026-10-31T00:00:00Z is before the start of the launch");
  }

  @Test
  void endBeforeTheItemStartAsksForTheStart() {
    when(launchRepository.findById(LAUNCH_ID)).thenReturn(Optional.of(launch));

    assertRejected(request("PASSED", null, "2026-11-01T10:04:00Z"),
        "before the start of the execution 2026-11-01T10:05:00Z; send startTime as well");
  }

  @Test
  void startAfterTheKeptEndAsksForTheEnd() {
    when(launchRepository.findById(LAUNCH_ID)).thenReturn(Optional.of(launch));
    item = itemWith(StatusEnum.PASSED, ITEM_START, Instant.parse("2026-11-01T10:10:00Z"));

    assertRejected(request("FAILED", "2026-11-01T10:11:00Z", null),
        "is after the end of the execution 2026-11-01T10:10:00Z; send endTime as well");
  }

  @Test
  void reRunMayStartAfterTheEndOfTheFinishedAttempt() {
    when(launchRepository.findById(LAUNCH_ID)).thenReturn(Optional.of(launch));
    item = itemWith(StatusEnum.PASSED, ITEM_START, Instant.parse("2026-11-01T10:10:00Z"));

    assertThat(sut.validate(request("TO_RUN", "2026-11-01T11:00:00Z", null), item, LAUNCH_ID))
        .isPresent();
  }

  @Test
  void reRunBeforeTheEndOfTheFinishedAttemptIsRejected() {
    when(launchRepository.findById(LAUNCH_ID)).thenReturn(Optional.of(launch));
    item = itemWith(StatusEnum.FAILED, ITEM_START, Instant.parse("2026-11-01T10:10:00Z"));

    assertRejected(request("IN_PROGRESS", "2026-11-01T10:09:00Z", null),
        "is before the end of the previous attempt 2026-11-01T10:10:00Z");
  }

  @Test
  void missingLaunchIsNotFound() {
    when(launchRepository.findById(LAUNCH_ID)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> sut.validate(request("PASSED", "2026-11-01T10:01:00Z", null), item,
        LAUNCH_ID)).isInstanceOf(ReportPortalException.class).hasMessageContaining("Launch");
  }

  @Test
  void earlierStartMovesTheParentsBack() {
    var start = Instant.parse("2026-11-01T10:01:00Z");
    var folder = itemWith(StatusEnum.IN_PROGRESS, ITEM_START, null);
    folder.setItemId(1L);
    folder.setParentId(2L);
    var rootFolder = itemWith(StatusEnum.IN_PROGRESS, Instant.parse("2026-11-01T10:00:00Z"), null);
    rootFolder.setItemId(2L);
    item.setParentId(1L);
    when(testItemRepository.findById(1L)).thenReturn(Optional.of(folder));
    when(testItemRepository.findById(2L)).thenReturn(Optional.of(rootFolder));

    sut.applyStartTime(item, start);

    assertThat(item.getStartTime()).isEqualTo(start);
    assertThat(folder.getStartTime()).isEqualTo(start);
    verify(testItemRepository).save(folder);
    // the root folder starts before the case: it stays, and the walk stops there
    assertThat(rootFolder.getStartTime()).isEqualTo(Instant.parse("2026-11-01T10:00:00Z"));
    verify(testItemRepository, never()).save(rootFolder);
  }

  @Test
  void timesWithoutATestItemAreRejected() {
    assertThatThrownBy(() -> sut.validate(request("PASSED", "2026-11-01T10:01:00Z", null), null,
        LAUNCH_ID)).isInstanceOf(ReportPortalException.class)
        .hasMessageContaining("need a test item");
    verifyNoInteractions(launchRepository);
  }

  @Test
  void earlierStartOfAFinishedFolderChangesItsDuration() {
    var start = Instant.parse("2026-11-01T10:01:00Z");
    var folder = itemWith(StatusEnum.PASSED, ITEM_START, Instant.parse("2026-11-01T10:20:00Z"));
    folder.getItemResults().setDuration(900d);
    folder.setItemId(1L);
    item.setParentId(1L);
    when(testItemRepository.findById(1L)).thenReturn(Optional.of(folder));

    sut.applyStartTime(item, start);

    assertThat(folder.getStartTime()).isEqualTo(start);
    assertThat(folder.getItemResults().getDuration()).isEqualTo(1140d);
    verify(testItemRepository).save(folder);
  }

  @Test
  void untimedFinishDoesNotEndBeforeTheStart() {
    assertThat(sut.endOfUntimedFinish(item)).isEqualTo(NOW);

    var aheadStart = NOW.plusSeconds(30);
    item.setStartTime(aheadStart);
    assertThat(sut.endOfUntimedFinish(item)).isEqualTo(aheadStart);
  }

  @Test
  void endSetsTheDuration() {
    sut.applyEndTime(item, Instant.parse("2026-11-01T10:06:30Z"));

    assertThat(item.getItemResults().getEndTime()).isEqualTo(Instant.parse("2026-11-01T10:06:30Z"));
    assertThat(item.getItemResults().getDuration()).isEqualTo(90d);
  }

  @Test
  void laterExecutionEndMovesTheLaunchEnd() {
    launch.setEndTime(Instant.parse("2026-11-01T11:00:00Z"));

    sut.extendLaunchEnd(launch, Instant.parse("2026-11-01T11:30:00Z"));

    assertThat(launch.getEndTime()).isEqualTo(Instant.parse("2026-11-01T11:30:00Z"));
    verify(launchRepository).save(launch);
  }

  @Test
  void launchWithoutEndOrWithALaterEndStays() {
    sut.extendLaunchEnd(launch, Instant.parse("2026-11-01T11:30:00Z"));
    launch.setEndTime(Instant.parse("2026-11-01T12:00:00Z"));
    sut.extendLaunchEnd(launch, Instant.parse("2026-11-01T11:30:00Z"));

    assertThat(launch.getEndTime()).isEqualTo(Instant.parse("2026-11-01T12:00:00Z"));
    verify(launchRepository, never()).save(any());
  }

  private void assertRejected(TmsTestCaseExecutionRQ request, String message) {
    assertThatThrownBy(() -> sut.validate(request, item, LAUNCH_ID))
        .isInstanceOf(ReportPortalException.class)
        .hasMessageContaining(message);
  }

  private static TmsTestCaseExecutionRQ request(String status, String start, String end) {
    return TmsTestCaseExecutionRQ.builder()
        .status(status)
        .startTime(start != null ? Instant.parse(start) : null)
        .endTime(end != null ? Instant.parse(end) : null)
        .build();
  }

  private static TestItem itemWith(StatusEnum status, Instant start, Instant end) {
    var testItem = new TestItem();
    testItem.setStartTime(start);
    var results = new TestItemResults();
    results.setStatus(status);
    results.setEndTime(end);
    testItem.setItemResults(results);
    return testItem;
  }
}
