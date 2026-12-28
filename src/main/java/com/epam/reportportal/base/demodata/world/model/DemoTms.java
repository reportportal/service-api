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

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * {@code packs/<pack>/tms.json}: the test library, milestones, plans and runs.
 *
 * @param attributes attribute dictionary
 * @param folders    folders
 * @param cases      test cases
 * @param milestones milestones
 * @param plans      test plans
 * @param runs       runs (manual or synchronized launches) with their results
 */
public record DemoTms(List<DemoAttribute> attributes, List<Folder> folders, List<Case> cases,
                      List<Milestone> milestones, List<Plan> plans, List<Run> runs) {

  /**
   * A folder.
   *
   * @param ref         {@code folder:<name>}
   * @param name        name
   * @param description description with the folder marker prefix
   */
  public record Folder(String ref, String name, String description) {

  }

  /**
   * A test case.
   *
   * @param ref             {@code case:<key>}
   * @param externalId      external id with the case marker prefix ({@code demo:<key>})
   * @param name            name
   * @param folder          folder ref
   * @param priority        upper-case priority
   * @param description     description
   * @param kind            {@code automated} or {@code manual}
   * @param attributes      attributes
   * @param codeRef         code reference of an automated case, or {@code null}
   * @param preconditions   preconditions
   * @param estimateMinutes estimated duration in minutes
   * @param steps           steps
   */
  public record Case(String ref, String externalId, String name, String folder, String priority, String description,
                     String kind, List<DemoAttribute> attributes, String codeRef, String preconditions,
                     Integer estimateMinutes, List<Step> steps) {

  }

  /**
   * A step of a test case.
   *
   * @param instructions   instructions
   * @param expectedResult expected result
   */
  public record Step(String instructions, String expectedResult) {

  }

  /**
   * A milestone.
   *
   * @param ref            {@code milestone:<name>}
   * @param name           name
   * @param type           {@code RELEASE} or {@code SPRINT}
   * @param status         status
   * @param startDayOffset start day, days from day zero
   * @param endDayOffset   end day, days from day zero
   * @param autoStatus     whether the automatic status is on
   */
  public record Milestone(String ref, String name, String type, String status, int startDayOffset,
                          int endDayOffset, boolean autoStatus) {

  }

  /**
   * A test plan.
   *
   * @param ref         {@code plan:<name>}
   * @param name        name
   * @param description description with the plan marker prefix
   * @param milestone   milestone ref
   * @param attributes  attributes
   * @param cases       case refs
   */
  public record Plan(String ref, String name, String description, String milestone,
                     List<DemoAttribute> attributes, List<String> cases) {

  }

  /**
   * A run of a plan. Its start comes in one of two forms: a run on a night has {@code startOffsetMs}; a run pinned to
   * a calendar day has {@code startOffsetMs = null} and {@code startDayOffset} + {@code startHoursUtc} (start = day
   * zero + days + hours). See {@link com.epam.reportportal.base.demodata.world.DemoClock#runStart(Run)}.
   *
   * @param ref            {@code run:<name>}
   * @param name           name
   * @param plan           plan ref
   * @param kind           {@code manual} or {@code sync}
   * @param build          build
   * @param startOffsetMs  start time, milliseconds from T0, for a run on a night; otherwise {@code null}
   * @param startDayOffset start day, days from day zero, for a run pinned to a day; otherwise {@code null}
   * @param startHoursUtc  hours after 00:00 UTC of that day (may be fractional), for a pinned run; otherwise
   *                       {@code null}
   * @param attributes     attributes
   * @param cases          case refs in the run
   * @param results        results; cases without a result stay to run
   * @param description    description of the run's launch, or {@code null} in exports that do not carry it yet
   */
  public record Run(String ref, String name, String plan, String kind, String build, Long startOffsetMs,
                    Integer startDayOffset, Double startHoursUtc, List<DemoAttribute> attributes,
                    List<String> cases, List<Result> results, String description) {

    /**
     * @return {@code true} when exactly one start form is set: {@code startOffsetMs} alone, or
     *     {@code startDayOffset} and {@code startHoursUtc} together
     */
    public boolean hasOneStartForm() {
      boolean night = startOffsetMs != null;
      boolean day = startDayOffset != null && startHoursUtc != null;
      boolean partialDay = (startDayOffset != null) != (startHoursUtc != null);
      return !partialDay && night != day;
    }
  }

  /**
   * The result of one case in a run.
   *
   * @param testCase   case ref
   * @param status     upper-case status
   * @param comment    comment
   * @param ticket     ticket key, or {@code null}
   * @param screenshot path of the screenshot under {@code attachments/}, or {@code null}
   */
  public record Result(@JsonProperty("case") String testCase, String status, String comment, String ticket,
                       String screenshot) {

  }
}
