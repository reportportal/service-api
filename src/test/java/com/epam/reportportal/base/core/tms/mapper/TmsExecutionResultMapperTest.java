package com.epam.reportportal.base.core.tms.mapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.epam.reportportal.base.core.tms.dto.TmsManualScenarioPreconditionsRS;
import com.epam.reportportal.base.core.tms.dto.TmsRequirementRS;
import com.epam.reportportal.base.core.tms.dto.TmsStepsManualScenarioRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionCommentRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionRS;
import com.epam.reportportal.base.core.tms.dto.TmsTextManualScenarioRS;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

class TmsExecutionResultMapperTest {

  private final TmsExecutionResultMapper mapper = Mappers.getMapper(TmsExecutionResultMapper.class);

  @Test
  void toExecutionResult_ShouldCopyTheTestCaseAndTheCurrentResult() {
    var preconditions = new TmsManualScenarioPreconditionsRS();
    preconditions.setValue("logged out");
    var requirement = new TmsRequirementRS();
    requirement.setValue("REQ-1");
    var scenario = TmsStepsManualScenarioRS.builder().preconditions(preconditions)
        .requirements(List.of(requirement)).build();
    var comment = new TmsTestCaseExecutionCommentRS();
    comment.setComment("done");
    var execution = new TmsTestCaseExecutionRS();
    execution.setId(10L);
    execution.setTestCaseId(4L);
    execution.setTestCaseName("Login");
    execution.setDisplayId("TC-4");
    execution.setTestCaseDescription("Checks the login");
    execution.setExecutionStatus("PASSED");
    execution.setFinishedAt(1_767_225_600_000L);
    execution.setTestItemId(4711L);
    execution.setExecutionComment(comment);
    execution.setManualScenario(scenario);

    var result = mapper.toExecutionResult(execution);

    assertEquals(10L, result.getExecutionId());
    assertEquals(4L, result.getTestCaseId());
    assertEquals("Login", result.getTestCaseName());
    assertEquals("TC-4", result.getDisplayId());
    assertEquals("Checks the login", result.getDescription());
    assertEquals("PASSED", result.getExecutionStatus());
    assertEquals(1_767_225_600_000L, result.getFinishedAt());
    assertSame(preconditions, result.getPreconditions());
    assertEquals(List.of(requirement), result.getRequirements());
    assertSame(comment, result.getExecutionComment());
    assertNull(result.getInstructions(), "a scenario with steps has no text instructions");
    assertNull(result.getSteps(), "steps are added by the service");
  }

  @Test
  void toExecutionResult_ShouldExposeTheInstructionsOfATextScenario() {
    var scenario = TmsTextManualScenarioRS.builder().instructions("Open the app and log in")
        .expectedResult("Home screen is shown").build();
    var execution = new TmsTestCaseExecutionRS();
    execution.setManualScenario(scenario);

    var result = mapper.toExecutionResult(execution);

    assertEquals("Open the app and log in", result.getInstructions());
    assertEquals("Home screen is shown", result.getExpectedResult());
  }

  @Test
  void toExecutionResult_ShouldCopeWithAnExecutionWithoutScenario() {
    var result = mapper.toExecutionResult(new TmsTestCaseExecutionRS());

    assertNull(result.getPreconditions());
    assertNull(result.getRequirements());
    assertNull(result.getInstructions());
  }
}
