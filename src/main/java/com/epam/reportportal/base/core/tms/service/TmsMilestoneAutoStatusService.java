package com.epam.reportportal.base.core.tms.service;

import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsMilestone;
import java.time.Instant;

/**
 * Automatic milestone status (Scheduled, Testing, Completed) driven by the three options stored on
 * the milestone: start on the start date, start with the first execution, complete after the
 * deadline. The rules only move a milestone forward; a milestone without options is never changed.
 *
 * <p>A manual status change always wins. Each option acts once, at its event: the start date
 * comes, the first test is executed, the deadline day is over. When the status is changed by hand
 * after an event has happened, the option of that event is turned off, so neither a later save nor
 * the scheduled job applies it again. Turning the option on again applies it at once.
 */
public interface TmsMilestoneAutoStatusService {

  /**
   * Applies the automatic rules to a milestone that is about to be saved (create, edit,
   * duplicate). Changes only the status of the given entity.
   *
   * @param milestone the milestone entity
   * @param now       the current time
   */
  void applyTo(TmsMilestone milestone, Instant now);

  /**
   * Handles a manual status change: turns off the options whose event has already happened, so the
   * automatic rules do not set the status back. Options whose event is still ahead stay on and act
   * at their event. Does not change the status.
   *
   * @param milestone the milestone entity with the status changed by hand
   * @param now       the current time
   */
  void onManualStatusChange(TmsMilestone milestone, Instant now);

  /**
   * Applies the automatic rules to all milestones (scheduled job).
   *
   * @param now the current time
   * @return number of status changes
   */
  int applyToAll(Instant now);

  /**
   * Moves the milestone of the launch's test plan from Scheduled to Testing when it has the "start
   * with the first execution" option. Called when a test execution of the launch gets an executed
   * status: any status except {@code TO_RUN} and {@code IN_PROGRESS}.
   *
   * @param launchId the launch ID
   */
  void onTestExecuted(Long launchId);
}
