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

package com.epam.reportportal.base.core.launch.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.epam.reportportal.base.ReportPortalUserUtil;
import com.epam.reportportal.base.core.item.impl.SqlStatements;
import com.epam.reportportal.base.core.launch.StartLaunchHandler;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.reporting.ItemAttributesRQ;
import com.epam.reportportal.base.reporting.StartLaunchRQ;
import com.epam.reportportal.base.reporting.StartLaunchRS;
import com.epam.reportportal.base.ws.BaseMvcTest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The number and the approximate duration of a started launch are assigned by insert triggers. They are read back
 * with one statement and must be the stored ones, in the response and for whoever loads the launch afterwards.
 */
class StartLaunchGeneratedValuesTest extends BaseMvcTest {

  private static final long PROJECT_ID = 1L;
  private static final String NAME = "generated values launch";

  @Autowired
  private StartLaunchHandler startLaunchHandler;

  @Autowired
  private LaunchRepository launchRepository;

  @Autowired
  private JdbcTemplate jdbcTemplate;

  @PersistenceContext
  private EntityManager entityManager;

  private final ReportPortalUser user = ReportPortalUserUtil.getRpUser("superadmin", UserRole.ADMINISTRATOR,
      OrganizationRole.MANAGER, ProjectRole.EDITOR, PROJECT_ID);
  private final MembershipDetails membership = MembershipDetails.builder().withProjectId(PROJECT_ID)
      .withOrgId(1L).withOrgRole(OrganizationRole.MANAGER).withProjectRole(ProjectRole.EDITOR).build();

  @Test
  void responseHasNumberAssignedByDatabase() {
    StartLaunchRS first = startLaunchHandler.startLaunch(user, membership, request());
    StartLaunchRS second = startLaunchHandler.startLaunch(user, membership, request());

    assertEquals(storedNumber(first.getId()), first.getNumber());
    assertEquals(storedNumber(second.getId()), second.getNumber());
    assertEquals(first.getNumber() + 1, second.getNumber());
  }

  @Test
  void startedLaunchIsNotReadBackWithItsAttributes() {
    List<String> statements;
    try (SqlStatements sql = SqlStatements.capture()) {
      startLaunchHandler.startLaunch(user, membership, request());
      entityManager.flush();
      statements = sql.list();
    }

    assertThat(statements).as("%s", statements).filteredOn(s -> s.startsWith("insert into launch ")).hasSize(1);
    assertThat(statements).filteredOn(s -> s.startsWith("insert into launch_attribute "))
        .hasSizeGreaterThanOrEqualTo(2);
    // the number and the approximate duration
    assertThat(statements).filteredOn(s -> s.startsWith("select") && s.contains("from launch l1_0")).hasSize(1);
    assertThat(statements).filteredOn(s -> s.startsWith("select") && s.contains("launch_attribute")).isEmpty();
    assertThat(statements).filteredOn(s -> s.startsWith("update launch ")).isEmpty();
  }

  /**
   * The launch loaded later in the same transaction has the generated values, and an update of it keeps them.
   */
  @Test
  void launchLoadedAfterStartHasGeneratedValuesAndKeepsThemOnUpdate() {
    jdbcTemplate.update("INSERT INTO launch (uuid, project_id, user_id, name, start_time, end_time, last_modified,"
        + " mode, status) VALUES ('generated-values-finished', ?, 1, ?, now() - interval '10 seconds', now(), now(),"
        + " 'DEFAULT', 'PASSED')", PROJECT_ID, NAME);

    StartLaunchRS started = startLaunchHandler.startLaunch(user, membership, request());

    Launch launch = launchRepository.findByUuid(started.getId()).orElseThrow();
    assertEquals(started.getNumber(), launch.getNumber());
    assertEquals(2L, launch.getNumber());
    assertThat(launch.getApproximateDuration()).isBetween(9.9, 10.1);
    assertThat(launch.getAttributes()).hasSizeGreaterThanOrEqualTo(2);

    launch.setDescription("updated");
    entityManager.flush();

    assertEquals(started.getNumber(), storedNumber(started.getId()));
    assertThat(jdbcTemplate.queryForObject("SELECT approximate_duration FROM launch WHERE uuid = ?", Double.class,
        started.getId())).isBetween(9.9, 10.1);
    assertEquals("updated", jdbcTemplate.queryForObject("SELECT description FROM launch WHERE uuid = ?",
        String.class, started.getId()));
  }

  private StartLaunchRQ request() {
    StartLaunchRQ rq = new StartLaunchRQ();
    rq.setName(NAME);
    rq.setStartTime(Instant.now().truncatedTo(ChronoUnit.MILLIS));
    rq.setAttributes(Set.of(new ItemAttributesRQ("build", "42"), new ItemAttributesRQ("env", "test")));
    return rq;
  }

  private Long storedNumber(String launchUuid) {
    return jdbcTemplate.queryForObject("SELECT number FROM launch WHERE uuid = ?", Long.class, launchUuid);
  }
}
