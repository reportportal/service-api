package com.epam.reportportal.base.core.tms.service;

import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.BAD_REQUEST_ERROR;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.NOT_FOUND;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.core.item.TestItemService;
import com.epam.reportportal.base.core.launch.DeleteLaunchHandler;
import com.epam.reportportal.base.core.launch.attribute.impl.RetentionPolicyAttributeHandler;
import com.epam.reportportal.base.core.tms.TmsExecutionStatus;
import com.epam.reportportal.base.core.tms.TmsTestCasePriority;
import com.epam.reportportal.base.core.tms.dto.CreateTmsManualLaunchRS;
import com.epam.reportportal.base.core.tms.dto.DuplicateTmsManualLaunchRQ;
import com.epam.reportportal.base.core.tms.dto.TmsLaunchTestCaseFilterRQ;
import com.epam.reportportal.base.core.tms.dto.TmsManualLaunchTestPlanRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestPlanRS;
import com.epam.reportportal.base.core.tms.dto.batch.BatchTestCaseOperationResultRS;
import com.epam.reportportal.base.core.tms.mapper.TmsManualLaunchMapper;
import com.epam.reportportal.base.core.user.GetUserHandler;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestCaseExecutionRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.filterable.TmsManualLaunchFilterableRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.LaunchAttribute;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsQuickLaunch;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.projection.TmsTestCaseExecutionStatusCount;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.projection.TmsTestCasePriorityCount;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.reporting.ItemAttributesRQ;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Duplicate launch (US-TMS-LTP-008) and the counts of its filter.
 */
@ExtendWith(MockitoExtension.class)
class TmsManualLaunchServiceImplDuplicateTest {

  private static final long PROJECT_ID = 1L;
  private static final long SOURCE_LAUNCH_ID = 100L;
  private static final long TEST_PLAN_ID = 300L;

  @Mock
  private LaunchRepository launchRepository;
  @Mock
  private TmsManualLaunchFilterableRepository tmsManualLaunchFilterableRepository;
  @Mock
  private TmsManualLaunchMapper tmsManualLaunchMapper;
  @Mock
  private TmsManualLaunchAttributeService tmsManualLaunchAttributeService;
  @Mock
  private TestItemService testItemService;
  @Mock
  private DeleteLaunchHandler deleteLaunchHandler;
  @Mock
  private TestFolderItemServiceImpl testFolderItemService;
  @Mock
  private TmsStepExecutionService tmsStepExecutionService;
  @Mock
  private GetUserHandler getUserHandler;
  @Mock
  private TmsTestPlanService tmsTestPlanService;
  @Mock
  private TmsTestCaseExecutionService tmsTestCaseExecutionService;
  @Mock
  private TmsTestCaseService tmsTestCaseService;
  @Mock
  private RetentionPolicyAttributeHandler retentionPolicyAttributeHandler;
  @Mock
  private PlatformTransactionManager transactionManager;
  @Mock
  private TmsFolderTestCaseResolver tmsFolderTestCaseResolver;
  @Mock
  private TmsTestCaseExecutionRepository tmsTestCaseExecutionRepository;
  @Mock
  private TmsAddTestCasesLimits tmsAddTestCasesLimits;
  @Mock
  private TmsDisplayIdService tmsDisplayIdService;
  @InjectMocks
  private TmsManualLaunchServiceImpl sut;

  private final ReportPortalUser user = mock(ReportPortalUser.class);
  private Launch sourceLaunch;
  private Launch newLaunch;

  @BeforeEach
  void setUp() {
    sut.setTmsTestCaseExecutionService(tmsTestCaseExecutionService);
    sut.setTmsTestCaseService(tmsTestCaseService);
    sut.setTransactionManager(transactionManager);
    lenient().when(tmsAddTestCasesLimits.getLaunchMaxTestCases()).thenReturn(50000);

    sourceLaunch = new Launch();
    sourceLaunch.setId(SOURCE_LAUNCH_ID);
    newLaunch = new Launch();
    newLaunch.setId(101L);
  }

  private void stubSourceLaunch() {
    when(launchRepository.findManualLaunchByIdAndProjectId(SOURCE_LAUNCH_ID, PROJECT_ID))
        .thenReturn(Optional.of(sourceLaunch));
  }

  private BatchTestCaseOperationResultRS stubNewLaunch(List<Long> copiedTestCaseIds) {
    when(tmsManualLaunchMapper.convertFromCreateTmsManualLaunchRQ(eq(PROJECT_ID), eq(user), any()))
        .thenReturn(newLaunch);
    when(launchRepository.save(newLaunch)).thenReturn(newLaunch);
    var result = BatchTestCaseOperationResultRS.builder().totalCount(copiedTestCaseIds.size())
        .successCount(copiedTestCaseIds.size()).build();
    when(tmsTestCaseExecutionService.addTestCasesToLaunch(PROJECT_ID, newLaunch, copiedTestCaseIds))
        .thenReturn(result);
    when(tmsManualLaunchMapper.convertToCreateTmsManualLaunchRS(newLaunch, result))
        .thenReturn(CreateTmsManualLaunchRS.builder().id(101L).build());
    return result;
  }

