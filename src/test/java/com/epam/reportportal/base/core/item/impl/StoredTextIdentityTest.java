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

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.epam.reportportal.base.ReportPortalUserUtil;
import com.epam.reportportal.base.core.item.StartTestItemHandler;
import com.epam.reportportal.base.core.launch.StartLaunchHandler;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.TestItemRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.reporting.ParameterResource;
import com.epam.reportportal.base.reporting.StartLaunchRQ;
import com.epam.reportportal.base.reporting.StartTestItemRQ;
import com.epam.reportportal.base.ws.BaseMvcTest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The unique id and the test case hash of an item do not change when U+0000 is replaced in the texts.
 */
class StoredTextIdentityTest extends BaseMvcTest {

  private static final long PROJECT_ID = 1L;
  private static final Instant START = Instant.now().truncatedTo(ChronoUnit.MILLIS);

  @Autowired
  private StartLaunchHandler startLaunchHandler;

  @Autowired
  private StartTestItemHandler startTestItemHandler;

  @Autowired
  private TestItemRepository testItemRepository;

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

  /**
   * The expected values were calculated before U+0000 was handled. They must never change: the history of the stored
   * items is found by them. A name that ends with U+0000 was always stored without it.
   */
  @Test
  void identityOfStoredTextsIsFixed() {
    String parent = start(null, "SUITE", rq -> rq.setName("name"));
    assertIdentity(parent, "auto:aaf5047289fccf28f145834fe9f9daba", 1460689845);
    assertIdentity(start(null, "SUITE", rq -> rq.setName("name\0")),
        "auto:aaf5047289fccf28f145834fe9f9daba", 1460689845);
    assertIdentity(start(null, "SUITE", rq -> rq.setName("\u001B[31mred\u001B[0m \u0416")),
        "auto:09d07be05113ebe7568491ab6b18b435", -192192666);
    assertIdentity(start(null, "SUITE", rq -> rq.setName("a\uD800b")),
        "auto:7e961fde0f2a8ae7255dddfe509973e7", 48817689);
    ParameterResource nullValue = new ParameterResource();
    nullValue.setKey("k");
    assertIdentity(start(parent, "STEP", rq -> {
      rq.setName("child");
      rq.setParameters(List.of(nullValue));
    }), "auto:a9f6f7c52e6fd8d0e04731d1ec5c7677", -665620674);
    // the test case id is code.Ref[null]
    assertIdentity(start(parent, "STEP", rq -> {
      rq.setName("coded");
      rq.setCodeRef("code.Ref");
      rq.setParameters(List.of(nullValue));
    }), "auto:77ed963e46355ad8cdf01da049f10104", -1754134611);
  }

  @Test
  void identityIsCalculatedFromTheStoredName() {
    // what the name a\uFFFDb gives
    assertIdentity(start(null, "SUITE", rq -> rq.setName("a\0b")),
        "auto:f75f00c15a37cfcc0631f528278d5b13", 49135036);
  }

  private void assertIdentity(String uuid, String uniqueId, int testCaseHash) {
    entityManager.flush();
    entityManager.clear();
    TestItem item = testItemRepository.findByUuid(uuid).orElseThrow();
    assertEquals(uniqueId, item.getUniqueId());
    assertEquals(testCaseHash, item.getTestCaseHash());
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
}
