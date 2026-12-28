package com.epam.reportportal.base.core.tms.service;

import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.BAD_REQUEST_ERROR;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.LAUNCH_NOT_FOUND;

import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionRQ;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.TestItemRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * The times of a test case execution result that come with its status: a result from the past,
 * for example one imported from another test management system. Without times in the request
 * nothing here runs, and an execution takes the time of the request as before.
 *
 * <p>The rules: the times need a status; no time is in the future; the end needs a final
 * status; the start is not before the start of the launch; the end is not before the start of
 * the execution.
 */
@Service
public class TmsExecutionTimeService {

  /**
   * How far ahead of the server clock a time may be, so that a client whose clock is a little
   * ahead can still send "now".
   */
  static final Duration ALLOWED_CLOCK_SKEW = Duration.ofMinutes(1);

  private static final Set<StatusEnum> ACTIVE_STATUSES =
      EnumSet.of(StatusEnum.IN_PROGRESS, StatusEnum.TO_RUN);

  private final LaunchRepository launchRepository;
  private final TestItemRepository testItemRepository;
  private final Clock clock;

  @Autowired
  public TmsExecutionTimeService(LaunchRepository launchRepository,
      TestItemRepository testItemRepository) {
    this(launchRepository, testItemRepository, Clock.systemUTC());
  }

  TmsExecutionTimeService(LaunchRepository launchRepository,
      TestItemRepository testItemRepository, Clock clock) {
    this.launchRepository = launchRepository;
    this.testItemRepository = testItemRepository;
    this.clock = clock;
  }

  /**
   * Checks the times of a request against the execution and its launch.
   *
   * @param request  the request with the new status and, maybe, its times
   * @param testItem the current test item of the execution
   * @param launchId the launch of the execution
   * @return the launch, when the request has times; empty when it has none
   * @throws ReportPortalException with {@code BAD_REQUEST_ERROR} when a time breaks a rule
   */
  public Optional<Launch> validate(TmsTestCaseExecutionRQ request, TestItem testItem,
      Long launchId) {
    var startTime = request.getStartTime();
    var endTime = request.getEndTime();
    if (startTime == null && endTime == null) {
      return Optional.empty();
    }
    if (request.getStatus() == null) {
      throw badRequest("startTime and endTime can be sent only together with a status");
    }
    if (testItem == null) {
      throw badRequest("startTime and endTime need a test item of the execution");
    }
    var now = clock.instant();
    var latest = now.plus(ALLOWED_CLOCK_SKEW);
    checkNotInFuture("startTime", startTime, latest);
    checkNotInFuture("endTime", endTime, latest);

    var targetStatus = StatusEnum.valueOf(request.getStatus().toUpperCase());
    if (endTime != null && ACTIVE_STATUSES.contains(targetStatus)) {
      throw badRequest("endTime can be sent only with a final status, not with %s"
          .formatted(targetStatus));
    }

    var launch = launchRepository.findById(launchId)
        .orElseThrow(() -> new ReportPortalException(LAUNCH_NOT_FOUND, launchId));
    var launchStart = launch.getStartTime();
    if (startTime != null && launchStart != null && startTime.isBefore(launchStart)) {
      throw badRequest("startTime %s is before the start of the launch %s"
          .formatted(startTime, launchStart));
    }
    if (endTime != null) {
      if (launchStart != null && endTime.isBefore(launchStart)) {
        throw badRequest("endTime %s is before the start of the launch %s"
            .formatted(endTime, launchStart));
      }
      // a final status keeps the start of the item when the request sends no startTime
      var executionStart = startTime != null ? startTime
          : testItem != null ? testItem.getStartTime() : null;
      if (executionStart != null && endTime.isBefore(executionStart)) {
        throw badRequest(startTime != null
            ? "endTime %s is before startTime %s".formatted(endTime, startTime)
            : "endTime %s is before the start of the execution %s; send startTime as well"
                .formatted(endTime, executionStart));
      }
    }
    if (startTime != null && ACTIVE_STATUSES.contains(targetStatus)) {
      // a re-run of a finished execution starts a new attempt: not before the previous one ended
      var previousEnd = endOfFinishedItem(testItem);
      if (previousEnd.isPresent() && startTime.isBefore(previousEnd.get())) {
        throw badRequest("startTime %s is before the end of the previous attempt %s"
            .formatted(startTime, previousEnd.get()));
      }
    }
    if (startTime != null && endTime == null && !ACTIVE_STATUSES.contains(targetStatus)) {
      // the end stays: the one of a finished item, or the time of the request when it finishes now
      var executionEnd = endOfFinishedItem(testItem).orElse(now);
      if (startTime.isAfter(executionEnd)) {
        throw badRequest("startTime %s is after the end of the execution %s; send endTime as well"
            .formatted(startTime, executionEnd));
      }
    }
    return Optional.of(launch);
  }

  /**
   * Sets the start of a test item, and moves the start of its parents back when the item now
   * starts before them, so that a folder never starts after its cases.
   */
  public void applyStartTime(TestItem testItem, Instant startTime) {
    testItem.setStartTime(startTime);
    var parentId = testItem.getParentId();
    while (parentId != null) {
      var parent = testItemRepository.findById(parentId).orElse(null);
      if (parent == null || parent.getStartTime() == null
          || !parent.getStartTime().isAfter(startTime)) {
        return;
      }
      parent.setStartTime(startTime);
      var parentEnd = parent.getItemResults() != null ? parent.getItemResults().getEndTime() : null;
      if (parentEnd != null) {
        // a finished folder that starts earlier lasts longer
        applyEndTime(parent, parentEnd);
      }
      testItemRepository.save(parent);
      parentId = parent.getParentId();
    }
  }

  /**
   * Sets the end of a finished test item and its duration, for a result that is already final.
   */
  public void applyEndTime(TestItem testItem, Instant endTime) {
    var results = testItem.getItemResults();
    results.setEndTime(endTime);
    if (testItem.getStartTime() != null) {
      results.setDuration(ChronoUnit.MILLIS.between(testItem.getStartTime(), endTime) / 1000d);
    }
  }

  /**
   * The end of a result finished without endTime: the time of the request, but not before the
   * start of the item, which may be up to {@link #ALLOWED_CLOCK_SKEW} ahead of the server clock.
   */
  public Instant endOfUntimedFinish(TestItem testItem) {
    var now = clock.instant();
    var start = testItem.getStartTime();
    return start != null && start.isAfter(now) ? start : now;
  }

  /**
   * Moves the end of a finished launch to the end of the execution, when the execution ends later.
   * A launch that is not finished keeps no end.
   */
  public void extendLaunchEnd(Launch launch, Instant executionEnd) {
    if (executionEnd != null && launch.getEndTime() != null
        && executionEnd.isAfter(launch.getEndTime())) {
      launch.setEndTime(executionEnd);
      launchRepository.save(launch);
    }
  }

  private static Optional<Instant> endOfFinishedItem(TestItem testItem) {
    if (testItem == null || testItem.getItemResults() == null
        || testItem.getItemResults().getStatus() == null
        || ACTIVE_STATUSES.contains(testItem.getItemResults().getStatus())) {
      return Optional.empty();
    }
    return Optional.ofNullable(testItem.getItemResults().getEndTime());
  }

  private static void checkNotInFuture(String field, Instant time, Instant latest) {
    if (time != null && time.isAfter(latest)) {
      throw badRequest("%s %s is in the future".formatted(field, time));
    }
  }

  private static ReportPortalException badRequest(String message) {
    return new ReportPortalException(BAD_REQUEST_ERROR, message);
  }
}