  private static DuplicateTmsManualLaunchRQ request(TmsLaunchTestCaseFilterRQ filter) {
    return DuplicateTmsManualLaunchRQ.builder()
        .name("Regression (Copy 1)")
        .description("Nightly")
        .attributes(List.of(new ItemAttributesRQ("team", "qa")))
        .testPlan(new TmsManualLaunchTestPlanRQ(TEST_PLAN_ID))
        .testCaseFilter(filter)
        .build();
  }

  @Test
  void duplicateWithoutFilterCopiesEveryTestCaseOfTheLaunchToANewLaunch() {
    stubSourceLaunch();
    when(tmsTestCaseExecutionRepository.findTestCaseIdsByLaunchId(SOURCE_LAUNCH_ID))
        .thenReturn(Set.of(30L, 10L, 20L));
    stubNewLaunch(List.of(10L, 20L, 30L));

    var result = sut.duplicate(PROJECT_ID, user, SOURCE_LAUNCH_ID, request(null));

    assertEquals(101L, result.getId());
    assertEquals(TEST_PLAN_ID, newLaunch.getTestPlanId());
    verify(tmsManualLaunchMapper).convertFromCreateTmsManualLaunchRQ(eq(PROJECT_ID), eq(user),
        argThat(rq -> "Regression (Copy 1)".equals(rq.getName())
            && "Nightly".equals(rq.getDescription())
            && rq.getTestCaseIds() == null && rq.getFolderIds() == null));
    verify(tmsManualLaunchAttributeService).createAttributes(eq(newLaunch), argThat(
        attributes -> attributes.size() == 1));
    verify(tmsTestPlanService).verifyTestPlanExists(PROJECT_ID, TEST_PLAN_ID);
    // the whole test plan is never added in place of the launch's test cases
    verify(tmsTestPlanService, never()).getTestCaseIdsAddedToPlan(anyLong(), any());
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("filters")
  void duplicateWithFilterCopiesOnlyTheMatchingTestCases(String description,
      TmsLaunchTestCaseFilterRQ filter, boolean byStatus, List<String> statuses,
      boolean byPriority, List<String> priorities) {
    stubSourceLaunch();
    when(tmsTestCaseExecutionRepository.findTestCaseIdsByLaunchIdAndFilter(SOURCE_LAUNCH_ID,
        byStatus, statuses, byPriority, priorities)).thenReturn(List.of(20L));
    stubNewLaunch(List.of(20L));

    sut.duplicate(PROJECT_ID, user, SOURCE_LAUNCH_ID, request(filter));

    verify(tmsTestCaseExecutionService).addTestCasesToLaunch(PROJECT_ID, newLaunch, List.of(20L));
  }

  static Stream<Arguments> filters() {
    var failedOrSkipped = List.of(TmsExecutionStatus.FAILED, TmsExecutionStatus.SKIPPED);
    var blockerOrCritical = List.of(TmsTestCasePriority.BLOCKER, TmsTestCasePriority.CRITICAL);
    return Stream.of(
        Arguments.of("status only: an empty priority group does not filter",
            new TmsLaunchTestCaseFilterRQ(failedOrSkipped, List.of()),
            true, List.of("FAILED", "SKIPPED"), false, List.of("")),
        Arguments.of("priority only: an absent status group does not filter",
            new TmsLaunchTestCaseFilterRQ(null, blockerOrCritical),
            false, List.of(""), true, List.of("BLOCKER", "CRITICAL")),
        Arguments.of("status AND priority, repeated values once",
            new TmsLaunchTestCaseFilterRQ(List.of(TmsExecutionStatus.FAILED,
                TmsExecutionStatus.FAILED), blockerOrCritical),
            true, List.of("FAILED"), true, List.of("BLOCKER", "CRITICAL"))
    );
  }

  @Test
  void duplicateWithNothingCheckedCreatesAnEmptyLaunchWithItsTestPlanAndAttributes() {
    stubSourceLaunch();
    stubNewLaunch(List.of());

    sut.duplicate(PROJECT_ID, user, SOURCE_LAUNCH_ID,
        request(new TmsLaunchTestCaseFilterRQ(List.of(), List.of())));

    assertEquals(TEST_PLAN_ID, newLaunch.getTestPlanId());
    verify(tmsManualLaunchAttributeService).createAttributes(eq(newLaunch), any());
    verify(tmsTestCaseExecutionRepository, never()).findTestCaseIdsByLaunchIdAndFilter(anyLong(),
        anyBoolean(), any(), anyBoolean(), any());
    verify(tmsTestPlanService, never()).getTestCaseIdsAddedToPlan(anyLong(), any());
  }

  @Test
  void duplicateWithNewTestPlanCreatesThePlanInTheSameOperation() {
    stubSourceLaunch();
    when(tmsTestCaseExecutionRepository.findTestCaseIdsByLaunchId(SOURCE_LAUNCH_ID))
        .thenReturn(Set.of(10L));
    stubNewLaunch(List.of(10L));
    var createdPlan = new TmsTestPlanRS();
    createdPlan.setId(301L);
    when(tmsTestPlanService.create(eq(PROJECT_ID), any())).thenReturn(createdPlan);
    var rq = request(null);
    rq.setTestPlan(TmsManualLaunchTestPlanRQ.builder().name("Sprint 12").milestoneId(7L).build());

    sut.duplicate(PROJECT_ID, user, SOURCE_LAUNCH_ID, rq);

    assertEquals(301L, newLaunch.getTestPlanId());
    verify(tmsTestPlanService).create(eq(PROJECT_ID),
        argThat(plan -> "Sprint 12".equals(plan.getName()) && plan.getMilestoneId() == 7L));
  }

  @Test
  void duplicateOfQuickLaunchIsRejected() {
    sourceLaunch.setAttributes(Set.of(new LaunchAttribute(TmsQuickLaunch.ATTRIBUTE_KEY,
        TmsQuickLaunch.ATTRIBUTE_VALUE, true)));
    stubSourceLaunch();

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.duplicate(PROJECT_ID, user, SOURCE_LAUNCH_ID, request(null)));

    assertEquals(BAD_REQUEST_ERROR, exception.getErrorType());
    verify(launchRepository, never()).save(any());
  }

