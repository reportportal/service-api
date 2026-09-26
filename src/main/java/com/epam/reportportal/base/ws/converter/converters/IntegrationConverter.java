/*
 * Copyright 2025 EPAM Systems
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

package com.epam.reportportal.base.ws.converter.converters;

import static java.util.Optional.ofNullable;

import com.epam.reportportal.api.model.CreateOrgIntegrationRequest;
import com.epam.reportportal.api.model.OrganizationIntegration;
import com.epam.reportportal.api.model.OrganizationIntegrationIntegrationType;
import com.epam.reportportal.api.model.UpdateOrgIntegrationRequest;
import com.epam.reportportal.base.infrastructure.persistence.entity.integration.Integration;
import com.epam.reportportal.base.infrastructure.persistence.entity.integration.IntegrationParams;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.IntegrationGroupEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.integration.IntegrationTypeDetails;
import com.epam.reportportal.base.model.activity.IntegrationActivityResource;
import com.epam.reportportal.base.model.integration.AuthFlowEnum;
import com.epam.reportportal.base.model.integration.IntegrationRQ;
import com.epam.reportportal.base.model.integration.IntegrationResource;
import com.epam.reportportal.base.model.integration.IntegrationTypeResource;
import com.epam.reportportal.extension.SensitiveIntegrationParam;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Maps third-party integration entities to API integration resources.
 *
 * @author Pavel Bortnik
 */
public final class IntegrationConverter {

  private IntegrationConverter() {
    //static only
  }


  public static final Function<Integration, IntegrationActivityResource> TO_ACTIVITY_RESOURCE =
      integration -> {
        IntegrationActivityResource resource = new IntegrationActivityResource();
        resource.setId(integration.getId());
        resource.setName(integration.getName());
        ofNullable(integration.getProject()).ifPresent(p -> {
          resource.setProjectId(p.getId());
          resource.setProjectName(p.getName());
        });
        resource.setTypeName(integration.getType().getName());
        return resource;
      };


  private static final Set<String> SENSITIVE_KEYS_LOWER = SensitiveIntegrationParam.ALL.stream()
      .map(k -> k.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());


  public static final Function<Integration, IntegrationResource> TO_INTEGRATION_RESOURCE =
      integration -> {
        IntegrationResource resource = new IntegrationResource();
        resource.setId(integration.getId());
        resource.setName(integration.getName());
        resource.setCreator(integration.getCreator());
        resource.setCreationDate(integration.getCreationDate());
        resource.setEnabled(integration.isEnabled());
        ofNullable(integration.getProject()).ifPresent(p -> resource.setProjectId(p.getId()));
        ofNullable(integration.getParams()).flatMap(params -> convertToResourceParams(params, integration))
            .ifPresent(resource::setIntegrationParams);
        IntegrationTypeResource type = new IntegrationTypeResource();
        type.setId(integration.getType().getId());
        type.setName(integration.getType().getName());
        type.setEnabled(integration.getType().isEnabled());
        type.setCreationDate(integration.getType().getCreationDate());
        type.setGroupType(integration.getType().getIntegrationGroup().name());
        ofNullable(integration.getType().getDetails())
            .ifPresent(it -> type.setDetails(it.getDetails()));
        ofNullable(integration.getType().getAuthFlow())
            .ifPresent(it -> type.setAuthFlow(AuthFlowEnum.valueOf(it.name())));
        resource.setIntegrationType(type);

        return resource;
      };


  /**
   * Credentials of the CI trigger integrations (GitHub Actions, GitLab CI) that are never returned to a client.
   * <p>
   * Example: {@code triggerToken} of a GitLab CI integration, {@code token} of a GitHub Actions one. They are not in
   * {@link SensitiveIntegrationParam#ALL}, because the name {@code token} is also a plain parameter of other integration
   * groups, so they are hidden by the group instead.
   */
  private static final Set<String> CI_TRIGGER_SECRET_PARAMS = Set.of("token", "triggerToken");

  /**
   * A param map may hold a {@code null} key, and {@link Set#of} throws on {@code contains(null)}, so the name is
   * checked for null first.
   */
  private static boolean isCiTriggerSecret(Integration integration, String paramName) {
    return paramName != null && CI_TRIGGER_SECRET_PARAMS.contains(paramName) && integration.getType() != null
        && integration.getType().getIntegrationGroup() == IntegrationGroupEnum.AUTOMATION;
  }

  private static Optional<Map<String, Object>> convertToResourceParams(IntegrationParams it,
      Integration integration) {
    return ofNullable(it.getParams()).map(IntegrationConverter::maskMap).map(masked -> {
      masked.keySet().removeIf(name -> isCiTriggerSecret(integration, name));
      return masked;
    });
  }

  private static Map<String, Object> maskMap(Map<?, ?> source) {
    Map<String, Object> result = new HashMap<>();
    source.forEach((key, value) -> {
      if (key instanceof String name && SENSITIVE_KEYS_LOWER.contains(name.toLowerCase(Locale.ROOT))) {
        return;
      }
      result.put(key == null ? null : key.toString(), maskValue(value));
    });
    return result;
  }

  private static Object maskValue(Object value) {
    if (value instanceof Map<?, ?> map) {
      return maskMap(map);
    }
    if (value instanceof List<?> list) {
      return list.stream().map(IntegrationConverter::maskValue).collect(Collectors.toList());
    }
    return value;
  }

  public static final Function<Integration, OrganizationIntegration> TO_ORGANIZATION_INTEGRATION =
      integration -> {
        OrganizationIntegration result = new OrganizationIntegration();
        result.setId(integration.getId());
        result.setName(integration.getName());
        result.setCreator(integration.getCreator());
        result.setEnabled(integration.isEnabled());
        result.setCreatedAt(integration.getCreationDate());
        result.setParameters(
            ofNullable(integration.getParams())
                .flatMap(params -> convertToResourceParams(params, integration))
                .orElseGet(HashMap::new));
        ofNullable(integration.getType()).ifPresent(t -> {
          OrganizationIntegrationIntegrationType type = new OrganizationIntegrationIntegrationType();
          type.setName(t.getName());
          ofNullable(t.getIntegrationGroup()).map(Enum::name).ifPresent(type::setType);
          ofNullable(t.getPluginType()).map(Enum::name).ifPresent(type::setPluginType);
          ofNullable(t.getIntegrationGroup()).map(Enum::name).ifPresent(type::setGroupType);
          type.setCreatedAt(t.getCreationDate());
          ofNullable(t.getDetails()).map(IntegrationTypeDetails::getDetails).ifPresent(type::setDetails);
          ofNullable(t.getAuthFlow())
              .ifPresent(flow ->
                  type.setAuthFlow(OrganizationIntegrationIntegrationType.AuthFlowEnum.valueOf(flow.name())));
          result.setIntegrationType(type);
        });
        return result;
      };


  public static final Function<CreateOrgIntegrationRequest, IntegrationRQ> CREATE_REQUEST_TO_RQ =
      request -> {
        IntegrationRQ rq = new IntegrationRQ();
        rq.setName(request.getName());
        rq.setIntegrationParams(request.getParameters());
        rq.setEnabled(request.getEnabled());
        return rq;
      };


  public static final Function<UpdateOrgIntegrationRequest, IntegrationRQ> UPDATE_REQUEST_TO_RQ =
      request -> {
        IntegrationRQ rq = new IntegrationRQ();
        rq.setName(request.getName());
        rq.setIntegrationParams(request.getParameters());
        rq.setEnabled(request.getEnabled());
        return rq;
      };

}
