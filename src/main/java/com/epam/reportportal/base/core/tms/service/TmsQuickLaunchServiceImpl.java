package com.epam.reportportal.base.core.tms.service;

import static com.epam.reportportal.base.infrastructure.model.ValidationConstraints.MAX_LAUNCH_NAME_LENGTH;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.NOT_FOUND;

import com.epam.reportportal.base.core.tms.dto.CreateTmsManualLaunchRQ;
import com.epam.reportportal.base.core.tms.dto.TmsManualLaunchTestPlanRQ;
import com.epam.reportportal.base.core.tms.dto.TmsQuickRunRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionRQ;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestCaseExecutionRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestPlanRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestPlanTestCaseRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsQuickLaunch;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCaseExecution;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.reporting.ItemAttributesRQ;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Quick Run of a test case from a test plan. The Quick launch of a test plan is a manual launch
 * linked to the test plan and marked with the {@link TmsQuickLaunch} system attribute.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TmsQuickLaunchServiceImpl implements TmsQuickLaunchService {

  private static final String TEST_PLAN_NOT_FOUND = "Test Plan with id: %d for project: %d";
  private static final String TEST_CASE_NOT_IN_TEST_PLAN =
      "Test Case with id: %d for projectId: %d in test plan: %d";

  private final TmsTestPlanRepository tmsTestPlanRepository;
  private final TmsTestPlanTestCaseRepository tmsTestPlanTestCaseRepository;
  private final TmsTestCaseExecutionRepository tmsTestCaseExecutionRepository;
  private final LaunchRepository launchRepository;
  private final TmsTestPlanService tmsTestPlanService;
  private final TmsManualLaunchService tmsManualLaunchService;
  private final TmsManualLaunchAttributeService tmsManualLaunchAttributeService;
  private final TmsTestCaseExecutionService tmsTestCaseExecutionService;

  @Override
  @Transactional
  public TmsQuickRunRS quickRun(MembershipDetails membershipDetails, ReportPortalUser user,
      Long testPlanId, Long testCaseId) {
    var projectId = membershipDetails.getProjectId();

    // The lock comes first: the requests for one test plan run one after another, so the second
    // one sees the Quick launch and the execution created by the first.
    tmsTestPlanRepository.lockByIdAndProjectId(testPlanId, projectId)
        .orElseThrow(() -> new ReportPortalException(
            NOT_FOUND, TEST_PLAN_NOT_FOUND.formatted(testPlanId, projectId)));

    if (!tmsTestPlanTestCaseRepository.existsByTestPlanIdAndTestCaseId(testPlanId, testCaseId)) {
      throw new ReportPortalException(
          NOT_FOUND, TEST_CASE_NOT_IN_TEST_PLAN.formatted(testCaseId, projectId, testPlanId));
    }

    var existingLaunch = launchRepository
        .findManualLaunchesByTestPlanIdAndSystemAttributeKey(projectId, testPlanId,
            TmsQuickLaunch.ATTRIBUTE_KEY)
        .stream()
        .findFirst();

    Launch launch;
    if (existingLaunch.isPresent()) {
      launch = existingLaunch.get();
      if (!tmsTestCaseExecutionService.isTestCaseInLaunch(testCaseId, launch.getId())) {
        tmsTestCaseExecutionService.addTestCaseToLaunch(projectId, launch, testCaseId);
      }
    } else {
      launch = createQuickLaunch(projectId, user, testPlanId, testCaseId);
    }

    var execution = findExecution(launch.getId(), testCaseId);
    var status = execution.getTestItem().getItemResults().getStatus();
    if (status == StatusEnum.TO_RUN) {
      status = StatusEnum.valueOf(tmsTestCaseExecutionService.patch(membershipDetails, user,
          execution.getId(), launch.getId(),
          TmsTestCaseExecutionRQ.builder().status(StatusEnum.IN_PROGRESS.name()).build()
      ).getExecutionStatus());
    }

    log.debug("Quick Run of test case: {} from test plan: {} in launch: {}, status: {}",
        testCaseId, testPlanId, launch.getId(), status);

    return TmsQuickRunRS.builder()
        .launchId(launch.getId())
        .launchName(launch.getName())
        .launchCreated(existingLaunch.isEmpty())
        .testCaseId(testCaseId)
        .executionId(execution.getId())
        .executionStatus(status.name())
        .build();
  }

  /**
   * Creates the Quick launch of the test plan with the test case in it, then marks it with the
   * system attribute. The marker is added here and not through the request, because the manual
   * launch create drops it from client requests.
   */
  private Launch createQuickLaunch(Long projectId, ReportPortalUser user, Long testPlanId,
      Long testCaseId) {
    var testPlan = tmsTestPlanService.getEntityById(projectId, testPlanId);
    var request = CreateTmsManualLaunchRQ.builder()
        .name(TmsQuickLaunch.buildName(testPlan.getName(), MAX_LAUNCH_NAME_LENGTH))
        .testPlan(TmsManualLaunchTestPlanRQ.builder().id(testPlanId).build())
        .testCaseIds(List.of(testCaseId))
        .build();

    var launchId = tmsManualLaunchService.create(projectId, user, request).getId();
    var launch = launchRepository.findById(launchId).orElseThrow(() -> new ReportPortalException(
        NOT_FOUND, "Launch with id: %d".formatted(launchId)));
    tmsManualLaunchAttributeService.createAttributes(launch, List.of(
        new ItemAttributesRQ(TmsQuickLaunch.ATTRIBUTE_KEY, TmsQuickLaunch.ATTRIBUTE_VALUE, true)));

    log.debug("Created Quick launch: {} for test plan: {}", launchId, testPlanId);
    return launch;
  }

  private TmsTestCaseExecution findExecution(Long launchId, Long testCaseId) {
    return tmsTestCaseExecutionRepository.findAllByLaunchIdAndTestCaseId(launchId, testCaseId)
        .stream()
        .findFirst()
        .orElseThrow(() -> new ReportPortalException(NOT_FOUND,
            "Test Case execution of test case: %d in launch: %d".formatted(testCaseId, launchId)));
  }
}
