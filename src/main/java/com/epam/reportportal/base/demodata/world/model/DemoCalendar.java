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

package com.epam.reportportal.base.demodata.world.model;

import java.util.List;

/**
 * {@code calendar.json}: the night rule and the milestones.
 *
 * @param nightStart the night rule
 * @param dayZero    note on day zero
 * @param milestones every milestone of the world, with day offsets from day zero
 */
public record DemoCalendar(NightStart nightStart, String dayZero, List<Milestone> milestones) {

  /**
   * Night k (1..nights) starts at {@code T0 - anchorBackSeconds - (nights - k) days}.
   *
   * @param rule              the rule as text
   * @param anchorBackSeconds how long before T0 the last night starts
   * @param nights            number of nights
   */
  public record NightStart(String rule, long anchorBackSeconds, int nights) {

  }

  /**
   * A milestone of the calendar.
   *
   * @param name           milestone name
   * @param type           {@code RELEASE} or {@code SPRINT}
   * @param status         status consistent with the dates at T0
   * @param startDayOffset start day, days from day zero
   * @param endDayOffset   end day, days from day zero
   * @param note           what the milestone stands for
   */
  public record Milestone(String name, String type, String status, int startDayOffset, int endDayOffset,
                          String note) {

  }
}
