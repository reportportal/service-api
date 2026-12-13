package com.epam.reportportal.base.ws.converter.converters;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.epam.reportportal.base.infrastructure.persistence.entity.enums.IntegrationGroupEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.integration.Integration;
import com.epam.reportportal.base.infrastructure.persistence.entity.integration.IntegrationParams;
import com.epam.reportportal.base.infrastructure.persistence.entity.integration.IntegrationType;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The tokens of the CI trigger integrations must not leave ReportPortal in an integration response.
 * <p>
 * Example: a project Viewer lists {@code GET /v1/integration/my_project/all} and must not see the {@code triggerToken}
 * of the GitLab CI integration of a pipeline.
 */
class IntegrationConverterCiSecretTest {

  @Test
  void toIntegrationResource_ShouldHideTheTokenOfACiTriggerIntegration() {
    var integration = integration(IntegrationGroupEnum.AUTOMATION,
        Map.of("triggerToken", "glptt-secret", "token", "ghp_secret", "url", "https://gitlab.example.com"));

    var params = IntegrationConverter.TO_INTEGRATION_RESOURCE.apply(integration).getIntegrationParams();

    assertFalse(params.containsKey("triggerToken"));
    assertFalse(params.containsKey("token"));
    assertEquals("https://gitlab.example.com", params.get("url"));
  }

  @Test
  void toIntegrationResource_ShouldKeepAParameterNamedTokenOfOtherGroups() {
    var integration = integration(IntegrationGroupEnum.BTS, Map.of("token", "visible", "url", "https://jira.example.com"));

    var params = IntegrationConverter.TO_INTEGRATION_RESOURCE.apply(integration).getIntegrationParams();

    assertTrue(params.containsKey("token"));
  }

  @Test
  void toIntegrationResource_ShouldNotFailOnAParameterWithANullName() {
    var paramsWithNullName = new HashMap<String, Object>();
    paramsWithNullName.put(null, "value");
    paramsWithNullName.put("triggerToken", "glptt-secret");
    var integration = integration(IntegrationGroupEnum.AUTOMATION, paramsWithNullName);

    var params = IntegrationConverter.TO_INTEGRATION_RESOURCE.apply(integration).getIntegrationParams();

    assertFalse(params.containsKey("triggerToken"));
  }

  private static Integration integration(IntegrationGroupEnum group, Map<String, Object> params) {
    var type = new IntegrationType();
    type.setId(1L);
    type.setName("gitlab-ci");
    type.setIntegrationGroup(group);
    var integration = new Integration();
    integration.setId(5L);
    integration.setName("ci");
    integration.setType(type);
    integration.setParams(new IntegrationParams(new HashMap<>(params)));
    return integration;
  }
}
