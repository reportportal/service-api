package com.epam.reportportal.base.core.tms.mapper;

import com.epam.reportportal.base.core.tms.dto.TmsExecutionResultRS;
import com.epam.reportportal.base.core.tms.dto.TmsManualScenarioRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionRS;
import com.epam.reportportal.base.core.tms.dto.TmsTextManualScenarioRS;
import com.epam.reportportal.base.core.tms.mapper.config.CommonMapperConfig;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.Named;

@Mapper(config = CommonMapperConfig.class)
public interface TmsExecutionResultMapper {

  @Mapping(target = "executionId", source = "id")
  @Mapping(target = "description", source = "testCaseDescription")
  @Mapping(target = "preconditions", source = "manualScenario.preconditions")
  @Mapping(target = "requirements", source = "manualScenario.requirements")
  @Mapping(target = "steps", ignore = true)
  @Mapping(target = "instructions", source = "manualScenario", qualifiedByName = "textInstructions")
  @Mapping(target = "expectedResult", source = "manualScenario", qualifiedByName = "textExpectedResult")
  TmsExecutionResultRS toExecutionResult(TmsTestCaseExecutionRS execution);

  @Named("textInstructions")
  default String textInstructions(TmsManualScenarioRS scenario) {
    return scenario instanceof TmsTextManualScenarioRS text ? text.getInstructions() : null;
  }

  @Named("textExpectedResult")
  default String textExpectedResult(TmsManualScenarioRS scenario) {
    return scenario instanceof TmsTextManualScenarioRS text ? text.getExpectedResult() : null;
  }
}
