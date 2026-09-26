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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.core.tms.dto.CreateTmsTestPlanRQ;
import com.epam.reportportal.base.core.tms.dto.CreateTmsTestPlanRS;
import com.epam.reportportal.base.core.tms.dto.batch.BatchTestCaseOperationResultRS;
import com.epam.reportportal.base.core.tms.dto.batch.TmsBatchSelectionRQ;
import com.epam.reportportal.base.core.tms.mapper.TmsTestPlanMapper;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsMilestoneRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestPlanRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestPlanTestCaseRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.filterable.TmsTestPlanFilterableRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestPlan;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestPlanWithStatistic;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Creating a test plan together with its test cases: one operation, so a failed part creates
 * nothing.
 */
@ExtendWith(MockitoExtension.class)
class TmsTestPlanServiceImplCreateWithTestCasesTest {

  private static final long PROJECT_ID = 1L;
  private static final long TEST_PLAN_ID = 100L;
  private static final long MILESTONE_ID = 50L;
  private static final List<Long> FOLDER_IDS = List.of(7L);

  @Mock
  private TmsTestPlanRepository testPlanRepository;
  @Mock
  private TmsMilestoneRepository tmsMilestoneRepository;
  @Mock
  private LaunchRepository launchRepository;
  @Mock
  private TmsTestPlanFilterableRepository tmsTestPlanFilterableRepository;
  @Mock
  private TmsTestPlanMapper tmsTestPlanMapper;
  @Mock
  private TmsTestPlanAttributeService tmsTestPlanAttributeService;
  @Mock
  private TmsTestPlanTestCaseRepository tmsTestPlanTestCaseRepository;
  @Mock
  private TmsTestCaseService tmsTestCaseService;
  @Mock
  private TmsTestPlanExecutionService tmsTestPlanExecutionService;
  @Mock
  private TmsTestFolderService tmsTestFolderService;
  @Mock
  private TmsFolderTestCaseResolver tmsFolderTestCaseResolver;
  @Mock
  private TmsTestCaseSelectionResolver tmsTestCaseSelectionResolver;

  @InjectMocks
  private TmsTestPlanServiceImpl sut;

  private TmsTestPlan testPlan;

  @BeforeEach
  void setUp() {
    testPlan = new TmsTestPlan();
    testPlan.setId(TEST_PLAN_ID);
    lenient().when(tmsMilestoneRepository.existsByIdAndProjectId(MILESTONE_ID, PROJECT_ID))
        .thenReturn(true);
    lenient().when(tmsTestPlanMapper.convertFromRQ(eq(PROJECT_ID), any())).thenReturn(testPlan);
    lenient().when(tmsTestCaseService.getExistingTestCaseIds(eq(PROJECT_ID), anyList()))
        .thenAnswer(invocation -> invocation.getArgument(1));
    lenient().when(tmsTestCaseService.getReadyTestCaseIds(eq(PROJECT_ID), anyList()))
        .thenAnswer(invocation -> invocation.getArgument(1));
    // develop builds the add result with the mapper; once the result is built in place it is unused
    lenient().when(tmsTestPlanMapper.convertToRS(anyInt(), anyInt(), anyList()))
        .thenAnswer(invocation -> BatchTestCaseOperationResultRS.builder()
            .totalCount(invocation.getArgument(0))
            .successCount(invocation.getArgument(1))
            .failureCount((int) invocation.getArgument(0) - (int) invocation.getArgument(1))
            .errors(invocation.getArgument(2))
            .build());
  }

  @Test
  void shouldCreatePlanAndAddExplicitAndFolderTestCasesOnce() {
    var request = request(List.of(1L, 2L, 1L), FOLDER_IDS);
    when(tmsFolderTestCaseResolver.resolveForTestPlan(PROJECT_ID, FOLDER_IDS))
        .thenReturn(List.of(2L, 3L));
    stubInsertReturnsAllIds();
    var response = stubResponse();

    var result = sut.createWithTestCases(PROJECT_ID, request);

    assertSame(response, result);
    verify(tmsTestCaseService).validateTestCasesExist(PROJECT_ID, List.of(1L, 2L));
    verify(tmsTestPlanAttributeService).createTestPlanAttributes(PROJECT_ID, testPlan, null);
    verify(tmsTestPlanTestCaseRepository)
        .insertTestPlanTestCasesInProject(PROJECT_ID, TEST_PLAN_ID, List.of(1L, 2L, 3L));
    assertEquals(3, result.getAddTestCasesStatistic().getSuccessCount());
    assertEquals(0, result.getAddTestCasesStatistic().getFailureCount());
  }

  @Test
  void shouldCreatePlanWithTheTestCasesOfASelection() {
    var selection = TmsBatchSelectionRQ.builder().selectAll(true).excludedIds(List.of(4L)).build();
    var request = request(null, null);
    request.setSelection(selection);
    when(tmsTestCaseSelectionResolver.resolveForTestPlan(PROJECT_ID, selection))
        .thenReturn(List.of(3L, 5L, 6L));
    stubInsertReturnsAllIds();
    var response = stubResponse();

    var result = sut.createWithTestCases(PROJECT_ID, request);

    assertSame(response, result);
    verify(tmsTestPlanTestCaseRepository)
        .insertTestPlanTestCasesInProject(PROJECT_ID, TEST_PLAN_ID, List.of(3L, 5L, 6L));
    verify(tmsTestCaseService, never()).validateTestCasesExist(anyLong(), anyList());
    verifyNoInteractions(tmsFolderTestCaseResolver);
    assertEquals(3, result.getAddTestCasesStatistic().getSuccessCount());
    assertEquals(0, result.getAddTestCasesStatistic().getFailureCount());
  }