  @Test
  void duplicateOfLaunchWithUserAttributeNamedQuickLaunchIsAllowed() {
    sourceLaunch.setAttributes(Set.of(new LaunchAttribute(TmsQuickLaunch.ATTRIBUTE_KEY,
        TmsQuickLaunch.ATTRIBUTE_VALUE, false)));
    stubSourceLaunch();
    when(tmsTestCaseExecutionRepository.findTestCaseIdsByLaunchId(SOURCE_LAUNCH_ID))
        .thenReturn(Set.of());
    stubNewLaunch(List.of());

    assertEquals(101L, sut.duplicate(PROJECT_ID, user, SOURCE_LAUNCH_ID, request(null)).getId());
  }

  @Test
  void duplicateOfUnknownLaunchReturnsNotFound() {
    when(launchRepository.findManualLaunchByIdAndProjectId(SOURCE_LAUNCH_ID, PROJECT_ID))
        .thenReturn(Optional.empty());

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.duplicate(PROJECT_ID, user, SOURCE_LAUNCH_ID, request(null)));

    assertEquals(NOT_FOUND, exception.getErrorType());
    verify(launchRepository, never()).save(any());
  }

  @Test
  void countTestCasesReturnsEveryStatusAndPriorityInOrder() {
    stubSourceLaunch();
    when(tmsTestCaseExecutionRepository.findTestCaseExecutionCountsByLaunchId(SOURCE_LAUNCH_ID))
        .thenReturn(List.of(statusCount("PASSED", 3L), statusCount("FAILED", 1L),
            statusCount("INTERRUPTED", 4L), statusCount(null, 2L)));
    when(tmsTestCaseExecutionRepository.countByLaunchIdGroupByPriority(SOURCE_LAUNCH_ID))
        .thenReturn(List.of(priorityCount("CRITICAL", 2L), priorityCount("MAJOR", 9L)));

    var result = sut.countTestCases(PROJECT_ID, SOURCE_LAUNCH_ID);

    assertEquals(List.of(0L, 0L, 3L, 1L, 0L), List.copyOf(result.getStatuses().values()));
    assertEquals(List.of(TmsExecutionStatus.values()), List.copyOf(result.getStatuses().keySet()));
    assertEquals(List.of(0L, 2L, 0L, 0L, 0L, 0L), List.copyOf(result.getPriorities().values()));
  }

  @Test
  void countTestCasesOfUnknownLaunchReturnsNotFound() {
    when(launchRepository.findManualLaunchByIdAndProjectId(SOURCE_LAUNCH_ID, PROJECT_ID))
        .thenReturn(Optional.empty());

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.countTestCases(PROJECT_ID, SOURCE_LAUNCH_ID));

    assertEquals(NOT_FOUND, exception.getErrorType());
  }

  private static TmsTestCaseExecutionStatusCount statusCount(String status, Long count) {
    return new TmsTestCaseExecutionStatusCount() {
      @Override
      public String getStatus() {
        return status;
      }

      @Override
      public Long getCount() {
        return count;
      }
    };
  }

  private static TmsTestCasePriorityCount priorityCount(String priority, Long count) {
    return new TmsTestCasePriorityCount() {
      @Override
      public String getPriority() {
        return priority;
      }

      @Override
      public Long getCount() {
        return count;
      }
    };
  }
}
