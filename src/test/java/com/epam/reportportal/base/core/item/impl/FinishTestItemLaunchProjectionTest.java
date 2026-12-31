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

package com.epam.reportportal.base.core.item.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.epam.reportportal.base.ReportPortalUserUtil;
import com.epam.reportportal.base.core.item.FinishTestItemHandler;
import com.epam.reportportal.base.core.item.StartTestItemHandler;
import com.epam.reportportal.base.core.launch.StartLaunchHandler;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.reporting.FinishTestItemRQ;
import com.epam.reportportal.base.reporting.StartLaunchRQ;
import com.epam.reportportal.base.reporting.StartTestItemRQ;
import com.epam.reportportal.base.ws.BaseMvcTest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The finish of an item reads the launch as a projection and loads the launch entity only when it may write it.
 */
class FinishTestItemLaunchProjectionTest extends BaseMvcTest {

  private static final long PROJECT_ID = 1L;
  private static final Instant START = Instant.now().truncatedTo(ChronoUnit.MILLIS);
  private static final String LAUNCH_ENTITY_QUERY = "from launch l1_0";
  private static final String LAUNCH_PROJECTION_QUERY = "from launch where";

  @Autowired
  private StartLaunchHandler startLaunchHandler;

  @Autowired
  private StartTestItemHandler startTestItemHandler;

  @Autowired
  private FinishTestItemHandler finishTestItemHandler;

  @Autowired
  private JdbcTemplate jdbcTemplate;

  @PersistenceContext
  private EntityManager entityManager;

  private final ReportPortalUser user = ReportPortalUserUtil.getRpUser("superadmin", UserRole.ADMINISTRATOR,
      OrganizationRole.MANAGER, ProjectRole.EDITOR, PROJECT_ID);
  private final MembershipDetails membership = MembershipDetails.builder().withProjectId(PROJECT_ID)
      .withOrgId(1L).withOrgRole(OrganizationRole.MANAGER).withProjectRole(ProjectRole.EDITOR).build();

  private String launchUuid;
  private String suite;
  private String step;

  @BeforeEach
  void startItems() {
    StartLaunchRQ rq = new StartLaunchRQ();
    rq.setName("finish projection launch");
    rq.setStartTime(START);
    launchUuid = startLaunchHandler.startLaunch(user, membership, rq).getId();
    suite = startTestItemHandler.startRootItem(user, membership, startRq("SUITE")).getId();
    step = startTestItemHandler.startChildItem(user, membership, startRq("STEP"), suite).getId();
    entityManager.flush();
    entityManager.clear();
  }

  @Test
  void finishInLaunchInProgressReadsOneLaunchRowAndNoLaunchEntity() {
    List<String> statements;
    try (SqlStatements sql = SqlStatements.capture()) {
      finishTestItemHandler.finishTestItem(user, membership, step, finishRq("PASSED"));
      entityManager.flush();
      statements = sql.list();
    }

    assertThat(statements).as("%s", statements).filteredOn(s -> s.contains(LAUNCH_PROJECTION_QUERY)).hasSize(1);
    assertThat(statements).filteredOn(s -> s.contains(LAUNCH_ENTITY_QUERY) || s.contains("launch_attribute"))
        .isEmpty();
    assertEquals("PASSED", statusOf(step));
    assertEquals("IN_PROGRESS", launchStatus());
  }

  @Test
  void finishInLaunchThatIsNotInProgressLoadsLaunchEntityBeforeTheLock() {
    jdbcTemplate.update("UPDATE launch SET status = 'INTERRUPTED' WHERE uuid = ?", launchUuid);

    List<String> statements;
    try (SqlStatements sql = SqlStatements.capture()) {
      finishTestItemHandler.finishTestItem(user, membership, step, finishRq("PASSED"));
      entityManager.flush();
      statements = sql.list();
    }

    int launchEntityQuery = indexOf(statements, LAUNCH_ENTITY_QUERY);
    int lock = indexOf(statements, "pg_advisory_xact_lock");
    assertThat(launchEntityQuery).as("%s", statements).isNotNegative().isLessThan(lock);
    assertEquals("PASSED", statusOf(step));
  }

  @Test
  void finishInLaunchOfAnotherProjectIsDenied() {
    ReportPortalUser member = ReportPortalUserUtil.getRpUser("member", UserRole.USER, OrganizationRole.MEMBER,
        ProjectRole.EDITOR, 2L);
    MembershipDetails anotherProject = MembershipDetails.builder().withProjectId(2L).withOrgId(1L)
        .withOrgRole(OrganizationRole.MEMBER).withProjectRole(ProjectRole.EDITOR).build();

    List<String> statements;
    try (SqlStatements sql = SqlStatements.capture()) {
      ReportPortalException exception = assertThrows(ReportPortalException.class,
          () -> finishTestItemHandler.finishTestItem(member, anotherProject, step, finishRq("PASSED")));
      assertEquals(ErrorType.ACCESS_DENIED, exception.getErrorType());
      statements = sql.list();
    }

    assertThat(statements).filteredOn(s -> s.contains("pg_advisory_xact_lock")).isEmpty();
    entityManager.clear();
    assertEquals("IN_PROGRESS", statusOf(step));
  }

  private StartTestItemRQ startRq(String type) {
    StartTestItemRQ rq = new StartTestItemRQ();
    rq.setLaunchUuid(launchUuid);
    rq.setName(type.toLowerCase());
    rq.setType(type);
    rq.setStartTime(START);
    return rq;
  }

  private FinishTestItemRQ finishRq(String status) {
    FinishTestItemRQ rq = new FinishTestItemRQ();
    rq.setLaunchUuid(launchUuid);
    rq.setStatus(status);
    rq.setEndTime(START.plusSeconds(1));
    return rq;
  }

  private static int indexOf(List<String> statements, String text) {
    for (int i = 0; i < statements.size(); i++) {
      if (statements.get(i).contains(text)) {
        return i;
      }
    }
    return -1;
  }

  private String statusOf(String itemUuid) {
    return jdbcTemplate.queryForObject("SELECT CAST(tir.status AS varchar) FROM test_item ti"
        + " JOIN test_item_results tir ON tir.result_id = ti.item_id WHERE ti.uuid = ?", String.class, itemUuid);
  }

  private String launchStatus() {
    return jdbcTemplate.queryForObject("SELECT CAST(status AS varchar) FROM launch WHERE uuid = ?", String.class,
        launchUuid);
  }
}
