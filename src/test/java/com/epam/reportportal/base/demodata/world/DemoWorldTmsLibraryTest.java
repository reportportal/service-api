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

package com.epam.reportportal.base.demodata.world;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.epam.reportportal.base.ReportPortalUserUtil;
import com.epam.reportportal.base.core.tms.dto.TmsStepsManualScenarioRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestFolderRQ;
import com.epam.reportportal.base.core.tms.service.TmsTestCaseService;
import com.epam.reportportal.base.core.tms.service.TmsTestFolderService;
import com.epam.reportportal.base.demodata.world.DemoWorldDeleteService.DeleteResult;
import com.epam.reportportal.base.demodata.world.DemoWorldSettingsWriter.AppliedSettings;
import com.epam.reportportal.base.demodata.world.DemoWorldTmsLibraryWriter.TmsLibrary;
import com.epam.reportportal.base.demodata.world.model.DemoAttribute;
import com.epam.reportportal.base.demodata.world.model.DemoItem;
import com.epam.reportportal.base.demodata.world.model.DemoLaunchFile;
import com.epam.reportportal.base.demodata.world.model.DemoLogEntry;
import com.epam.reportportal.base.demodata.world.model.DemoPack;
import com.epam.reportportal.base.demodata.world.model.DemoTms;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestCaseRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCase;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.util.ProjectExtractor;
import com.epam.reportportal.base.ws.BaseMvcTest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * The TMS library of the start pack, checked against {@code tms.json}, the display ids in the launches, and the
 * library part of the pack delete.
 */
class DemoWorldTmsLibraryTest extends BaseMvcTest {

  private static final String PROJECT_KEY = "superadmin_personal";

  @Autowired
  private DemoWorldTmsLibraryWriter libraryWriter;

  @Autowired
  private DemoWorldSettingsWriter settingsWriter;

  @Autowired
  private DemoWorldLaunchService launchService;

  @Autowired
  private DemoWorldDeleteService deleteService;

  @Autowired
  private TmsTestCaseService caseService;

  @Autowired
  private TmsTestFolderService folderService;

  @Autowired
  private TmsTestCaseRepository caseRepository;

  @Autowired
  private ProjectExtractor projectExtractor;

  @Autowired
  private JdbcTemplate jdbc;

  @PersistenceContext
  private EntityManager entityManager;

  private final DemoWorldReader reader =
      new DemoWorldReader(JsonMapper.builder().build(), new DefaultResourceLoader(), DemoWorldReader.DEFAULT_LOCATION);

  private DemoPack pack;
  private DemoClock clock;
  private MembershipDetails membership;
  private ReportPortalUser user;

  @BeforeEach
  void setUp() {
    pack = reader.pack("start");
    clock = DemoClock.of(Instant.parse("2026-12-24T08:00:00Z"), reader.calendar());
    membership = projectExtractor.extractProjectDetailsAdmin(PROJECT_KEY);
    user = ReportPortalUserUtil.getRpUser("superadmin", UserRole.ADMINISTRATOR, OrganizationRole.MANAGER,
        ProjectRole.EDITOR, membership.getProjectId());
  }

  @Test
  void writesTheLibraryAsExported() {
    TmsLibrary library = libraryWriter.write(pack.tms(), user, membership);
    entityManager.flush();
    entityManager.clear();

    Map<String, Long> counts = reader.manifest().counts().packs().get("start");
    assertThat(library.folderIds()).hasSize(counts.get("folders").intValue());
    assertThat(library.caseIds()).hasSize(counts.get("cases").intValue());
    assertThat(new HashSet<>(library.displayIds().values())).hasSize(library.displayIds().size())
        .allSatisfy(id -> assertThat(id).isNotBlank());
    long steps = 0;
    for (DemoTms.Case expected : pack.tms().cases()) {
      TmsTestCase entity = caseRepository.findByProjectIdAndExternalId(membership.getProjectId(),
          expected.externalId()).orElseThrow();
      assertThat(entity.getExternalId()).startsWith(reader.org().markers().caseExternalIdPrefix());
      TmsTestCaseRS actual = caseService.getById(membership.getProjectId(), entity.getId());
      String where = expected.ref();
      assertThat(actual.getName()).as(where).isEqualTo(expected.name());
      assertThat(actual.getDescription()).as(where).isEqualTo(expected.description());
      assertThat(actual.getPriority()).as(where).isEqualTo(expected.priority());
      assertThat(actual.getTestFolder().getId()).as(where).isEqualTo(library.folderIds().get(expected.folder()));
      assertThat(actual.getAttributes()).as(where).extracting(a -> a.getKey() + "=" + a.getValue())
          .containsExactlyInAnyOrderElementsOf(expected.attributes().stream()
              .map(a -> a.key() + "=" + a.value()).toList());
      TmsStepsManualScenarioRS scenario = (TmsStepsManualScenarioRS) actual.getManualScenario();
      assertThat(scenario.getExecutionEstimationTime()).as(where).isEqualTo(expected.estimateMinutes());
      assertThat(scenario.getPreconditions().getValue()).as(where).isEqualTo(expected.preconditions());
      assertThat(scenario.getSteps()).as(where).extracting(s -> s.getInstructions() + " => " + s.getExpectedResult())
          .containsExactlyElementsOf(expected.steps().stream()
              .map(s -> s.instructions() + " => " + s.expectedResult()).toList());
      steps += scenario.getSteps().size();
    }
    assertThat(steps).isEqualTo(counts.get("steps"));
  }