  @Test
  void shouldCreateNothingWhenSelectionResolutionFails() {
    var selection = TmsBatchSelectionRQ.builder().selectAll(true).build();
    var request = request(null, null);
    request.setSelection(selection);
    // An empty selection or one over the limit of a test plan
    when(tmsTestCaseSelectionResolver.resolveForTestPlan(PROJECT_ID, selection))
        .thenThrow(new ReportPortalException(ErrorType.BAD_REQUEST_ERROR, "limit"));

    assertCreatesNothing(request, ErrorType.BAD_REQUEST_ERROR);
  }

  @Test
  void shouldCreateNothingWhenSelectionIsOfTestPlan() {
    var request = request(null, null);
    request.setSelection(
        TmsBatchSelectionRQ.builder().selectAll(true).testPlanId(TEST_PLAN_ID).build());

    assertCreatesNothing(request, ErrorType.BAD_REQUEST_ERROR);
    verifyNoInteractions(tmsTestCaseSelectionResolver);
  }

  @Test
  void shouldCreatePlanWithoutStatisticWhenNoTestCasesAreGiven() {
    var response = stubResponse();

    var result = sut.createWithTestCases(PROJECT_ID, request(null, null));

    assertSame(response, result);
    assertNull(result.getAddTestCasesStatistic());
    verify(testPlanRepository).save(testPlan);
    verify(tmsTestCaseService, never()).validateTestCasesExist(anyLong(), anyList());
    verifyNoInteractions(tmsTestPlanTestCaseRepository);
  }

  @Test
  void shouldCreateNothingWhenTestCaseIsUnknown() {
    doThrow(new ReportPortalException(ErrorType.NOT_FOUND, "Test cases [2]"))
        .when(tmsTestCaseService).validateTestCasesExist(PROJECT_ID, List.of(1L, 2L));

    assertCreatesNothing(request(List.of(1L, 2L), null), ErrorType.NOT_FOUND);
  }

  @Test
  void shouldCreateNothingWhenFolderResolutionFails() {
    when(tmsFolderTestCaseResolver.resolveForTestPlan(PROJECT_ID, FOLDER_IDS))
        .thenThrow(new ReportPortalException(ErrorType.BAD_REQUEST_ERROR, "limit"));

    assertCreatesNothing(request(List.of(1L), FOLDER_IDS), ErrorType.BAD_REQUEST_ERROR);
  }

  @Test
  void shouldCreateNothingWhenFoldersHaveNoTestCases() {
    when(tmsFolderTestCaseResolver.resolveForTestPlan(PROJECT_ID, FOLDER_IDS)).thenReturn(List.of());

    assertCreatesNothing(request(null, FOLDER_IDS), ErrorType.BAD_REQUEST_ERROR);
  }

  @Test
  void shouldCreateNothingWhenMilestoneIsUnknown() {
    var request = request(List.of(1L), null);
    request.setMilestoneId(MILESTONE_ID + 1);

    assertCreatesNothing(request, ErrorType.NOT_FOUND);
    verifyNoInteractions(tmsTestCaseService);
  }

  @Test
  void shouldFailWhenNotEveryTestCaseIsInserted() {
    // 2 was deleted after the check, so the insert skips it: the transaction must roll back
    when(tmsTestPlanTestCaseRepository.insertTestPlanTestCasesInProject(PROJECT_ID, TEST_PLAN_ID,
        List.of(1L, 2L))).thenReturn(List.of(1L));

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.createWithTestCases(PROJECT_ID, request(List.of(1L, 2L), null)));

    assertEquals(ErrorType.BAD_REQUEST_ERROR, exception.getErrorType());
    verify(tmsTestPlanMapper, never()).convertToCreateTmsTestPlanRS(any());
  }

  private void assertCreatesNothing(CreateTmsTestPlanRQ request, ErrorType errorType) {
    var exception = assertThrows(ReportPortalException.class,
        () -> sut.createWithTestCases(PROJECT_ID, request));

    assertEquals(errorType, exception.getErrorType());
    verifyNoInteractions(testPlanRepository, tmsTestPlanAttributeService,
        tmsTestPlanTestCaseRepository);
  }

  private static CreateTmsTestPlanRQ request(List<Long> testCaseIds, List<Long> folderIds) {
    var request = new CreateTmsTestPlanRQ();
    request.setName("Regression");
    request.setMilestoneId(MILESTONE_ID);
    request.setTestCaseIds(testCaseIds);
    request.setFolderIds(folderIds);
    return request;
  }

  private void stubInsertReturnsAllIds() {
    when(tmsTestPlanTestCaseRepository.insertTestPlanTestCasesInProject(eq(PROJECT_ID),
        eq(TEST_PLAN_ID), anyList())).thenAnswer(invocation -> invocation.getArgument(2));
  }

  private CreateTmsTestPlanRS stubResponse() {
    var withStatistic = mock(TmsTestPlanWithStatistic.class);
    var response = new CreateTmsTestPlanRS();
    when(tmsTestPlanExecutionService.enrichWithStatistics(testPlan)).thenReturn(withStatistic);
    when(tmsTestPlanMapper.convertToCreateTmsTestPlanRS(withStatistic)).thenReturn(response);
    return response;
  }
}
