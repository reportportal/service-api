package com.epam.reportportal.base.core.tms.service;

import com.epam.reportportal.base.core.tms.dto.TmsExecutionResultStepRS;
import com.epam.reportportal.base.core.tms.dto.TmsManualScenarioRS;
import com.epam.reportportal.base.core.tms.dto.TmsStepsManualScenarioRS;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsStepExecution;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Builds the step list for an external system from the scenario snapshot and the step execution records.
 *
 * <p>The step ID in the result is the {@link TmsStepExecution} ID, not a test item ID: a retry re-creates the step test
 * items but keeps the step execution rows.
 */
@Component
@RequiredArgsConstructor
public class TmsExecutionResultStepsResolver {

  private final TmsStepExecutionService tmsStepExecutionService;

  /**
   * @param executionId test case execution ID
   * @param scenario    scenario from the execution snapshot, may be {@code null} or a text scenario
   * @return steps in scenario order; empty if the scenario has no steps
   */
  public List<TmsExecutionResultStepRS> resolve(Long executionId, TmsManualScenarioRS scenario) {
    if (!(scenario instanceof TmsStepsManualScenarioRS stepsScenario)
        || stepsScenario.getSteps() == null) {
      return List.of();
    }
    var executions = new ArrayList<>(
        tmsStepExecutionService.getStepExecutionsByTestCaseExecution(executionId));
    executions.sort(Comparator.comparing(TmsStepExecution::getId));

    var result = new ArrayList<TmsExecutionResultStepRS>();
    var steps = stepsScenario.getSteps();
    for (var i = 0; i < steps.size(); i++) {
      var step = steps.get(i);
      var stepExecutionId = findStepExecutionId(executions, step.getId(), i);
      result.add(new TmsExecutionResultStepRS(stepExecutionId, i + 1, step.getInstructions(),
          step.getExpectedResult()));
    }
    return result;
  }

  /**
   * Matches by the source step ID; falls back to position when the link to the source step is absent.
   */
  private static Long findStepExecutionId(List<TmsStepExecution> executions, Long sourceStepId,
      int index) {
    if (sourceStepId != null) {
      for (var execution : executions) {
        if (sourceStepId.equals(execution.getTmsStepId())) {
          return execution.getId();
        }
      }
    }
    return index < executions.size() && executions.get(index).getTmsStepId() == null
        ? executions.get(index).getId() : null;
  }
}
