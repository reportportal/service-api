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

package com.epam.ta.reportportal.core.item.impl.provider.impl;

import static com.epam.ta.reportportal.core.widget.content.loader.materialized.handler.MaterializedWidgetStateHandler.VIEW_NAME;
import static com.epam.ta.reportportal.core.widget.content.updater.MaterializedWidgetStateUpdater.STATE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.epam.reportportal.rules.exception.ErrorType;
import com.epam.reportportal.rules.exception.ReportPortalException;
import com.epam.ta.reportportal.commons.ReportPortalUser;
import com.epam.ta.reportportal.commons.querygen.Queryable;
import com.epam.ta.reportportal.core.item.impl.provider.DataProviderHandler;
import com.epam.ta.reportportal.core.widget.content.materialized.generator.MaterializedViewNameGenerator;
import com.epam.ta.reportportal.dao.WidgetRepository;
import com.epam.ta.reportportal.entity.project.Project;
import com.epam.ta.reportportal.entity.project.ProjectRole;
import com.epam.ta.reportportal.entity.widget.Widget;
import com.epam.ta.reportportal.entity.widget.WidgetOptions;
import com.epam.ta.reportportal.entity.widget.WidgetType;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

class MaterializedWidgetProviderHandlerImplTest {

  private static final Long PROJECT_ID = 3L;
  private static final Long WIDGET_ID = 10L;

  private final WidgetRepository widgetRepository = mock(WidgetRepository.class);
  private final DataProviderHandler cumulativeProvider = mock(DataProviderHandler.class);
  private final MaterializedWidgetProviderHandlerImpl handler =
      new MaterializedWidgetProviderHandlerImpl();
  private final ReportPortalUser.ProjectDetails projectDetails =
      new ReportPortalUser.ProjectDetails(PROJECT_ID, "test_project", ProjectRole.MEMBER);
  private final Queryable filter = mock(Queryable.class);
  private final Pageable pageable = PageRequest.of(0, 10);

  @BeforeEach
  void setUp() {
    ReflectionTestUtils.setField(handler, "widgetRepository", widgetRepository);
    ReflectionTestUtils.setField(handler, "materializedViewNameGenerator",
        new MaterializedViewNameGenerator());
    ReflectionTestUtils.setField(handler, "testItemWidgetDataProviders",
        Map.of(WidgetType.CUMULATIVE, cumulativeProvider));
  }

  @Test
  void passesGeneratedViewNameWhenStoredNameMatches() {
    mockWidget("widget_3_10");
    Map<String, String> params = params();

    handler.getTestItems(filter, pageable, projectDetails, null, params);

    verify(cumulativeProvider).getTestItems(eq(filter), eq(pageable), eq(projectDetails),
        any(), eq(params));
    assertEquals("widget_3_10", params.get(VIEW_NAME));
  }

  @Test
  void requestViewNameParameterIsOverwritten() {
    mockWidget("widget_3_10");
    Map<String, String> params = params();
    params.put(VIEW_NAME, "widget_4_1");

    handler.accumulateStatistics(filter, projectDetails, null, params);

    assertEquals("widget_3_10", params.get(VIEW_NAME));
  }

  @ParameterizedTest
  @ValueSource(strings = {"widget_4_10", "widget_3_11", "launch",
      "widget_3_10; DROP TABLE launch"})
  void foreignOrMalformedStoredViewNameIsNotUsed(String storedName) {
    mockWidget(storedName);

    ReportPortalException items = assertThrows(ReportPortalException.class,
        () -> handler.getTestItems(filter, pageable, projectDetails, null, params()));
    ReportPortalException statistics = assertThrows(ReportPortalException.class,
        () -> handler.accumulateStatistics(filter, projectDetails, null, params()));

    assertEquals(ErrorType.UNABLE_LOAD_WIDGET_CONTENT, items.getErrorType());
    assertEquals(ErrorType.UNABLE_LOAD_WIDGET_CONTENT, statistics.getErrorType());
    verifyNoInteractions(cumulativeProvider);
  }

  @Test
  void missingStoredViewNameIsRejected() {
    mockWidget(null);

    assertThrows(ReportPortalException.class,
        () -> handler.getTestItems(filter, pageable, projectDetails, null, params()));
    verifyNoInteractions(cumulativeProvider);
  }

  private Widget mockWidget(String storedViewName) {
    Widget widget = new Widget();
    widget.setId(WIDGET_ID);
    widget.setWidgetType(WidgetType.CUMULATIVE.getType());
    Project project = new Project();
    project.setId(PROJECT_ID);
    widget.setProject(project);
    Map<String, Object> options = new HashMap<>();
    options.put(STATE, "ready");
    if (storedViewName != null) {
      options.put(VIEW_NAME, storedViewName);
    }
    widget.setWidgetOptions(new WidgetOptions(options));
    when(widgetRepository.findByIdAndProjectId(WIDGET_ID, PROJECT_ID))
        .thenReturn(Optional.of(widget));
    return widget;
  }

  private static Map<String, String> params() {
    Map<String, String> params = new HashMap<>();
    params.put("widgetId", String.valueOf(WIDGET_ID));
    return params;
  }
}