  @Test
  void placeholdersInLaunchesAndLogsCarryTheDisplayIds() {
    AppliedSettings applied = settingsWriter.apply(pack.settings(), user, membership);
    TmsLibrary library = libraryWriter.write(pack.tms(), user, membership);
    List<Long> ids = launchService.writeLaunches(pack, clock, library.displayIdOf(), applied, user, membership);
    DemoItem suite = new DemoItem("i0", null, "SUITE", "Suite", null, List.of(), true, false, null, null, null, null,
        1_000, 5_000, null, List.of());
    DemoItem step = new DemoItem("i1", "i0", "STEP", "Step", null, List.of(), true, false, null, null, null,
        "passed", 2_000, 3_000, null, List.of(new DemoLogEntry("info", 2_500, "Covers ${case:RP-1001}", null)));
    DemoLaunchFile file = new DemoLaunchFile("launch:x/y/z", "y", "Log placeholder", "DEFAULT", null, null,
        List.of(new DemoAttribute("build", "b1", false)), 0, 6_000, List.of(suite, step));
    launchService.writeLaunch(file, new DemoWorldLaunchService.PackRun(clock, library.displayIdOf(), applied,
        Map.of(), user, membership), new ArrayList<>());
    entityManager.flush();

    List<String> tmsIds = jdbc.queryForList("SELECT a.value FROM item_attribute a JOIN test_item ti "
        + "ON ti.item_id = a.item_id WHERE ti.launch_id = ANY(?) AND a.key = 'tms_id'", String.class,
        (Object) ids.toArray(Long[]::new));
    assertThat(tmsIds).isNotEmpty().allSatisfy(v -> assertThat(library.displayIds().values()).contains(v));
    assertThat(jdbc.queryForObject("SELECT count(*) FROM test_item WHERE launch_id = ANY(?) AND description LIKE "
        + "'%${case:%'", Long.class, (Object) ids.toArray(Long[]::new))).isZero();
    assertThat(jdbc.queryForList("SELECT l.log_message FROM log l JOIN test_item ti ON ti.item_id = l.item_id "
        + "JOIN launch la ON la.id = ti.launch_id WHERE la.name = 'Log placeholder'", String.class))
        .containsExactly("Covers " + library.displayIds().get("RP-1001"));
  }

  @Test
  void deleteRemovesTheLibraryButNotAHandMadeCase() {
    TmsLibrary library = libraryWriter.write(pack.tms(), user, membership);
    DemoTms.Folder folder = pack.tms().folders().getFirst();
    Long handMade = caseService.create(membership, user, TmsTestCaseRQ.builder().name("My own case")
        .priority("MAJOR").testFolderId(library.folderIds().get(folder.ref())).build()).getId();
    // the delete runs in a later request in production, with a fresh persistence context
    entityManager.flush();
    entityManager.clear();

    DeleteResult result = deleteService.delete(pack, user, membership);
    entityManager.flush();
    entityManager.clear();

    assertThat(result.tms().cases()).isEqualTo(pack.tms().cases().size());
    assertThat(result.tms().folders()).isEqualTo(pack.tms().folders().size() - 1);
    assertThat(result.kept()).singleElement().asString().contains(folder.name());
    assertThat(caseRepository.findByProjectIdAndExternalIdIn(membership.getProjectId(),
        pack.tms().cases().stream().map(DemoTms.Case::externalId).toList())).isEmpty();
    assertThat(caseRepository.findById(handMade)).isPresent();
    assertThat(deleteService.delete(pack, user, membership).tms().cases()).isZero();
  }

  @Test
  void unmarkedFolderWithAPackNameIsRefused() {
    String name = pack.tms().folders().getFirst().name();
    folderService.create(membership.getProjectId(), TmsTestFolderRQ.builder().name(name).description("mine").build());
    entityManager.flush();
    assertThatThrownBy(() -> libraryWriter.write(pack.tms(), user, membership))
        .isInstanceOfSatisfying(ReportPortalException.class,
            e -> assertThat(e.getErrorType()).isEqualTo(ErrorType.DEMO_DATA_CONFLICT));
    assertThat(caseRepository.findByProjectIdAndExternalIdIn(membership.getProjectId(),
        pack.tms().cases().stream().map(DemoTms.Case::externalId).collect(Collectors.toList()))).isEmpty();
  }
}
