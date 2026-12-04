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

package com.epam.reportportal.base.core.tms.controller.unit;

import static com.epam.reportportal.base.util.StandaloneMockMvcSupport.standaloneJsonSetup;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.epam.reportportal.base.core.tms.controller.TmsMilestoneController;
import com.epam.reportportal.base.core.tms.dto.TmsMilestonePatchRQ;
import com.epam.reportportal.base.core.tms.dto.TmsMilestoneRS;
import com.epam.reportportal.base.core.tms.service.TmsMilestoneService;
import com.epam.reportportal.base.exception.handler.GlobalExceptionHandler;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.util.ProjectExtractor;
import java.util.Collections;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * Milestone type is required when a milestone is created or duplicated, but optional for PATCH. The create and
 * duplicate endpoints take {@code TmsMilestoneCreateRQ}, where the type is {@code @NotNull}; PATCH takes
 * {@code TmsMilestonePatchRQ}, where every property is optional.
 */
class TmsMilestoneControllerValidationTest {

  private static final String TYPE_NOT_NULL = "[Field 'type' should not be null.]";

  private final TmsMilestoneService tmsMilestoneService = mock(TmsMilestoneService.class);
  private final ProjectExtractor projectExtractor = mock(ProjectExtractor.class);

  private MockMvc mockMvc;

  @BeforeEach
  void setup() {
    var user = ReportPortalUser.userBuilder()
        .withUserName("testUser")
        .withPassword("password")
        .withUserId(1L)
        .withActive(true)
        .withAuthorities(Collections.emptyList())
        .build();
    mockMvc = standaloneJsonSetup(new TmsMilestoneController(tmsMilestoneService, projectExtractor))
        .setControllerAdvice(new GlobalExceptionHandler())
        .setCustomArgumentResolvers(new HandlerMethodArgumentResolver() {
          @Override
          public boolean supportsParameter(MethodParameter parameter) {
            return parameter.getParameterAnnotation(AuthenticationPrincipal.class) != null;
          }

          @Override
          public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
              NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
            return user;
          }
        })
        .build();
  }

  @Test
  void createMilestoneWithoutTypeReturns400() throws Exception {
    mockMvc.perform(post("/v1/project/{projectKey}/tms/milestone", "project")
            .contentType(MediaType.APPLICATION_JSON).content("{\"name\": \"Release\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value(4001))
        .andExpect(jsonPath("$.message").value(containsString(TYPE_NOT_NULL)));
    verifyNoInteractions(tmsMilestoneService);
  }

  @Test
  void duplicateMilestoneWithoutTypeReturns400() throws Exception {
    mockMvc.perform(post("/v1/project/{projectKey}/tms/milestone/{id}/duplicate", "project", 1)
            .contentType(MediaType.APPLICATION_JSON).content("{\"name\": \"Release copy\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value(4001))
        .andExpect(jsonPath("$.message").value(containsString(TYPE_NOT_NULL)));
    verifyNoInteractions(tmsMilestoneService);
  }

  @Test
  void patchMilestoneWithoutTypeIsAccepted() throws Exception {
    when(projectExtractor.extractMembershipDetails(any(), any()))
        .thenReturn(MembershipDetails.builder().withProjectId(10L).build());
    when(tmsMilestoneService.patch(eq(10L), eq(1L), any(TmsMilestonePatchRQ.class))).thenReturn(new TmsMilestoneRS());

    mockMvc.perform(patch("/v1/project/{projectKey}/tms/milestone/{id}", "project", 1)
            .contentType(MediaType.APPLICATION_JSON).content("{\"name\": \"Renamed\"}"))
        .andExpect(status().isOk());
    verify(tmsMilestoneService).patch(any(), eq(1L), any(TmsMilestonePatchRQ.class));
  }
}
