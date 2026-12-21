package com.epam.reportportal.base.core.tms.service;

import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.NOT_FOUND;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.core.tms.dto.CreateTmsManualLaunchRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionRS;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestCaseExecutionRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestPlanRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestPlanTestCaseRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItemResults;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.LaunchAttribute;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsQuickLaunch;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCaseExecution;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestPlan;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.reporting.ItemAttributesRQ;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class TmsQuickLaunchServiceImplTest {

  private static final long PROJECT_ID = 1L;
  private static final long TEST_PLAN_ID = 10L;
  private static final long TEST_CASE_ID = 20L;
  private static final long LAUNCH_ID = 30L;
  private static final long EXECUTION_ID = 40L;
  private static final String TEST_PLAN_NAME = "Sprint 25";
  private static final String QUICK_LAUNCH_NAME = "Quick launch for Sprint 25";

  @Mock
  private TmsTestPlanRepository tmsTestPlanRepository;
  @Mock
  private TmsTestPlanTestCaseRepository tmsTestPlanTestCaseRepository;
  @Mock
  private TmsTestCaseExecutionRepository tmsTestCaseExecutionRepository;
  @Mock
  private LaunchRepository launchRepository;
  @Mock
  private TmsTestPlanService tmsTestPlanService;
  @Mock
  private TmsManualLaunchService tmsManualLaunchService;
  @Mock
  private TmsManualLaunchAttributeService tmsManualLaunchAttributeService;
  @Mock
  private TmsTestCaseExecutionService tmsTestCaseExecutionService;
  @Mock
  private ReportPortalUser user;
  @InjectMocks
  private TmsQuickLaunchServiceImpl sut;

  private MembershipDetails membershipDetails;
  private Launch launch;

  @BeforeEach
  void setUp() {
    membershipDetails = MembershipDetails.builder().withProjectId(PROJECT_ID).build();
    launch = new Launch(LAUNCH_ID);
    launch.setName(QUICK_LAUNCH_NAME);
  }

  // ---------------------------------------------------------------------------------------------
  // Helpers
  // ---------------------------------------------------------------------------------------------

  private void givenTestCaseInLockedPlan() {
    when(tmsTestPlanRepository.lockByIdAndProjectId(TEST_PLAN_ID, PROJECT_ID))
        .thenReturn(Optional.of(TEST_PLAN_ID));
    when(tmsTestPlanTestCaseRepository.existsByTestPlanIdAndTestCaseId(TEST_PLAN_ID, TEST_CASE_ID))
        .thenReturn(true);
  }

  private void givenQuickLaunch(boolean exists) {
    when(launchRepository.findManualLaunchesByTestPlanIdAndSystemAttributeKey(PROJECT_ID,
        TEST_PLAN_ID, TmsQuickLaunch.ATTRIBUTE_KEY))
        .thenReturn(exists ? List.of(launch) : List.of());
  }

  private void givenExecution(StatusEnum status) {
    var results = new TestItemResults();
    results.setStatus(status);
    var testItem = new TestItem();
    testItem.setItemResults(results);
    var execution = new TmsTestCaseExecution();
    execution.setId(EXECUTION_ID);
    execution.setTestItem(testItem);
    when(tmsTestCaseExecutionRepository.findAllByLaunchIdAndTestCaseId(LAUNCH_ID, TEST_CASE_ID))
        .thenReturn(List.of(execution));
  }

  private void givenStartedOnPatch() {
    when(tmsTestCaseExecutionService.patch(eq(membershipDetails), eq(user), eq(EXECUTION_ID),
        eq(LAUNCH_ID), any(TmsTestCaseExecutionRQ.class)))
        .thenReturn(TmsTestCaseExecutionRS.builder()
            .executionStatus(StatusEnum.IN_PROGRESS.name()).build());
  }

  private void verifyStarted() {
    verify(tmsTestCaseExecutionService).patch(membershipDetails, user, EXECUTION_ID, LAUNCH_ID,
        TmsTestCaseExecutionRQ.builder().status(StatusEnum.IN_PROGRESS.name()).build());
  }

  private void verifyResult(boolean launchCreated, StatusEnum status) {
    var result = sut.quickRun(membershipDetails, user, TEST_PLAN_ID, TEST_CASE_ID);

    assertEquals(LAUNCH_ID, result.getLaunchId());
    assertEquals(QUICK_LAUNCH_NAME, result.getLaunchName());
    assertEquals(launchCreated, result.getLaunchCreated());
    assertEquals(TEST_CASE_ID, result.getTestCaseId());
    assertEquals(EXECUTION_ID, result.getExecutionId());
    assertEquals(status.name(), result.getExecutionStatus());
  }

  // ---------------------------------------------------------------------------------------------
  // Tests
  // ---------------------------------------------------------------------------------------------

  @Test
  void quickRun_WhenPlanHasNoQuickLaunch_ShouldCreateMarkedLaunchWithTestCaseInProgress() {
    givenTestCaseInLockedPlan();
    givenQuickLaunch(false);
    var testPlan = new TmsTestPlan();
    testPlan.setName(TEST_PLAN_NAME);
    when(tmsTestPlanService.getEntityById(PROJECT_ID, TEST_PLAN_ID)).thenReturn(testPlan);
    when(tmsManualLaunchService.create(eq(PROJECT_ID), eq(user), any()))
        .thenReturn(CreateTmsManualLaunchRS.builder().id(LAUNCH_ID).build());
    when(launchRepository.findById(LAUNCH_ID)).thenReturn(Optional.of(launch));
    givenExecution(StatusEnum.TO_RUN);
    givenStartedOnPatch();

    verifyResult(true, StatusEnum.IN_PROGRESS);

    verify(tmsManualLaunchService).create(eq(PROJECT_ID), eq(user), argThat(rq ->
        QUICK_LAUNCH_NAME.equals(rq.getName())
            && TEST_PLAN_ID == rq.getTestPlan().getId()
            && List.of(TEST_CASE_ID).equals(rq.getTestCaseIds())));
    verify(tmsManualLaunchAttributeService).createAttributes(launch, List.of(
        new ItemAttributesRQ(TmsQuickLaunch.ATTRIBUTE_KEY, TmsQuickLaunch.ATTRIBUTE_VALUE, true)));
    verify(tmsTestCaseExecutionService, never()).addTestCaseToLaunch(anyLong(), any(), any());
    verifyStarted();
  }

  @Test
  void quickRun_WhenTestCaseIsNotInQuickLaunch_ShouldAddItToExistingLaunch() {
    givenTestCaseInLockedPlan();
    givenQuickLaunch(true);
    when(tmsTestCaseExecutionService.isTestCaseInLaunch(TEST_CASE_ID, LAUNCH_ID)).thenReturn(false);
    givenExecution(StatusEnum.TO_RUN);
    givenStartedOnPatch();

    verifyResult(false, StatusEnum.IN_PROGRESS);

    verify(tmsTestCaseExecutionService).addTestCaseToLaunch(PROJECT_ID, launch, TEST_CASE_ID);
    verify(tmsManualLaunchService, never()).create(anyLong(), any(), any());
    verifyStarted();
  }

  @Test
  void quickRun_WhenExecutionIsToRun_ShouldSetItInProgress() {
    givenTestCaseInLockedPlan();
    givenQuickLaunch(true);
    when(tmsTestCaseExecutionService.isTestCaseInLaunch(TEST_CASE_ID, LAUNCH_ID)).thenReturn(true);
    givenExecution(StatusEnum.TO_RUN);
    givenStartedOnPatch();

    verifyResult(false, StatusEnum.IN_PROGRESS);

    verify(tmsTestCaseExecutionService, never()).addTestCaseToLaunch(anyLong(), any(), any());
    verifyStarted();
  }

  @ParameterizedTest
  @EnumSource(value = StatusEnum.class, names = {"IN_PROGRESS", "PASSED", "FAILED", "SKIPPED"})
  void quickRun_WhenExecutionIsInProgressOrHasResult_ShouldNotChangeIt(StatusEnum status) {
    givenTestCaseInLockedPlan();
    givenQuickLaunch(true);
    when(tmsTestCaseExecutionService.isTestCaseInLaunch(TEST_CASE_ID, LAUNCH_ID)).thenReturn(true);
    givenExecution(status);

    verifyResult(false, status);

    verify(tmsTestCaseExecutionService, never()).patch(any(), any(), any(), any(), any());
    verify(tmsTestCaseExecutionService, never()).addTestCaseToLaunch(anyLong(), any(), any());
  }

  @Test
  void quickRun_WhenTestPlanIsNotInProject_ShouldThrowNotFound() {
    when(tmsTestPlanRepository.lockByIdAndProjectId(TEST_PLAN_ID, PROJECT_ID))
        .thenReturn(Optional.empty());

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.quickRun(membershipDetails, user, TEST_PLAN_ID, TEST_CASE_ID));

    assertEquals(NOT_FOUND, exception.getErrorType());
    verifyNoInteractions(launchRepository, tmsManualLaunchService, tmsTestCaseExecutionService);
  }

  @Test
  void quickRun_WhenTestCaseIsNotInTestPlan_ShouldThrowNotFound() {
    when(tmsTestPlanRepository.lockByIdAndProjectId(TEST_PLAN_ID, PROJECT_ID))
        .thenReturn(Optional.of(TEST_PLAN_ID));
    when(tmsTestPlanTestCaseRepository.existsByTestPlanIdAndTestCaseId(TEST_PLAN_ID, TEST_CASE_ID))
        .thenReturn(false);

    var exception = assertThrows(ReportPortalException.class,
        () -> sut.quickRun(membershipDetails, user, TEST_PLAN_ID, TEST_CASE_ID));

    assertEquals(NOT_FOUND, exception.getErrorType());
    verifyNoInteractions(launchRepository, tmsManualLaunchService, tmsTestCaseExecutionService);
  }

  @Test
  void buildName_ShouldCutLongTestPlanNameToMaxLength() {
    var name = TmsQuickLaunch.buildName("x".repeat(300), 256);

    assertEquals(256, name.length());
    assertTrue(name.startsWith(TmsQuickLaunch.NAME_PREFIX));
    assertEquals(QUICK_LAUNCH_NAME, TmsQuickLaunch.buildName(TEST_PLAN_NAME, 256));
  }

  @Test
  void isQuickLaunch_ShouldNeedSystemAttributeWithTheKey() {
    var userAttributeLaunch = new Launch(1L);
    userAttributeLaunch.setAttributes(List.of(new LaunchAttribute(TmsQuickLaunch.ATTRIBUTE_KEY,
        TmsQuickLaunch.ATTRIBUTE_VALUE, false)));
    var quickLaunch = new Launch(2L);
    quickLaunch.setAttributes(List.of(new LaunchAttribute(TmsQuickLaunch.ATTRIBUTE_KEY,
        TmsQuickLaunch.ATTRIBUTE_VALUE, true)));

    assertFalse(TmsQuickLaunch.isQuickLaunch(null));
    assertFalse(TmsQuickLaunch.isQuickLaunch(new Launch(3L)));
    assertFalse(TmsQuickLaunch.isQuickLaunch(userAttributeLaunch));
    assertTrue(TmsQuickLaunch.isQuickLaunch(quickLaunch));
  }
}
