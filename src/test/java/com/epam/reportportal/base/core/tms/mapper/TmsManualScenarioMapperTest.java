package com.epam.reportportal.base.core.tms.mapper;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.epam.reportportal.base.core.tms.dto.TmsManualScenarioRQ;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsManualScenario;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.openapitools.jackson.nullable.JsonNullableJackson3Module;
import tools.jackson.databind.json.JsonMapper;

class TmsManualScenarioMapperTest {

  private final JsonMapper jsonMapper = JsonMapper.builder()
      .addModule(new JsonNullableJackson3Module())
      .build();
  private final TmsManualScenarioMapper mapper = new TmsManualScenarioMapperImpl();

  @ParameterizedTest
  @CsvSource(delimiter = '|', textBlock = """
      {"manualScenarioType":"TEXT"}                                 | 30
      {"manualScenarioType":"TEXT","executionEstimationTime":null}   |
      {"manualScenarioType":"TEXT","executionEstimationTime":45}     | 45
      {"manualScenarioType":"STEPS"}                                | 30
      {"manualScenarioType":"STEPS","executionEstimationTime":null}  |
      {"manualScenarioType":"STEPS","executionEstimationTime":45}    | 45
      """)
  void patchExecutionEstimationTime(String json, Integer expectedTime) {
    var request = jsonMapper.readValue(json, TmsManualScenarioRQ.class);
    var scenario = TmsManualScenario.builder().executionEstimationTime(30).build();

    mapper.patch(scenario, request);

    assertEquals(expectedTime, scenario.getExecutionEstimationTime());
    assertEquals(request.getManualScenarioType().name(), scenario.getType().name());
  }
}
