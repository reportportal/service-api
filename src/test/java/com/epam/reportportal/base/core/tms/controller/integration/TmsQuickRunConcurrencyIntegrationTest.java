package com.epam.reportportal.base.core.tms.controller.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.epam.reportportal.base.ReportPortalUserUtil;
import com.epam.reportportal.base.core.tms.dto.TmsQuickRunRS;
import com.epam.reportportal.base.core.tms.service.TmsQuickLaunchService;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsQuickLaunch;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.ws.BaseMvcTest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.jdbc.Sql.ExecutionPhase;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Concurrent Quick Runs of one test plan (double click, two Editors at once) must end in one Quick
 * launch with one execution per test case. Each request runs in its own committed transaction, so
 * this test runs without the test-managed transaction and uses committed data of its own.
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Sql("/db/tms/tms-manual-launch/tms-quick-run-concurrency-fill.sql")
@Sql(scripts = "/db/tms/tms-manual-launch/tms-quick-run-concurrency-clean.sql",
    executionPhase = ExecutionPhase.AFTER_TEST_METHOD)
class TmsQuickRunConcurrencyIntegrationTest extends BaseMvcTest {

  private static final long PROJECT_ID = 1L;
  private static final long TEST_PLAN_ID = 9900L;
  private static final List<Long> TEST_CASE_IDS = List.of(9900L, 9900L, 9901L, 9901L, 9900L, 9901L);

  @Autowired
  private TmsQuickLaunchService tmsQuickLaunchService;

  @Autowired
  private LaunchRepository launchRepository;

  @Test
  void concurrentQuickRuns_ShouldCreateOneQuickLaunchWithOneExecutionPerTestCase()
      throws Exception {
    var user = ReportPortalUserUtil.getRpUser("superadmin", UserRole.ADMINISTRATOR,
        OrganizationRole.MANAGER, ProjectRole.EDITOR, PROJECT_ID);
    var membershipDetails = MembershipDetails.builder().withProjectId(PROJECT_ID).build();
    var start = new CountDownLatch(1);
    var executor = Executors.newFixedThreadPool(TEST_CASE_IDS.size());
    var futures = new ArrayList<Future<TmsQuickRunRS>>();
    try {
      for (var testCaseId : TEST_CASE_IDS) {
        Callable<TmsQuickRunRS> quickRun = () -> {
          start.await();
          return tmsQuickLaunchService.quickRun(membershipDetails, user, TEST_PLAN_ID, testCaseId);
        };
        futures.add(executor.submit(quickRun));
      }
      start.countDown();

      var results = new ArrayList<TmsQuickRunRS>();
      for (var future : futures) {
        results.add(future.get(60, TimeUnit.SECONDS));
      }

      assertThat(launchRepository.findManualLaunchesByTestPlanIdAndSystemAttributeKey(PROJECT_ID,
          TEST_PLAN_ID, TmsQuickLaunch.ATTRIBUTE_KEY)).hasSize(1);
      assertThat(results).extracting(TmsQuickRunRS::getLaunchId).containsOnly(
          results.getFirst().getLaunchId());
      assertThat(results).filteredOn(TmsQuickRunRS::getLaunchCreated).hasSize(1);
      assertThat(results).extracting(TmsQuickRunRS::getExecutionStatus).containsOnly("IN_PROGRESS");
      assertThat(results.stream().map(TmsQuickRunRS::getExecutionId).distinct()).hasSize(2);
    } finally {
      executor.shutdownNow();
    }
  }
}
