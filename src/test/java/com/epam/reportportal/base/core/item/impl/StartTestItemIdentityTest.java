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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.epam.reportportal.base.ReportPortalUserUtil;
import com.epam.reportportal.base.core.item.StartTestItemHandler;
import com.epam.reportportal.base.core.item.identity.IdentityUtil;
import com.epam.reportportal.base.core.item.identity.TestCaseHashGenerator;
import com.epam.reportportal.base.core.item.identity.UniqueIdGenerator;
import com.epam.reportportal.base.core.launch.StartLaunchHandler;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.TestItemRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.reporting.ParameterResource;
import com.epam.reportportal.base.reporting.StartLaunchRQ;
import com.epam.reportportal.base.reporting.StartTestItemRQ;
import com.epam.reportportal.base.ws.BaseMvcTest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The unique id and the test case hash of a started item are calculated before the item is inserted, from the names
 * of its ancestors read without loading them. They must stay exactly what the generators give for the stored item
 * when they load the ancestors themselves, as they did before: retries, reruns and the history match items by these
 * values.
 */
class StartTestItemIdentityTest extends BaseMvcTest {

  private static final long PROJECT_ID = 1L;
  private static final int MAX_DEPTH = 5;
  private static final Instant START = Instant.now().truncatedTo(ChronoUnit.MILLIS);

  @Autowired
  private StartLaunchHandler startLaunchHandler;

  @Autowired
  private StartTestItemHandler startTestItemHandler;

  @Autowired
  private UniqueIdGenerator uniqueIdGenerator;

  @Autowired
  private TestCaseHashGenerator testCaseHashGenerator;

  @Autowired
  private TestItemRepository testItemRepository;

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

  private String launchUuid;

  @BeforeEach
  void startLaunch() {
    StartLaunchRQ rq = new StartLaunchRQ();
    rq.setName("identity launch");
    rq.setStartTime(START);
    launchUuid = startLaunchHandler.startLaunch(user, membership, rq).getId();
  }

  @Test
  void identityEqualsWhatGeneratorsGiveForStoredItem() {
    // the chain suite -> test -> step -> nested step: the parents of the items started below
    List<String> chain = new ArrayList<>();
    chain.add(start(null, "SUITE", rq -> rq.setName("suite")));
    // an empty name: skipped by the hash, kept by the unique id
    chain.add(start(chain.get(0), "TEST", rq -> rq.setName(" ")));
    chain.add(start(chain.get(1), "STEP", rq -> rq.setName("step with a name that is removed")));
    chain.add(start(chain.get(2), "STEP", rq -> {
      rq.setName("nested");
      rq.setHasStats(false);
    }));
    entityManager.flush();
    entityManager.clear();
    assertIdentityIsWhatGeneratorsGive(chain);
    // an item without a name can only come from old data
    jdbcTemplate.update("UPDATE test_item SET name = NULL WHERE uuid = ?", chain.get(2));
    entityManager.clear();

    List<String> started = new ArrayList<>();
    for (int depth = 1; depth <= MAX_DEPTH; depth++) {
      String parent = depth == 1 ? null : chain.get(depth - 2);
      String type = depth == 1 ? "SUITE" : "STEP";
      // only a nested step may be started under a nested step
      final boolean hasStats = depth < MAX_DEPTH;
      for (boolean withParameters : List.of(false, true)) {
        final int level = depth;
        started.add(start(parent, type, rq -> {
          rq.setName("plain " + level);
          rq.setHasStats(hasStats);
          addParameters(rq, withParameters);
        }));
        started.add(start(parent, type, rq -> {
          rq.setName("code ref " + level);
          rq.setHasStats(hasStats);
          rq.setCodeRef("com.example.Test.method" + level);
          addParameters(rq, withParameters);
        }));
        started.add(start(parent, type, rq -> {
          rq.setName("test case id " + level);
          rq.setHasStats(hasStats);
          rq.setTestCaseId("case-" + level + "-" + withParameters);
          addParameters(rq, withParameters);
        }));
      }
    }
    entityManager.flush();
    entityManager.clear();

    assertThat(started).hasSize(MAX_DEPTH * 6);
    assertIdentityIsWhatGeneratorsGive(started);
  }

  /**
   * Compares the stored unique id, test case hash and path of the items with what the generators calculate from the
   * stored items, loading the ancestors themselves.
   */
  private void assertIdentityIsWhatGeneratorsGive(List<String> itemUuids) {
    Launch launch = launchRepository.findByUuid(launchUuid).orElseThrow();
    for (String uuid : itemUuids) {
      TestItem item = testItemRepository.findByUuid(uuid).orElseThrow();
      List<Long> parentIds = IdentityUtil.getParentIds(item);
      assertEquals(uniqueIdGenerator.generate(item, parentIds, launch), item.getUniqueId(),
          "unique id of '" + item.getName() + "' " + item.getPath());
      if (item.getTestCaseId() == null) {
        assertEquals(testCaseHashGenerator.generate(item, parentIds, PROJECT_ID), item.getTestCaseHash(),
            "test case hash of '" + item.getName() + "' " + item.getPath());
      } else {
        assertEquals(item.getTestCaseId().hashCode(), item.getTestCaseHash());
      }
      String parentPath = item.getParentId() == null ? null
          : testItemRepository.findById(item.getParentId()).orElseThrow().getPath();
      assertEquals(parentPath == null ? String.valueOf(item.getItemId()) : parentPath + "." + item.getItemId(),
          item.getPath());
    }
  }

