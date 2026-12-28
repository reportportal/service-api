/*
 * Copyright 2026 EPAM Systems
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.epam.reportportal.base.demodata.world;

import com.epam.reportportal.base.demodata.world.model.DemoCalendar;
import com.epam.reportportal.base.demodata.world.model.DemoTms;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Turns the export's relative times into instants. T0 is the generation moment, truncated to whole seconds like the
 * kit's {@code --t0}; the offsets then give millisecond precision.
 *
 * <ul>
 *   <li>{@code *OffsetMs}: {@code T0 + offset} milliseconds (negative = before T0);</li>
 *   <li>night k (1..nights) starts at {@code T0 - anchorBackSeconds - (nights - k)} days;</li>
 *   <li>day zero is 00:00 UTC of the day on which the last night starts, that is of
 *   {@code T0 - anchorBackSeconds} (the day before T0's when T0 is in the first {@code anchorBackSeconds} of its
 *   day); milestone day offsets count whole days from it;</li>
 *   <li>a TMS run pinned to a calendar day starts at day zero + {@code startDayOffset} days +
 *   {@code startHoursUtc} hours.</li>
 * </ul>
 */
public final class DemoClock {

  private static final double MILLIS_PER_HOUR = 3_600_000d;

  private final Instant t0;
  private final long anchorBackSeconds;
  private final int nights;

  /**
   * @param t0                generation moment; truncated to whole seconds
   * @param anchorBackSeconds how long before T0 the last night starts
   * @param nights            number of nights
   */
  public DemoClock(Instant t0, long anchorBackSeconds, int nights) {
    this.t0 = t0.truncatedTo(ChronoUnit.SECONDS);
    this.anchorBackSeconds = anchorBackSeconds;
    this.nights = nights;
  }

  /**
   * @param t0       generation moment
   * @param calendar the world's calendar, for the night rule
   * @return the clock
   */
  public static DemoClock of(Instant t0, DemoCalendar calendar) {
    return new DemoClock(t0, calendar.nightStart().anchorBackSeconds(), calendar.nightStart().nights());
  }

  /**
   * @return T0, whole seconds
   */
  public Instant t0() {
    return t0;
  }

  /**
   * @param offsetMs milliseconds from T0
   * @return {@code T0 + offsetMs}
   */
  public Instant at(long offsetMs) {
    return t0.plusMillis(offsetMs);
  }

  /**
   * @param night night number, 1..nights
   * @return start of that night's launches
   */
  public Instant nightStart(int night) {
    if (night < 1 || night > nights) {
      throw new IllegalArgumentException("Night " + night + " is outside 1.." + nights);
    }
    return t0.minusSeconds(anchorBackSeconds).minus((long) nights - night, ChronoUnit.DAYS);
  }

  /**
   * @return 00:00 UTC of the day of {@code T0 - anchorBackSeconds}
   */
  public Instant dayZero() {
    return t0.minusSeconds(anchorBackSeconds).truncatedTo(ChronoUnit.DAYS);
  }

  /**
   * @param dayOffset days from day zero, e.g. a milestone's {@code startDayOffset}
   * @return 00:00 UTC of that day
   */
  public Instant day(int dayOffset) {
    return dayZero().plus(dayOffset, ChronoUnit.DAYS);
  }

  /**
   * @param dayOffset days from day zero
   * @param hoursUtc  hours after 00:00 UTC of that day, may be fractional; rounded to the millisecond
   * @return the instant
   */
  public Instant dayAt(int dayOffset, double hoursUtc) {
    return day(dayOffset).plusMillis(Math.round(hoursUtc * MILLIS_PER_HOUR));
  }

  /**
   * Start of a TMS run, in either form of the export.
   *
   * @param run the run
   * @return {@code T0 + startOffsetMs} for a run on a night, {@code dayAt(startDayOffset, startHoursUtc)} for a run
   *     pinned to a day
   * @throws IllegalArgumentException when the run has no start form or both
   */
  public Instant runStart(DemoTms.Run run) {
    if (!run.hasOneStartForm()) {
      throw new IllegalArgumentException("Run " + run.ref() + " needs either startOffsetMs or startDayOffset with "
          + "startHoursUtc");
    }
    return run.startOffsetMs() != null ? at(run.startOffsetMs()) : dayAt(run.startDayOffset(), run.startHoursUtc());
  }
}
