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

package com.epam.reportportal.base.core.tms.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.core.tms.dto.batch.BatchDeleteTestCaseExecutionsRQ;
import com.epam.reportportal.base.core.tms.dto.batch.TmsBatchSelectionRQ;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.ConvertibleCondition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.filterable.TmsTestCaseExecutionFilterableRepository;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class TmsTestCaseExecutionSelectionResolverTest {

  private static final long LAUNCH_ID = 3L;
  private static final int MAX_EXECUTIONS = 4;

  @Mock
  private TmsTestCaseExecutionFilterableRepository tmsTestCaseExecutionFilterableRepository;

  private TmsTestCaseExecutionSelectionResolver sut;

  @BeforeEach
  void setUp() {
    sut = new TmsTestCaseExecutionSelectionResolver(tmsTestCaseExecutionFilterableRepository,
        MAX_EXECUTIONS);
  }

  private static BatchDeleteTestCaseExecutionsRQ request(TmsBatchSelectionRQ selection) {
    return BatchDeleteTestCaseExecutionsRQ.builder().selection(selection).build();
  }

  @Test
  void resolveForDeleteWithoutSelectionShouldReturnRequestIds() {
    var request = BatchDeleteTestCaseExecutionsRQ.builder().executionIds(List.of(5L)).build();

    assertEquals(List.of(5L), sut.resolveForDelete(LAUNCH_ID, request));
    verifyNoInteractions(tmsTestCaseExecutionFilterableRepository);
  }

  @Test
  void resolveForDeleteShouldSelectTheListOfTheLaunchWithoutExcludedIds() {
    var filterCaptor = ArgumentCaptor.forClass(Filter.class);
    when(tmsTestCaseExecutionFilterableRepository.findIdsByLaunchIdAndFilter(eq(LAUNCH_ID),
        filterCaptor.capture(), eq(MAX_EXECUTIONS + 2))).thenReturn(List.of(12L, 10L, 11L));
    var selection = TmsBatchSelectionRQ.builder()
        .selectAll(true)
        .filter(Map.of("filter.in.status", List.of("TO_RUN")))
        .excludedIds(List.of(11L))
        .build();

    assertEquals(List.of(10L, 12L), sut.resolveForDelete(LAUNCH_ID, request(selection)));
    var conditions = filterCaptor.getValue().getFilterConditions().stream()
        .map(ConvertibleCondition::getAllConditions)
        .flatMap(List::stream)
        .map(condition -> condition.getSearchCriteria() + "=" + condition.getValue())
        .toList();
    assertTrue(conditions.contains("status=TO_RUN"), conditions.toString());
  }

  @Test
  void resolveForDeleteOverTheLimitShouldThrowBadRequest() {
    when(tmsTestCaseExecutionFilterableRepository.findIdsByLaunchIdAndFilter(eq(LAUNCH_ID),
        any(), eq(MAX_EXECUTIONS + 1)))
        .thenReturn(List.of(1L, 2L, 3L, 4L, 5L));
    var selection = TmsBatchSelectionRQ.builder().selectAll(true).build();

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.resolveForDelete(LAUNCH_ID, request(selection)));

    assertEquals(ErrorType.BAD_REQUEST_ERROR, exception.getErrorType());
    assertTrue(exception.getMessage().contains(
        TmsBatchSelectionSupport.TOO_MANY_ITEMS.formatted(MAX_EXECUTIONS, "executions")));
  }

  @Test
  void resolveForDeleteWithTestPlanShouldThrowBeforeLoading() {
    var selection = TmsBatchSelectionRQ.builder().selectAll(true).testPlanId(1L).build();

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.resolveForDelete(LAUNCH_ID, request(selection)));

    assertEquals(ErrorType.BAD_REQUEST_ERROR, exception.getErrorType());
    verify(tmsTestCaseExecutionFilterableRepository, never())
        .findIdsByLaunchIdAndFilter(eq(LAUNCH_ID), any(),
            anyInt());
  }
}