  @Test
  void identityFromRequestIsKept() {
    String suite = start(null, "SUITE", rq -> rq.setName("suite"));
    String step = start(suite, "STEP", rq -> {
      rq.setName("step");
      rq.setUniqueId("auto:provided");
      rq.setTestCaseId("provided case");
    });
    entityManager.flush();
    entityManager.clear();

    TestItem item = testItemRepository.findByUuid(step).orElseThrow();
    assertEquals("auto:provided", item.getUniqueId());
    assertEquals("provided case", item.getTestCaseId());
    assertEquals("provided case".hashCode(), item.getTestCaseHash());
  }

  /**
   * A child of the third level: the launch and the names above the parent are read with one statement each, the new
   * row is inserted with its unique id and hash and updated once, for the path.
   */
  @Test
  void childStartReadsNoEntityGraphsAndUpdatesNewRowOnce() {
    String suite = start(null, "SUITE", rq -> rq.setName("suite"));
    String test = start(suite, "TEST", rq -> rq.setName("test"));
    start(test, "STEP", rq -> rq.setName("first step"));
    entityManager.flush();
    entityManager.clear();

    String step;
    List<String> statements;
    try (SqlStatements sql = SqlStatements.capture()) {
      step = start(test, "STEP", rq -> rq.setName("second step"));
      entityManager.flush();
      statements = sql.list();
    }

    assertThat(statements).as("%s", statements).filteredOn(s -> s.startsWith("update test_item set")).hasSize(1);
    assertThat(statements).filteredOn(s -> s.startsWith("insert into test_item ")).hasSize(1);
    assertThat(statements).filteredOn(s -> s.contains("from launch where")).hasSize(1);
    assertThat(statements).filteredOn(s -> s.contains("from launch l1_0") || s.contains("launch_attribute")
        || s.contains("launch_statistics")).isEmpty();
    assertThat(statements).filteredOn(s -> s.startsWith("select test_item.item_id, test_item.name from")).hasSize(1);
    // launch, parent with its results, parameters and attributes, names, 2 inserts, 1 update
    assertThat(statements).as("%s", statements).hasSizeLessThanOrEqualTo(9);
    entityManager.clear();
    TestItem item = testItemRepository.findByUuid(step).orElseThrow();
    assertNotNull(item.getUniqueId());
    assertNotNull(item.getTestCaseHash());
  }

  @Test
  void rootStartSendsNoNamesQuery() {
    List<String> statements;
    try (SqlStatements sql = SqlStatements.capture()) {
      start(null, "SUITE", rq -> rq.setName("suite"));
      entityManager.flush();
      statements = sql.list();
    }

    assertThat(statements).as("%s", statements).filteredOn(s -> s.contains("test_item.name")).isEmpty();
    assertThat(statements).filteredOn(s -> s.startsWith("update test_item set")).hasSize(1);
  }

  @Test
  void startInLaunchOfAnotherProjectIsDenied() {
    ReportPortalUser member = ReportPortalUserUtil.getRpUser("member", UserRole.USER, OrganizationRole.MEMBER,
        ProjectRole.EDITOR, 2L);
    MembershipDetails anotherProject = MembershipDetails.builder().withProjectId(2L).withOrgId(1L)
        .withOrgRole(OrganizationRole.MEMBER).withProjectRole(ProjectRole.EDITOR).build();

    ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> startTestItemHandler.startRootItem(member, anotherProject, request("SUITE", rq -> rq.setName("s"))));

    assertEquals(ErrorType.ACCESS_DENIED, exception.getErrorType());
  }

  @Test
  void startEarlierThanLaunchIsRejected() {
    ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> startTestItemHandler.startRootItem(user, membership, request("SUITE", rq -> {
          rq.setName("suite");
          rq.setStartTime(START.minusSeconds(60));
        })));

    assertEquals(ErrorType.CHILD_START_TIME_EARLIER_THAN_PARENT, exception.getErrorType());
    assertThat(exception.getMessage()).contains(START.toString());
  }

  @Test
  void startInUnknownLaunchIsNotFound() {
    launchUuid = "no such launch";

    ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> startTestItemHandler.startRootItem(user, membership, request("SUITE", rq -> rq.setName("s"))));

    assertEquals(ErrorType.LAUNCH_NOT_FOUND, exception.getErrorType());
  }

  private String start(String parentUuid, String type, Consumer<StartTestItemRQ> customizer) {
    StartTestItemRQ rq = request(type, customizer);
    return parentUuid == null ? startTestItemHandler.startRootItem(user, membership, rq).getId()
        : startTestItemHandler.startChildItem(user, membership, rq, parentUuid).getId();
  }

  private StartTestItemRQ request(String type, Consumer<StartTestItemRQ> customizer) {
    StartTestItemRQ rq = new StartTestItemRQ();
    rq.setLaunchUuid(launchUuid);
    rq.setType(type);
    rq.setStartTime(START);
    customizer.accept(rq);
    return rq;
  }

  private static void addParameters(StartTestItemRQ rq, boolean withParameters) {
    if (withParameters) {
      ParameterResource withKey = new ParameterResource();
      withKey.setKey("browser");
      withKey.setValue("firefox");
      // the generators leave an empty key out
      ParameterResource withEmptyKey = new ParameterResource();
      withEmptyKey.setKey("");
      withEmptyKey.setValue("42");
      rq.setParameters(List.of(withKey, withEmptyKey));
    }
  }
}
