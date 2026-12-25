package com.epam.reportportal.base.core.tms.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.core.item.FinishTestItemHandler;
import com.epam.reportportal.base.core.item.UpdateTestItemHandler;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionCommentRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionCommentRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseTestFolderRS;
import com.epam.reportportal.base.core.tms.dto.batch.BatchTestCaseOperationError;
import com.epam.reportportal.base.core.tms.mapper.NestedStepItemBuilder;
import com.epam.reportportal.base.core.tms.mapper.TestCaseItemBuilder;
import com.epam.reportportal.base.core.tms.mapper.TmsManualScenarioMapper;
import com.epam.reportportal.base.core.tms.mapper.TmsTestCaseExecutionMapper;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.TestItemRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestCaseExecutionRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItemResults;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCaseExecution;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCaseExecutionComment;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.model.item.UpdateTestItemRQ;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import com.epam.reportportal.base.reporting.FinishTestItemRQ;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class TmsTestCaseExecutionServiceImplTest {

  @Mock
  private TmsTestCaseExecutionRepository tmsTestCaseExecutionRepository;

  @Mock
  private TmsTestCaseExecutionCommentService tmsTestCaseExecutionCommentService;

  @Mock
  private UpdateTestItemHandler updateTestItemHandler;

  @Mock
  private FinishTestItemHandler finishTestItemHandler;

  @Mock
  private TmsTestCaseExecutionMapper tmsTestCaseExecutionMapper;

  @Mock
  private TestItemRepository testItemRepository;

  @Mock
  private TmsManualLaunchService tmsManualLaunchService;

  @Mock
  private TmsTestCaseService tmsTestCaseService;

  @Mock
  private TestCaseItemBuilder testCaseItemBuilder;

  @Mock
  private NestedStepItemBuilder nestedStepItemBuilder;

  @Mock
  private TmsStepExecutionService tmsStepExecutionService;

  @Mock
  private TestFolderItemService testFolderItemService;

  @Mock
  private TestCaseItemService testCaseItemService;

  @Mock
  private TmsTestCaseVersionService tmsTestCaseVersionService;

  @Mock
  private TmsManualScenarioMapper tmsManualScenarioMapper;

  @Mock
  private TmsMilestoneAutoStatusService tmsMilestoneAutoStatusService;

  @Mock
  private EntityManager entityManager;

  @Mock
  private TmsTestCaseExecutionBulkWriter bulkWriter;

  @Mock
  private TmsExecutionTimeService executionTimeService;

  @InjectMocks
  private TmsTestCaseExecutionServiceImpl sut;

  private TmsTestCaseExecution execution1;
  private TmsTestCaseExecution execution2;
  private TmsTestCaseExecution execution3;
  private TestItem testItem1;
  private TestItem testItem2;
  private TestItem testItem3;
  private Long testCaseId1;
  private Long testCaseId2;
  private Long testCaseId3;
  private Long testPlanId;

  @BeforeEach
  void setUp() {
    testCaseId1 = 1L;
    testCaseId2 = 2L;
    testCaseId3 = 3L;

    testPlanId = 100L;

    testItem1 = new TestItem();
    testItem1.setItemId(10L);
    testItem1.setName("Test Item 1");
    testItem1.setPath("1.10");
    var results1 = new TestItemResults();
    results1.setStatus(StatusEnum.TO_RUN);
    testItem1.setItemResults(results1);

    testItem2 = new TestItem();
    testItem2.setItemId(20L);
    testItem2.setName("Test Item 2");

    testItem3 = new TestItem();
    testItem3.setItemId(30L);
    testItem3.setName("Test Item 3");

    execution1 = TmsTestCaseExecution.builder()
        .id(100L)
        .testCaseId(testCaseId1)
        .testCaseVersionId(1L)
        .testItem(testItem1)
        .testCaseSnapshot("{\"name\": \"Test Case 1\"}")
        .build();

    execution2 = TmsTestCaseExecution.builder()
        .id(200L)
        .testCaseId(testCaseId2)
        .testCaseVersionId(2L)
        .testItem(testItem2)
        .testCaseSnapshot("{\"name\": \"Test Case 2\"}")
        .build();

    execution3 = TmsTestCaseExecution.builder()
        .id(300L)
        .testCaseId(testCaseId3)
        .testCaseVersionId(3L)
        .testItem(testItem3)
        .testCaseSnapshot("{\"name\": \"Test Case 3\"}")
        .build();

    sut.setTmsManualLaunchService(tmsManualLaunchService);
    sut.setTmsTestCaseService(tmsTestCaseService);
    ReflectionTestUtils.setField(sut, "entityManager", entityManager);
  }

  // ==================== patch: Active -> Active ====================

  @Test
  void patch_WhenActiveStatusChangesToAnotherActive_ShouldSaveDirectlyAndBypassHandlers() {
    // Given - current TO_RUN, target IN_PROGRESS → Active -> Active path
    var executionId = 100L;
    var launchId = 10L;
    var request = TmsTestCaseExecutionRQ.builder().status("IN_PROGRESS").build();
    var membershipDetails = new MembershipDetails();
    var user = mock(ReportPortalUser.class);

    when(tmsTestCaseExecutionRepository.findByTestCaseExecutionIdAndLaunchId(executionId, launchId))
        .thenReturn(Optional.of(execution1));
    when(testItemRepository.save(any(TestItem.class))).thenReturn(testItem1);
    when(tmsTestCaseExecutionRepository.save(execution1)).thenReturn(execution1);
    when(tmsTestCaseExecutionMapper.convert(execution1)).thenReturn(new TmsTestCaseExecutionRS());

    // When
    var result = sut.patch(membershipDetails, user, executionId, launchId, request);

    // Then
    assertNotNull(result);
    assertEquals(StatusEnum.IN_PROGRESS, testItem1.getItemResults().getStatus());
    verify(testItemRepository).save(testItem1);
    // In Progress is not an executed status: the milestone does not start
    verifyNoInteractions(tmsMilestoneAutoStatusService);
    verifyNoInteractions(updateTestItemHandler);
    verifyNoInteractions(finishTestItemHandler);
    verifyNoInteractions(testCaseItemBuilder);
  }

  @Test
  void patch_WhenStatusSameAsCurrentStatus_ShouldDoNothingAndSkipAllHandlers() {
    // Given - current TO_RUN, target TO_RUN → same status, nothing should happen
    var executionId = 100L;
    var launchId = 10L;
    var request = TmsTestCaseExecutionRQ.builder().status("TO_RUN").build();
    var membershipDetails = new MembershipDetails();
    var user = mock(ReportPortalUser.class);

    when(tmsTestCaseExecutionRepository.findByTestCaseExecutionIdAndLaunchId(executionId, launchId))
        .thenReturn(Optional.of(execution1));
    when(tmsTestCaseExecutionRepository.save(execution1)).thenReturn(execution1);
    when(tmsTestCaseExecutionMapper.convert(execution1)).thenReturn(new TmsTestCaseExecutionRS());

    // When
    var result = sut.patch(membershipDetails, user, executionId, launchId, request);

    // Then
    assertNotNull(result);
    verifyNoInteractions(updateTestItemHandler);
    verifyNoInteractions(finishTestItemHandler);
    verifyNoInteractions(testCaseItemBuilder);
    verify(testItemRepository, never()).save(any());
    verifyNoInteractions(tmsMilestoneAutoStatusService);
  }

  // ==================== patch: Active -> Terminal ====================

  @Test
  void patchWithPastTimesFinishesTheItemAtTheEndTimeAfterSettingTheStart() {
    // Given - current TO_RUN, target PASSED with times from the past
    var start = Instant.parse("2025-03-01T10:00:00Z");
    var end = Instant.parse("2025-03-01T10:07:00Z");
    var request = TmsTestCaseExecutionRQ.builder().status("PASSED").startTime(start).endTime(end)
        .build();
    var membershipDetails = new MembershipDetails();
    var user = mock(ReportPortalUser.class);
    var launch = new Launch();
    testItem1.setUuid("item-uuid");
    execution1.setLaunchId(10L);

    when(tmsTestCaseExecutionRepository.findByTestCaseExecutionIdAndLaunchId(100L, 10L))
        .thenReturn(Optional.of(execution1));
    when(executionTimeService.validate(request, testItem1, 10L)).thenReturn(Optional.of(launch));
    when(testItemRepository.save(testItem1)).thenReturn(testItem1);
    when(testItemRepository.findById(10L)).thenAnswer(invocation -> {
      testItem1.getItemResults().setStatus(StatusEnum.PASSED);
      testItem1.getItemResults().setEndTime(end);
      return Optional.of(testItem1);
    });
    when(tmsTestCaseExecutionRepository.save(execution1)).thenReturn(execution1);
    when(tmsTestCaseExecutionMapper.convert(execution1)).thenReturn(new TmsTestCaseExecutionRS());
    when(tmsManualLaunchService.getTestPlanIdByLaunchId(any())).thenReturn(Optional.empty());

    // When
    sut.patch(membershipDetails, user, 100L, 10L, request);

    // Then
    verify(executionTimeService).applyStartTime(testItem1, start);
    var finishRq = ArgumentCaptor.forClass(FinishTestItemRQ.class);
    verify(finishTestItemHandler).finishTestItem(eq(user), eq(membershipDetails), eq("item-uuid"),
        finishRq.capture());
    assertEquals(end, finishRq.getValue().getEndTime());
    verify(executionTimeService).extendLaunchEnd(launch, end);
  }

  @Test
  void patchWithTheSameStatusAndTimesChangesOnlyTheTimes() {
    // Given - current PASSED, target PASSED with a new start
    var start = Instant.parse("2025-03-01T10:00:00Z");
    var end = Instant.parse("2025-03-01T10:07:00Z");
    var request = TmsTestCaseExecutionRQ.builder().status("PASSED").startTime(start).build();
    var membershipDetails = new MembershipDetails();
    var user = mock(ReportPortalUser.class);
    testItem1.getItemResults().setStatus(StatusEnum.PASSED);
    testItem1.getItemResults().setEndTime(end);
    execution1.setLaunchId(10L);

    when(tmsTestCaseExecutionRepository.findByTestCaseExecutionIdAndLaunchId(100L, 10L))
        .thenReturn(Optional.of(execution1));
    when(executionTimeService.validate(request, testItem1, 10L))
        .thenReturn(Optional.of(new Launch()));
    when(testItemRepository.save(testItem1)).thenReturn(testItem1);
    when(tmsTestCaseExecutionRepository.save(execution1)).thenReturn(execution1);
    when(tmsTestCaseExecutionMapper.convert(execution1)).thenReturn(new TmsTestCaseExecutionRS());
    when(tmsManualLaunchService.getTestPlanIdByLaunchId(any())).thenReturn(Optional.empty());

    // When
    sut.patch(membershipDetails, user, 100L, 10L, request);

    // Then - the kept end gets a new duration
    verify(executionTimeService).applyStartTime(testItem1, start);
    verify(executionTimeService).applyEndTime(testItem1, end);
    verifyNoInteractions(finishTestItemHandler);
    verifyNoInteractions(updateTestItemHandler);
  }

  // ==================== patch: Terminal -> Active (RETRY) ====================

  // ==================== patch: Terminal -> Terminal ====================

  @Test
  void patch_WhenBothStatusesAreTerminal_ShouldCallUpdateTestItemHandler() {
    // Given - current FAILED, target PASSED → Terminal -> Terminal path
    var executionId = 100L;
    var launchId = 10L;
    var request = TmsTestCaseExecutionRQ.builder().status("PASSED").build();
    var membershipDetails = new MembershipDetails();
    var user = mock(ReportPortalUser.class);

    testItem1.getItemResults().setStatus(StatusEnum.FAILED);

    when(tmsTestCaseExecutionRepository.findByTestCaseExecutionIdAndLaunchId(executionId, launchId))
        .thenReturn(Optional.of(execution1));
    when(updateTestItemHandler.updateTestItem(
        eq(membershipDetails), eq(testItem1), any(UpdateTestItemRQ.class), eq(user)))
        .thenReturn(testItem1);
    when(tmsTestCaseExecutionRepository.save(execution1)).thenReturn(execution1);
    when(tmsTestCaseExecutionMapper.convert(execution1)).thenReturn(new TmsTestCaseExecutionRS());
    when(tmsManualLaunchService.getTestPlanIdByLaunchId(any())).thenReturn(Optional.empty());

    // When
    var result = sut.patch(membershipDetails, user, executionId, launchId, request);

    // Then
    assertNotNull(result);
    verify(updateTestItemHandler).updateTestItem(
        eq(membershipDetails), eq(testItem1), any(UpdateTestItemRQ.class), eq(user));
    verifyNoInteractions(finishTestItemHandler);
    verifyNoInteractions(testCaseItemBuilder);
    verify(tmsMilestoneAutoStatusService).onTestExecuted(execution1.getLaunchId());
  }

  // ==================== patch: execution not found ====================

  @Test
  void patch_WhenExecutionNotFound_ShouldThrowReportPortalException() {
    // Given
    var executionId = 999L;
    var launchId = 10L;
    var request = TmsTestCaseExecutionRQ.builder().status("FAILED").build();
    var membershipDetails = new MembershipDetails();
    var user = mock(ReportPortalUser.class);

    when(tmsTestCaseExecutionRepository.findByTestCaseExecutionIdAndLaunchId(executionId, launchId))
        .thenReturn(Optional.empty());

    // When / Then
    assertThrows(
        ReportPortalException.class,
        () -> sut.patch(membershipDetails, user, executionId, launchId, request)
    );
  }

  // ==================== getLastTestCasesExecutionsByTestCaseIds ====================

  @Test
  void getLastTestCasesExecutionsByTestCaseIds_WithMultipleExecutions_ShouldReturnMapWithAllExecutions() {
    // Given
    var testCaseIds = Arrays.asList(testCaseId1, testCaseId2, testCaseId3);
    var executions = Arrays.asList(execution1, execution2, execution3);

    when(tmsTestCaseExecutionRepository.findLastExecutionsByTestCaseIds(testCaseIds))
        .thenReturn(executions);

    // When
    var result = sut.getLastTestCasesExecutionsByTestCaseIds(testCaseIds);

    // Then
    assertNotNull(result);
    assertEquals(3, result.size());
    assertEquals(execution1, result.get(testCaseId1));
    assertEquals(execution2, result.get(testCaseId2));
    assertEquals(execution3, result.get(testCaseId3));
    verify(tmsTestCaseExecutionRepository).findLastExecutionsByTestCaseIds(testCaseIds);
  }

  @Test
  void getLastTestCasesExecutionsByTestCaseIds_WithSingleExecution_ShouldReturnMapWithOneEntry() {
    // Given
    var testCaseIds = List.of(testCaseId1);
    var executions = List.of(execution1);

    when(tmsTestCaseExecutionRepository.findLastExecutionsByTestCaseIds(testCaseIds))
        .thenReturn(executions);

    // When
    var result = sut.getLastTestCasesExecutionsByTestCaseIds(testCaseIds);

    // Then
    assertNotNull(result);
    assertEquals(1, result.size());
    assertEquals(execution1, result.get(testCaseId1));
    verify(tmsTestCaseExecutionRepository).findLastExecutionsByTestCaseIds(testCaseIds);
  }

  @Test
  void getLastTestCasesExecutionsByTestCaseIds_WhenRepositoryReturnsNull_ShouldReturnEmptyMap() {
    // Given
    var testCaseIds = Arrays.asList(testCaseId1, testCaseId2);

    when(tmsTestCaseExecutionRepository.findLastExecutionsByTestCaseIds(testCaseIds))
        .thenReturn(null);

    // When
    var result = sut.getLastTestCasesExecutionsByTestCaseIds(testCaseIds);

    // Then
    assertNotNull(result);
    assertTrue(result.isEmpty());
    verify(tmsTestCaseExecutionRepository).findLastExecutionsByTestCaseIds(testCaseIds);
  }

  @Test
  void getLastTestCasesExecutionsByTestCaseIds_WhenRepositoryReturnsEmptyList_ShouldReturnEmptyMap() {
    // Given
    var testCaseIds = Arrays.asList(testCaseId1, testCaseId2);
    var emptyExecutions = Collections.<TmsTestCaseExecution>emptyList();

    when(tmsTestCaseExecutionRepository.findLastExecutionsByTestCaseIds(testCaseIds))
        .thenReturn(emptyExecutions);

    // When
    var result = sut.getLastTestCasesExecutionsByTestCaseIds(testCaseIds);

    // Then
    assertNotNull(result);
    assertTrue(result.isEmpty());
    verify(tmsTestCaseExecutionRepository).findLastExecutionsByTestCaseIds(testCaseIds);
  }

  @Test
  void getLastTestCasesExecutionsByTestCaseIds_WithEmptyTestCaseIdsList_ShouldReturnEmptyMap() {
    // Given
    var emptyTestCaseIds = Collections.<Long>emptyList();
    var emptyExecutions = Collections.<TmsTestCaseExecution>emptyList();

    when(tmsTestCaseExecutionRepository.findLastExecutionsByTestCaseIds(emptyTestCaseIds))
        .thenReturn(emptyExecutions);

    // When
    var result = sut.getLastTestCasesExecutionsByTestCaseIds(emptyTestCaseIds);

    // Then
    assertNotNull(result);
    assertTrue(result.isEmpty());
    verify(tmsTestCaseExecutionRepository).findLastExecutionsByTestCaseIds(emptyTestCaseIds);
  }

  @Test
  void getLastTestCasesExecutionsByTestCaseIds_WithPartialResults_ShouldReturnOnlyAvailableExecutions() {
    // Given - requesting 3 IDs, but receiving only 2 executions
    var testCaseIds = Arrays.asList(testCaseId1, testCaseId2, testCaseId3);
    var executions = Arrays.asList(execution1, execution2);

    when(tmsTestCaseExecutionRepository.findLastExecutionsByTestCaseIds(testCaseIds))
        .thenReturn(executions);

    // When
    var result = sut.getLastTestCasesExecutionsByTestCaseIds(testCaseIds);

    // Then
    assertNotNull(result);
    assertEquals(2, result.size());
    assertEquals(execution1, result.get(testCaseId1));
    assertEquals(execution2, result.get(testCaseId2));
    assertNull(result.get(testCaseId3));
    verify(tmsTestCaseExecutionRepository).findLastExecutionsByTestCaseIds(testCaseIds);
  }

  // ==================== getLastTestCaseExecution ====================

  @Test
  void getLastTestCaseExecution_WhenExecutionExists_ShouldReturnExecution() {
    // Given
    when(tmsTestCaseExecutionRepository.findLastExecutionByTestCaseId(testCaseId1))
        .thenReturn(Optional.of(execution1));

    // When
    var result = sut.getLastTestCaseExecution(testCaseId1);

    // Then
    assertNotNull(result);
    assertEquals(execution1, result);
    assertEquals(testCaseId1, result.getTestCaseId());
    assertEquals(100L, result.getId());
    verify(tmsTestCaseExecutionRepository).findLastExecutionByTestCaseId(testCaseId1);
  }

  @Test
  void getLastTestCaseExecution_WhenExecutionDoesNotExist_ShouldReturnNull() {
    // Given
    var nonExistentTestCaseId = 999L;

    when(tmsTestCaseExecutionRepository.findLastExecutionByTestCaseId(nonExistentTestCaseId))
        .thenReturn(Optional.empty());

    // When
    var result = sut.getLastTestCaseExecution(nonExistentTestCaseId);

    // Then
    assertNull(result);
    verify(tmsTestCaseExecutionRepository).findLastExecutionByTestCaseId(nonExistentTestCaseId);
  }

  @Test
  void getLastTestCaseExecution_WithValidTestCaseId_ShouldReturnCorrectExecution() {
    // Given
    when(tmsTestCaseExecutionRepository.findLastExecutionByTestCaseId(testCaseId2))
        .thenReturn(Optional.of(execution2));

    // When
    var result = sut.getLastTestCaseExecution(testCaseId2);

    // Then
    assertNotNull(result);
    assertEquals(execution2, result);
    assertEquals(testCaseId2, result.getTestCaseId());
    assertEquals(200L, result.getId());
    assertEquals(testItem2, result.getTestItem());
    verify(tmsTestCaseExecutionRepository).findLastExecutionByTestCaseId(testCaseId2);
  }

  @Test
  void getLastTestCaseExecution_WithNullTestCaseId_ShouldCallRepositoryAndReturnNull() {
    // Given
    when(tmsTestCaseExecutionRepository.findLastExecutionByTestCaseId(null))
        .thenReturn(Optional.empty());

    // When
    var result = sut.getLastTestCaseExecution(null);

    // Then
    assertNull(result);
    verify(tmsTestCaseExecutionRepository).findLastExecutionByTestCaseId(null);
  }

  @Test
  void getLastTestCaseExecution_VerifyExecutionProperties_ShouldReturnCompleteExecution() {
    // Given
    var executionWithAllProperties = TmsTestCaseExecution.builder()
        .id(999L)
        .testCaseId(testCaseId1)
        .testCaseVersionId(5L)
        .testItem(testItem1)
        .testCaseSnapshot("{\"name\": \"Complete Test Case\", \"description\": \"Full description\"}")
        .build();

    when(tmsTestCaseExecutionRepository.findLastExecutionByTestCaseId(testCaseId1))
        .thenReturn(Optional.of(executionWithAllProperties));

    // When
    var result = sut.getLastTestCaseExecution(testCaseId1);

    // Then
    assertNotNull(result);
    assertEquals(999L, result.getId());
    assertEquals(testCaseId1, result.getTestCaseId());
    assertEquals(5L, result.getTestCaseVersionId());
    assertEquals(testItem1, result.getTestItem());
    assertNotNull(result.getTestCaseSnapshot());
    assertTrue(result.getTestCaseSnapshot().contains("Complete Test Case"));
    verify(tmsTestCaseExecutionRepository).findLastExecutionByTestCaseId(testCaseId1);
  }

  // ==================== findLastExecutionsByTestCaseIdsAndTestPlanId ====================

  @Test
  void findLastExecutionsByTestCaseIdsAndTestPlanId_WithEmptyList_ShouldReturnEmptyMap() {
    // Given
    var emptyTestCaseIds = Collections.<Long>emptyList();

    // When
    var result = sut.findLastExecutionsByTestCaseIdsAndTestPlanId(emptyTestCaseIds, testPlanId);

    // Then
    assertNotNull(result);
    assertTrue(result.isEmpty());
    verifyNoInteractions(tmsTestCaseExecutionRepository);
  }

  @Test
  void findLastExecutionsByTestCaseIdsAndTestPlanId_WithNullList_ShouldReturnEmptyMap() {
    // Given
    List<Long> nullTestCaseIds = null;

    // When
    var result = sut.findLastExecutionsByTestCaseIdsAndTestPlanId(nullTestCaseIds, testPlanId);

    // Then
    assertNotNull(result);
    assertTrue(result.isEmpty());
    verifyNoInteractions(tmsTestCaseExecutionRepository);
  }

  // ==================== findByTestCaseIdAndTestPlanId ====================

  @Test
  void findByTestCaseIdAndTestPlanId_WithExecutions_ShouldReturnList() {
    // Given
    var executions = Arrays.asList(execution1, execution2);

    when(tmsTestCaseExecutionRepository.findByTestCaseIdAndTestPlanId(testCaseId1, testPlanId))
        .thenReturn(executions);

    // When
    var result = sut.findByTestCaseIdAndTestPlanId(testCaseId1, testPlanId);

    // Then
    assertNotNull(result);
    assertEquals(2, result.size());
    assertEquals(execution1, result.get(0));
    assertEquals(execution2, result.get(1));
    verify(tmsTestCaseExecutionRepository).findByTestCaseIdAndTestPlanId(testCaseId1, testPlanId);
  }

  @Test
  void findByTestCaseIdAndTestPlanId_WithNullTestCaseId_ShouldReturnEmptyList() {
    // Given
    Long nullTestCaseId = null;

    // When
    var result = sut.findByTestCaseIdAndTestPlanId(nullTestCaseId, testPlanId);

    // Then
    assertNotNull(result);
    assertTrue(result.isEmpty());
    verifyNoInteractions(tmsTestCaseExecutionRepository);
  }

  @Test
  void findByTestCaseIdAndTestPlanId_WithNullTestPlanId_ShouldReturnEmptyList() {
    // Given
    Long nullTestPlanId = null;

    // When
    var result = sut.findByTestCaseIdAndTestPlanId(testCaseId1, nullTestPlanId);

    // Then
    assertNotNull(result);
    assertTrue(result.isEmpty());
    verifyNoInteractions(tmsTestCaseExecutionRepository);
  }

  @Test
  void findByTestCaseIdAndTestPlanId_WithNoExecutions_ShouldReturnEmptyList() {
    // Given
    when(tmsTestCaseExecutionRepository.findByTestCaseIdAndTestPlanId(testCaseId1, testPlanId))
        .thenReturn(Collections.emptyList());

    // When
    var result = sut.findByTestCaseIdAndTestPlanId(testCaseId1, testPlanId);

    // Then
    assertNotNull(result);
    assertTrue(result.isEmpty());
    verify(tmsTestCaseExecutionRepository).findByTestCaseIdAndTestPlanId(testCaseId1, testPlanId);
  }

  // ==================== addTestCasesToLaunch ====================

  @Test
  void addTestCasesToLaunch_WithEmptyList_ShouldReturnEmptyResult() {
    // Given
    var launch = new com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch();
    launch.setId(10L);

    // When
    var result = sut.addTestCasesToLaunch(1L, launch, Collections.emptyList());

    // Then
    assertNotNull(result);
    assertEquals(0, result.getTotalCount());
    assertEquals(0, result.getSkippedCount());
    assertTrue(result.getSuccessTestCaseIds().isEmpty());
    assertTrue(result.getSkippedTestCaseIds().isEmpty());
    assertTrue(result.getErrors().isEmpty());
  }

  @Test
  void addTestCasesToLaunch_WhenTestCasesProvided_ShouldPreFetchExecutionIdsAndSkipGetLastTestCaseExecution() {
    // Given
    var launch = new Launch();
    launch.setId(10L);
    var projectId = 1L;
    var testCaseIds = List.of(testCaseId1, testCaseId2);

    when(tmsTestCaseService.getExistingTestCaseIds(projectId, testCaseIds)).thenReturn(testCaseIds);
    when(tmsTestCaseExecutionRepository.findTestCaseIdsByLaunchId(10L)).thenReturn(Set.of());

    var testCaseRS1 = TmsTestCaseRS.builder()
        .id(testCaseId1)
        .name("TC 1")
        .testFolder(TmsTestCaseTestFolderRS.builder().id(100L).build())
        .defaultVersionId(1L)
        .build();
    var testCaseRS2 = TmsTestCaseRS.builder()
        .id(testCaseId2)
        .name("TC 2")
        .testFolder(TmsTestCaseTestFolderRS.builder().id(100L).build())
        .defaultVersionId(2L)
        .build();

    when(tmsTestCaseService.getByIdsMap(projectId, testCaseIds, false))
        .thenReturn(Map.of(testCaseId1, testCaseRS1, testCaseId2, testCaseRS2));

    // When
    var result = sut.addTestCasesToLaunch(projectId, launch, testCaseIds);

    // Then
    assertNotNull(result);
    assertEquals(2, result.getSuccessCount());
    assertEquals(0, result.getFailureCount());
    verify(tmsTestCaseExecutionRepository).findTestCaseIdsByLaunchId(10L);
    verify(tmsTestCaseService).getByIdsMap(projectId, testCaseIds, false);
    verify(bulkWriter).write(projectId, launch, List.of(testCaseRS1, testCaseRS2));
    verifyNoInteractions(testFolderItemService, testCaseItemService);
    verify(tmsTestCaseExecutionRepository, never()).existsByTestCaseIdAndLaunchId(any(), any());
    verify(tmsTestCaseVersionService, never()).findDefaultVersionIdByTestCaseId(any());
  }

  @Test
  void addTestCasesToLaunchSkipsTestCasesAlreadyInLaunchAndReportsUnknownAndRepeatedIds() {
    var launch = new Launch();
    launch.setId(10L);
    var projectId = 1L;
    var unknownId = 99L;
    var testCaseIds = List.of(testCaseId1, testCaseId2, unknownId, testCaseId1);
    stubAddTestCasesToLaunch(projectId);
    when(tmsTestCaseService.getExistingTestCaseIds(projectId, testCaseIds))
        .thenReturn(List.of(testCaseId1, testCaseId2));
    when(tmsTestCaseExecutionRepository.findTestCaseIdsByLaunchId(launch.getId()))
        .thenReturn(Set.of(testCaseId2));

    var result = sut.addTestCasesToLaunch(projectId, launch, testCaseIds);

    assertEquals(4, result.getTotalCount());
    assertEquals(List.of(testCaseId1), result.getSuccessTestCaseIds());
    assertEquals(1, result.getSuccessCount());
    assertEquals(List.of(testCaseId2), result.getSkippedTestCaseIds());
    assertEquals(1, result.getSkippedCount());
    assertEquals(2, result.getFailureCount());
    assertEquals(List.of(unknownId, testCaseId1),
        result.getErrors().stream().map(BatchTestCaseOperationError::getTestCaseId).toList());
    verify(tmsTestCaseService).getByIdsMap(projectId, List.of(testCaseId1), false);
  }

  @Test
  void addTestCasesToLaunchLocksBeforeCheckingAndWritesBoundedPartitions() {
    var launch = new Launch();
    launch.setId(10L);
    var projectId = 1L;
    var testCaseIds = LongStream.rangeClosed(1, 2500).boxed().toList();
    stubAddTestCasesToLaunch(projectId);

    var result = sut.addTestCasesToLaunch(projectId, launch, testCaseIds);

    assertEquals(2500, result.getSuccessCount());
    var inOrder = inOrder(entityManager, tmsTestCaseExecutionRepository, bulkWriter);
    inOrder.verify(entityManager).flush();
    inOrder.verify(entityManager).lock(launch, LockModeType.PESSIMISTIC_WRITE);
    inOrder.verify(tmsTestCaseExecutionRepository).findTestCaseIdsByLaunchId(10L);
    inOrder.verify(bulkWriter).write(eq(projectId), eq(launch), argThat(cases -> cases.size() == 1000));
    inOrder.verify(entityManager).clear();
    inOrder.verify(bulkWriter).write(eq(projectId), eq(launch), argThat(cases -> cases.size() == 1000));
    inOrder.verify(entityManager).clear();
    inOrder.verify(bulkWriter).write(eq(projectId), eq(launch), argThat(cases -> cases.size() == 500));
    inOrder.verify(entityManager).clear();
    inOrder.verifyNoMoreInteractions();
    assertEquals(testCaseIds, result.getSuccessTestCaseIds());
  }

  @Test
  void addTestCasesToLaunchWithinOnePartitionKeepsThePersistenceContext() {
    var launch = new Launch();
    launch.setId(10L);
    var projectId = 1L;
    var testCaseIds = LongStream.rangeClosed(1, 1000).boxed().toList();
    stubAddTestCasesToLaunch(projectId);

    var result = sut.addTestCasesToLaunch(projectId, launch, testCaseIds);

    assertEquals(1000, result.getSuccessCount());
    verify(entityManager, never()).clear();
  }

  private void stubAddTestCasesToLaunch(long projectId) {
    when(tmsTestCaseService.getExistingTestCaseIds(eq(projectId), any()))
        .thenAnswer(invocation -> invocation.getArgument(1));
    when(tmsTestCaseService.getByIdsMap(eq(projectId), any(), eq(false))).thenAnswer(invocation -> {
      List<Long> ids = invocation.getArgument(1);
      return ids.stream().collect(Collectors.toMap(id -> id, id -> TmsTestCaseRS.builder()
          .id(id)
          .name("TC " + id)
          .testFolder(TmsTestCaseTestFolderRS.builder().id(100L).build())
          .defaultVersionId(id)
          .build()));
    });
  }

  @Test
  void addTestCasesToLaunch_WhenPersistenceFails_ShouldPropagateException() {
    var launch = new Launch();
    launch.setId(10L);
    var projectId = 1L;
    var testCase = TmsTestCaseRS.builder()
        .id(testCaseId1)
        .name("TC 1")
        .testFolder(TmsTestCaseTestFolderRS.builder().id(100L).build())
        .build();
    when(tmsTestCaseService.getExistingTestCaseIds(projectId, List.of(testCaseId1)))
        .thenReturn(List.of(testCaseId1));
    when(tmsTestCaseExecutionRepository.findTestCaseIdsByLaunchId(launch.getId()))
        .thenReturn(Set.of());
    when(tmsTestCaseService.getByIdsMap(projectId, List.of(testCaseId1), false))
        .thenReturn(Map.of(testCaseId1, testCase));
    doThrow(new DataIntegrityViolationException("database failure"))
        .when(bulkWriter).write(projectId, launch, List.of(testCase));

    assertThrows(DataIntegrityViolationException.class,
        () -> sut.addTestCasesToLaunch(projectId, launch, List.of(testCaseId1)));
  }

  @Test
  void addTestCasesToLaunch_WhenServiceThrowsReportPortalException_ShouldPropagateException() {
    var launch = new Launch();
    launch.setId(10L);
    var projectId = 1L;
    var testCase = TmsTestCaseRS.builder()
        .id(testCaseId1)
        .name("TC 1")
        .testFolder(TmsTestCaseTestFolderRS.builder().id(100L).build())
        .build();

    when(tmsTestCaseService.getExistingTestCaseIds(projectId, List.of(testCaseId1)))
        .thenReturn(List.of(testCaseId1));
    when(tmsTestCaseExecutionRepository.findTestCaseIdsByLaunchId(launch.getId()))
        .thenReturn(Set.of());
    when(tmsTestCaseService.getByIdsMap(projectId, List.of(testCaseId1), false))
        .thenReturn(Map.of(testCaseId1, testCase));
    doThrow(new ReportPortalException(ErrorType.NOT_FOUND, "folder"))
        .when(bulkWriter).write(projectId, launch, List.of(testCase));

    assertThrows(ReportPortalException.class,
        () -> sut.addTestCasesToLaunch(projectId, launch, List.of(testCaseId1)));
  }

  // ==================== deleteTestCaseExecutionFromLaunch ====================

  @Test
  void deleteTestCaseExecutionFromLaunch_WhenTestItemWasDeleted_ShouldDeleteExecutionOnly() {
    var projectId = 1L;
    var launchId = 10L;
    var executionId = 5L;
    var execution = new TmsTestCaseExecution();
    execution.setId(executionId);
    execution.setLaunchId(launchId);
    execution.setTestItem(null);
    execution.setExecutionComment(new TmsTestCaseExecutionComment());

    when(tmsTestCaseExecutionRepository.findById(executionId)).thenReturn(Optional.of(execution));

    sut.deleteTestCaseExecutionFromLaunch(projectId, launchId, executionId);

    verify(tmsTestCaseExecutionCommentService)
        .deleteTestCaseExecutionComment(projectId, launchId, execution);
    verify(tmsStepExecutionService).deleteStepExecutionsByTestCaseExecution(executionId);
    verify(tmsTestCaseExecutionRepository).deleteById(executionId);
    verifyNoInteractions(testItemRepository, testFolderItemService);
  }

  // ==================== addTestCaseToLaunch ====================

  @Test
  void addTestCaseToLaunchAlreadyInLaunchReturnsFalseAndWritesNothing() {
    var launch = new Launch();
    launch.setId(10L);
    when(tmsTestCaseExecutionRepository.existsByTestCaseIdAndLaunchId(testCaseId1, 10L))
        .thenReturn(true);

    assertFalse(sut.addTestCaseToLaunch(1L, launch, testCaseId1));

    verify(tmsTestCaseService, never()).getById(anyLong(), anyLong(), anyBoolean());
    verify(tmsTestCaseExecutionRepository, never()).save(any(TmsTestCaseExecution.class));
  }

  @Test
  void addTestCaseToLaunchCreatesExecutionAfterOneCheckAndReturnsTrue() {
    var launch = new Launch();
    launch.setId(10L);
    var projectId = 1L;
    var suiteItem = new TestItem();
    suiteItem.setItemId(50L);
    when(tmsTestCaseExecutionRepository.existsByTestCaseIdAndLaunchId(testCaseId1, 10L))
        .thenReturn(false);
    when(tmsTestCaseService.getById(projectId, testCaseId1, false)).thenReturn(TmsTestCaseRS.builder()
        .id(testCaseId1)
        .name("TC 1")
        .testFolder(TmsTestCaseTestFolderRS.builder().id(100L).build())
        .build());
    when(testFolderItemService.findTestFolderItem(eq(projectId), eq(100L), eq(launch), any()))
        .thenReturn(suiteItem);
    when(testCaseItemService.createTestCaseItem(any(), eq(suiteItem), eq(launch), any()))
        .thenReturn(testItem1);
    when(tmsTestCaseExecutionMapper.createTestCaseExecution(any(), eq(launch), any(), any()))
        .thenReturn(execution1);
    when(tmsTestCaseExecutionRepository.save(any(TmsTestCaseExecution.class))).thenReturn(execution1);

    assertTrue(sut.addTestCaseToLaunch(projectId, launch, testCaseId1));

    // the outcome comes from this one check: createExecution does not check (and skip) again
    verify(tmsTestCaseExecutionRepository).existsByTestCaseIdAndLaunchId(testCaseId1, 10L);
    verify(tmsTestCaseExecutionRepository).save(any(TmsTestCaseExecution.class));
  }

  // ==================== isTestCaseInLaunch ====================

  @Test
  void isTestCaseInLaunch_WhenExists_ShouldReturnTrue() {
    // Given
    when(tmsTestCaseExecutionRepository.existsByTestCaseIdAndLaunchId(testCaseId1, 10L))
        .thenReturn(true);

    // When
    var result = sut.isTestCaseInLaunch(testCaseId1, 10L);

    // Then
    assertTrue(result);
    verify(tmsTestCaseExecutionRepository).existsByTestCaseIdAndLaunchId(testCaseId1, 10L);
  }

  // ==================== patchTestCaseExecutionComment ====================

  @Test
  void patchTestCaseExecutionComment_WhenValid_ShouldCallCommentService() {
    // Given
    var projectId = 1L;
    var launchId = 10L;
    var executionId = 100L;
    var request = new TmsTestCaseExecutionCommentRQ();
    request.setComment("Patched");

    var response = new TmsTestCaseExecutionCommentRS();

    when(tmsTestCaseExecutionRepository.findByTestCaseExecutionIdAndLaunchId(executionId, launchId))
        .thenReturn(Optional.of(execution1));
    when(tmsTestCaseExecutionCommentService.patchTestCaseExecutionComment(projectId, execution1, request)).thenReturn(
        response);

    // When
    var result = sut.patchTestCaseExecutionComment(projectId, launchId, executionId, request);

    // Then
    assertNotNull(result);
    verify(tmsTestCaseExecutionRepository).findByTestCaseExecutionIdAndLaunchId(executionId, launchId);
    verify(tmsTestCaseExecutionCommentService).patchTestCaseExecutionComment(projectId, execution1, request);
  }

  @Test
  void patchTestCaseExecutionComment_WhenExecutionNotFound_ShouldThrowReportPortalException() {
    // Given
    var projectId = 1L;
    var launchId = 10L;
    var executionId = 999L;
    var request = new TmsTestCaseExecutionCommentRQ();

    when(tmsTestCaseExecutionRepository.findByTestCaseExecutionIdAndLaunchId(executionId, launchId))
        .thenReturn(Optional.empty());

    // When / Then
    assertThrows(
        ReportPortalException.class,
        () -> sut.patchTestCaseExecutionComment(projectId, launchId, executionId, request)
    );
  }
}