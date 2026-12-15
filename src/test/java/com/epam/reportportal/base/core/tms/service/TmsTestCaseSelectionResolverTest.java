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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.core.tms.dto.batch.BatchDeleteTestCasesRQ;
import com.epam.reportportal.base.core.tms.dto.batch.TmsBatchSelectionRQ;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.ConvertibleCondition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestCaseExecutionRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestPlanRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.filterable.TmsTestCaseFilterableRepository;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class TmsTestCaseSelectionResolverTest {

  private static final long PROJECT_ID = 1L;
  private static final long TEST_PLAN_ID = 7L;
  private static final int TEST_PLAN_MAX = 50;
  private static final int LAUNCH_MAX = 30;
  private static final int EDIT_MAX = 20;
  private static final int DUPLICATE_MAX = 10;

  @Mock
  private TmsTestCaseFilterableRepository tmsTestCaseFilterableRepository;

  @Mock
  private TmsTestPlanRepository tmsTestPlanRepository;

  @Mock
  private TmsTestCaseExecutionRepository tmsTestCaseExecutionRepository;

  private TmsTestCaseSelectionResolver sut;

  @BeforeEach
  void setUp() {
    sut = new TmsTestCaseSelectionResolver(tmsTestCaseFilterableRepository,
        tmsTestPlanRepository, tmsTestCaseExecutionRepository,
        new TmsAddTestCasesLimits(TEST_PLAN_MAX, LAUNCH_MAX), EDIT_MAX, DUPLICATE_MAX);
  }

  private static TmsBatchSelectionRQ selection(Map<String, List<String>> filter,
      List<Long> excludedIds) {
    return TmsBatchSelectionRQ.builder()
        .selectAll(true)
        .filter(filter)
        .excludedIds(excludedIds)
        .build();
  }

  private static BatchDeleteTestCasesRQ request(TmsBatchSelectionRQ selection) {
    return BatchDeleteTestCasesRQ.builder().selection(selection).build();
  }

  private void givenFound(List<Long> testCaseIds) {
    when(tmsTestCaseFilterableRepository.findIdsByProjectIdAndFilter(anyLong(), any(), anyInt()))
        .thenReturn(testCaseIds);
  }

  private static List<Long> ids(long count) {
    return LongStream.rangeClosed(1, count).boxed().toList();
  }

  /**
   * The conditions of the filter the test cases were loaded with, as "criteria=value".
   */
  private List<String> loadedConditions(int limit) {
    var filterCaptor = ArgumentCaptor.forClass(Filter.class);
    verify(tmsTestCaseFilterableRepository).findIdsByProjectIdAndFilter(eq(PROJECT_ID),
        filterCaptor.capture(), eq(limit));
    return filterCaptor.getValue().getFilterConditions().stream()
        .map(ConvertibleCondition::getAllConditions)
        .flatMap(List::stream)
        .map(condition -> condition.getSearchCriteria() + "=" + condition.getValue())
        .toList();
  }

  @Test
  void resolveForEditWithoutSelectionShouldReturnRequestIds() {
    var request = BatchDeleteTestCasesRQ.builder().testCaseIds(List.of(4L, 2L)).build();

    assertEquals(List.of(4L, 2L), sut.resolveForEdit(PROJECT_ID, request));
    verifyNoInteractions(tmsTestCaseFilterableRepository);
  }

  @Test
  void resolveForEditWithSelectionShouldUseListFilterAndDropExcludedIds() {
    givenFound(List.of(5L, 3L, 9L, 4L));
    var selection = selection(Map.of(
        "filter.eq.testFolderId", List.of("12"),
        "filter.cnt.name", List.of("login", "page")), List.of(9L));

    var result = sut.resolveForEdit(PROJECT_ID, request(selection));

    assertEquals(List.of(3L, 4L, 5L), result);
    var conditions = loadedConditions(EDIT_MAX + 2);
    // The second search value is added like in the list endpoint
    assertTrue(conditions.containsAll(List.of("testFolderId=12", "name=login", "name=page")),
        conditions.toString());
  }

  static Stream<Arguments> limits() {
    return Stream.of(
        Arguments.of("edit", EDIT_MAX,
            (BiFunction<TmsTestCaseSelectionResolver, TmsBatchSelectionRQ, List<Long>>)
                (resolver, selection) -> resolver.resolveForEdit(PROJECT_ID, request(selection))),
        Arguments.of("duplicate", DUPLICATE_MAX,
            (BiFunction<TmsTestCaseSelectionResolver, TmsBatchSelectionRQ, List<Long>>)
                (resolver, selection) -> resolver.resolveForDuplicate(PROJECT_ID,
                    request(selection))),
        Arguments.of("test plan", TEST_PLAN_MAX,
            (BiFunction<TmsTestCaseSelectionResolver, TmsBatchSelectionRQ, List<Long>>)
                (resolver, selection) -> resolver.resolveForTestPlan(PROJECT_ID, selection)),
        Arguments.of("launch", LAUNCH_MAX,
            (BiFunction<TmsTestCaseSelectionResolver, TmsBatchSelectionRQ, List<Long>>)
                (resolver, selection) -> resolver.resolveForLaunch(PROJECT_ID, selection)));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("limits")
  void resolveShouldAcceptTheLimitAndRejectMore(String action, int limit,
      BiFunction<TmsTestCaseSelectionResolver, TmsBatchSelectionRQ, List<Long>> resolve) {
    givenFound(ids(limit + 1));

    // Excluding one test case brings the selection to the limit
    assertEquals(limit, resolve.apply(sut, selection(null, List.of(1L))).size());

    var exception = assertThrows(ReportPortalException.class,
        () -> resolve.apply(sut, selection(null, null)));
    assertEquals(ErrorType.BAD_REQUEST_ERROR, exception.getErrorType());
    assertTrue(exception.getMessage().contains(
        TmsBatchSelectionSupport.TOO_MANY_ITEMS.formatted(limit, "test cases")), action);
  }

  @Test
  void resolveWhenNothingIsLeftShouldThrowBadRequest() {
    givenFound(List.of(1L));

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.resolveForEdit(PROJECT_ID, request(selection(Map.of(), List.of(1L)))));

    assertEquals(ErrorType.BAD_REQUEST_ERROR, exception.getErrorType());
    assertTrue(exception.getMessage().contains(
        TmsBatchSelectionSupport.NO_ITEMS.formatted("test cases")));
  }

  static Stream<Arguments> parametersTheListWouldNotApply() {
    return Stream.of(
        Arguments.of("not a filter", Map.of("testFolderId", List.of("12"))),
        Arguments.of("no value", Map.of("filter.eq.testFolderId", List.of())));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("parametersTheListWouldNotApply")
  void resolveWithParameterTheListWouldNotApplyShouldThrowBeforeLoading(String name,
      Map<String, List<String>> filter) {
    var exception = assertThrows(ReportPortalException.class,
        () -> sut.resolveForEdit(PROJECT_ID, request(selection(filter, null))));

    assertEquals(ErrorType.INCORRECT_FILTER_PARAMETERS, exception.getErrorType(), name);
    verifyNoInteractions(tmsTestCaseFilterableRepository);
  }

  @Test
  void resolveForAddWithoutSelectionShouldReturnNothing() {
    assertTrue(sut.resolveForTestPlan(PROJECT_ID, null).isEmpty());
    assertTrue(sut.resolveForLaunch(PROJECT_ID, null).isEmpty());
    verifyNoInteractions(tmsTestCaseFilterableRepository);
  }

  @Test
  void resolveForTestPlanRemovalShouldSelectTheListOfThePlanOfTheRequest() {
    when(tmsTestPlanRepository.existsByIdAndProject_Id(TEST_PLAN_ID, PROJECT_ID)).thenReturn(true);
    givenFound(List.of(4L, 3L));
    // A test plan or project of the filter does not move the list, as in the plan list endpoint
    var selection = selection(Map.of("filter.eq.testFolderId", List.of("12"),
        "filter.eq.testPlanId", List.of("99"), "filter.eq.projectId", List.of("98")), null);

    var result = sut.resolveForTestPlanRemoval(PROJECT_ID, TEST_PLAN_ID, request(selection));

    assertEquals(List.of(3L, 4L), result);
    var conditions = loadedConditions(EDIT_MAX + 1);
    assertTrue(conditions.containsAll(List.of("testFolderId=12", "testPlanId=" + TEST_PLAN_ID)),
        conditions.toString());
    assertFalse(conditions.contains("testPlanId=99"), conditions.toString());
    assertFalse(conditions.contains("projectId=98"), conditions.toString());
  }

  @Test
  void resolveForLaunchWithUncoveredOnlyShouldDropTheCoveredTestCasesOfThePlan() {
    when(tmsTestPlanRepository.existsByIdAndProject_Id(TEST_PLAN_ID, PROJECT_ID)).thenReturn(true);
    when(tmsTestCaseExecutionRepository.findCoveredTestCaseIdsByTestPlanId(TEST_PLAN_ID))
        .thenReturn(List.of(4L, 8L));
    givenFound(List.of(3L, 4L, 5L));
    var selection = selection(Map.of(), List.of(5L));
    selection.setTestPlanId(TEST_PLAN_ID);
    selection.setUncoveredOnly(true);

    assertEquals(List.of(3L), sut.resolveForLaunch(PROJECT_ID, selection));
    // the limit, the exclusion and the two covered test cases, plus one
    loadedConditions(LAUNCH_MAX + 4);
  }

  static Stream<Arguments> invalidTestPlanSelections() {
    var otherPlan = selection(Map.of(), null);
    otherPlan.setTestPlanId(TEST_PLAN_ID + 1);
    var uncoveredWithoutPlan = selection(Map.of(), null);
    uncoveredWithoutPlan.setUncoveredOnly(true);
    return Stream.of(
        Arguments.of("selection of another plan", otherPlan, ErrorType.BAD_REQUEST_ERROR),
        Arguments.of("uncovered only without a plan", uncoveredWithoutPlan,
            ErrorType.BAD_REQUEST_ERROR));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("invalidTestPlanSelections")
  void resolveForTestPlanRemovalWithInvalidSelectionShouldThrowBeforeLoading(String name,
      TmsBatchSelectionRQ selection, ErrorType errorType) {
    var exception = assertThrows(ReportPortalException.class, () -> {
      if (selection.isUncoveredOnly()) {
        sut.resolveForLaunch(PROJECT_ID, selection);
      } else {
        sut.resolveForTestPlanRemoval(PROJECT_ID, TEST_PLAN_ID, request(selection));
      }
    });

    assertEquals(errorType, exception.getErrorType(), name);
    verifyNoInteractions(tmsTestCaseFilterableRepository);
  }

  @Test
  void resolveForTestPlanRemovalOfAnUnknownPlanShouldThrowNotFound() {
    when(tmsTestPlanRepository.existsByIdAndProject_Id(TEST_PLAN_ID, PROJECT_ID)).thenReturn(false);

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.resolveForTestPlanRemoval(PROJECT_ID, TEST_PLAN_ID,
            request(selection(Map.of(), null))));

    assertEquals(ErrorType.NOT_FOUND, exception.getErrorType());
    verifyNoInteractions(tmsTestCaseFilterableRepository);
  }
}
