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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.ReportPortalUserUtil;
import com.epam.reportportal.base.core.analyzer.auto.AnalyzerService;
import com.epam.reportportal.base.core.analyzer.auto.LogIndexer;
import com.epam.reportportal.base.core.launch.DeleteLaunchHandler;
import com.epam.reportportal.base.demodata.world.DemoWorldSettingsWriter.AppliedSettings;
import com.epam.reportportal.base.demodata.world.model.DemoLaunchFile;
import com.epam.reportportal.base.demodata.world.model.DemoPack;
import com.epam.reportportal.base.infrastructure.model.project.AnalyzerConfig;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.util.ProjectExtractor;
import com.epam.reportportal.base.ws.BaseMvcTest;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * A pack write that fails on launch N removes launches 1..N-1, so that a retry is not refused with 409. Runs without
 * the test transaction, so every launch is committed in its own transaction as in production; the rows are removed
 * after each test.
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class DemoWorldLaunchCompensationTest extends BaseMvcTest {

  private static final String PROJECT_KEY = "superadmin_personal";
  private static final String BROKEN = "packs/start/launches/003-api-tests-N13-b245.json";

  @Autowired
  private DemoWorldLaunchService launchService;

  @Autowired
  private DemoWorldLaunchWriter writer;

  @Autowired
  private LaunchRepository launchRepository;

  @Autowired
  private DeleteLaunchHandler deleteLaunchHandler;

  @Autowired
  private DemoWorldDecisionWriter decisionWriter;

  @Autowired
  private DemoWorldAnalysis analysis;

  @Autowired
  private ProjectExtractor projectExtractor;

  @Autowired
  private JdbcTemplate jdbc;

  @TempDir
  Path dir;

  private final DemoWorldReader shipped =
      new DemoWorldReader(JsonMapper.builder().build(), new DefaultResourceLoader(), DemoWorldReader.DEFAULT_LOCATION);

  private MembershipDetails membership;
  private ReportPortalUser user;
  private DemoClock clock;
  private long maxAttachment;
  private long maxTicket;
  private long maxActivity;

  @BeforeEach
  void setUp() {
    membership = projectExtractor.extractProjectDetailsAdmin(PROJECT_KEY);
    user = ReportPortalUserUtil.getRpUser("superadmin", UserRole.ADMINISTRATOR, OrganizationRole.MANAGER,
        ProjectRole.EDITOR, membership.getProjectId());
    clock = DemoClock.of(Instant.parse("2026-12-24T08:00:00Z"), shipped.calendar());
    maxAttachment = maxId("attachment");
    maxTicket = maxId("ticket");
    maxActivity = maxId("activity");
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM launch WHERE project_id = ? AND uuid LIKE ?", membership.getProjectId(),
        DemoUuids.PREFIX + "-%");
    jdbc.update("DELETE FROM attachment WHERE id > ?", maxAttachment);
    jdbc.update("DELETE FROM attachment_deletion WHERE id > ?", maxAttachment);
    jdbc.update("DELETE FROM ticket WHERE id > ?", maxTicket);
    jdbc.update("DELETE FROM activity WHERE id > ?", maxActivity);
  }

  @Test
  void failedLaunchRemovesTheLaunchesWrittenBeforeIt() throws IOException {
    DemoWorldReader broken = brokenCopy();
    DemoPack pack = broken.pack("start");
    DemoWorldLaunchService service = new DemoWorldLaunchService(broken, writer, decisionWriter, launchRepository,
        deleteLaunchHandler, analysis);
    List<String> uuids = broken.launches(pack).map(f -> DemoWorldLaunchWriter.launchUuid(f, membership)).toList();

    AppliedSettings settings = new AppliedSettings(Map.of(), false);
    assertThatThrownBy(() -> service.writeLaunches(pack, clock, UnaryOperator.identity(), settings, user, membership))
        .isInstanceOfSatisfying(ReportPortalException.class,
            e -> assertThat(e.getErrorType()).isEqualTo(ErrorType.CHILD_START_TIME_EARLIER_THAN_PARENT));

    assertThat(uuids).allSatisfy(uuid -> assertThat(launchRepository.findByUuid(uuid)).isEmpty());
    assertThat(demoLaunchCount()).isZero();

    List<Long> ids = launchService.writeLaunches(shipped.pack("start"), clock, UnaryOperator.identity(), settings, user,
        membership);
    assertThat(ids).hasSize(uuids.size());
    assertThat(demoLaunchCount()).isEqualTo(uuids.size());
  }

  /**
   * The analysis steps run on committed launches, outside the write transaction, through the transactional
   * {@link DemoWorldAnalysis} bean. The analyzer is faked by swapping its two collaborators on the real bean.
   */
  @Test
  void committedLaunchesGetPatternAnalysisAndIndexing() {
    DemoWorldAnalysis target = AopTestUtils.getUltimateTargetObject(analysis);
    Object analyzerService = ReflectionTestUtils.getField(target, "analyzerService");
    Object logIndexer = ReflectionTestUtils.getField(target, "logIndexer");
    AnalyzerService analyzers = mock(AnalyzerService.class);
    LogIndexer indexer = mock(LogIndexer.class);
    when(analyzers.hasAnalyzers()).thenReturn(true);
    ReflectionTestUtils.setField(target, "analyzerService", analyzers);
    ReflectionTestUtils.setField(target, "logIndexer", indexer);
    try {
      List<Long> ids = launchService.writeLaunches(shipped.pack("start"), clock, UnaryOperator.identity(),
          new AppliedSettings(Map.of(), true), user, membership);
      ArgumentCaptor<Launch> launches = ArgumentCaptor.forClass(Launch.class);
      ArgumentCaptor<AnalyzerConfig> configs = ArgumentCaptor.forClass(AnalyzerConfig.class);
      verify(indexer, times(ids.size())).indexLaunchLogs(launches.capture(), configs.capture());
      assertThat(launches.getAllValues()).extracting(Launch::getId).containsExactlyElementsOf(ids);
      assertThat(configs.getAllValues()).allSatisfy(c -> assertThat(c).isNotNull());
    } finally {
      ReflectionTestUtils.setField(target, "analyzerService", analyzerService);
      ReflectionTestUtils.setField(target, "logIndexer", logIndexer);
    }
  }

  private long demoLaunchCount() {
    return jdbc.queryForObject("SELECT count(*) FROM launch WHERE project_id = ? AND uuid LIKE ?", Long.class,
        membership.getProjectId(), DemoUuids.PREFIX + "-%");
  }

  private long maxId(String table) {
    return jdbc.queryForObject("SELECT coalesce(max(id), 0) FROM " + table, Long.class);
  }

  /**
   * A copy of the shipped world whose third launch has a root item that starts before the launch, which the server
   * refuses. The copy is not validated by the service, so the write gets that far.
   */
  private DemoWorldReader brokenCopy() throws IOException {
    List<String> paths = new ArrayList<>(shipped.manifest().files().keySet());
    paths.add(DemoWorldReader.MANIFEST_FILE);
    for (String path : paths) {
      Path target = dir.resolve(path);
      Files.createDirectories(target.getParent());
      try (InputStream in = shipped.resource(path).getInputStream()) {
        Files.write(target, in.readAllBytes());
      }
    }
    JsonMapper json = JsonMapper.builder().build();
    Path path = dir.resolve(BROKEN);
    ObjectNode launch = (ObjectNode) json.readTree(Files.readString(path));
    DemoLaunchFile parsed = shipped.launch(BROKEN);
    ((ObjectNode) launch.get("items").get(0)).put("startOffsetMs", parsed.startOffsetMs() - 1000);
    Files.writeString(path, json.writeValueAsString(launch));
    return new DemoWorldReader(JsonMapper.builder().build(),
        new DefaultResourceLoader(), "file:" + dir.toAbsolutePath());
  }
}
