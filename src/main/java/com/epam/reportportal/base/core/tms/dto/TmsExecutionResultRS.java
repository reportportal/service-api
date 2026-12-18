package com.epam.reportportal.base.core.tms.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Set;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * What an external system sees of a manual test case execution through a signed link: the test case to run and the
 * current result.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class TmsExecutionResultRS {

  private Long executionId;

  private Long testCaseId;

  private String testCaseName;

  private String displayId;

  private String description;

  private TmsManualScenarioPreconditionsRS preconditions;

  private List<TmsRequirementRS> requirements;

  private Set<TmsTestCaseExecutionAttributeRS> attributes;

  private List<TmsExecutionResultStepRS> steps;

  /**
   * What to do, for a test case with a text scenario (it has no steps).
   */
  private String instructions;

  /**
   * What should happen, for a test case with a text scenario.
   */
  private String expectedResult;

  private String executionStatus;

  private Long finishedAt;

  private TmsTestCaseExecutionCommentRS executionComment;
}
