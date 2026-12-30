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

package com.epam.reportportal.base.reporting.async.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.epam.reportportal.base.ReportPortalUserUtil;
import com.epam.reportportal.base.auth.userdetails.DefaultUserDetailsService;
import com.epam.reportportal.base.core.item.FinishTestItemHandler;
import com.epam.reportportal.base.core.item.StartTestItemHandler;
import com.epam.reportportal.base.core.item.impl.SqlStatements;
import com.epam.reportportal.base.core.launch.FinishLaunchHandler;
import com.epam.reportportal.base.core.launch.StartLaunchHandler;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.TestItemRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.reporting.FinishExecutionRQ;
import com.epam.reportportal.base.reporting.FinishTestItemRQ;
import com.epam.reportportal.base.reporting.StartLaunchRQ;
import com.epam.reportportal.base.reporting.StartTestItemRQ;
import com.epam.reportportal.base.reporting.async.config.MessageHeaders;
import com.epam.reportportal.base.reporting.async.message.MessageRetriever;
import com.epam.reportportal.base.util.ProjectExtractor;
import com.epam.reportportal.base.ws.BaseMvcTest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.validation.Validator;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

/**
 * Start of items through the asynchronous API with the real start handler. The client already has its 201, so an item
 * that starts before its parent or its launch must be stored, with the time it was sent with. The synchronous API
 * rejects it.
 */
class TestItemStartMessageHandlerDatabaseTest extends BaseMvcTest {

  private static final long PROJECT_ID = 1L;
  private static final String PROJECT_KEY = "superadmin_personal";
  private static final Instant START = Instant.now().truncatedTo(ChronoUnit.MILLIS);

  @Autowired
  private StartLaunchHandler startLaunchHandler;
  @Autowired
  private FinishLaunchHandler finishLaunchHandler;
  @Autowired
  private StartTestItemHandler startTestItemHandler;
  @Autowired
  private FinishTestItemHandler finishTestItemHandler;
  @Autowired
  private ProjectExtractor projectExtractor;
  @Autowired
  private TestItemRepository testItemRepository;
  @Autowired
  private JsonMapper jsonMapper;
  @Autowired
  private Validator validator;

  @PersistenceContext
  private EntityManager entityManager;

  private final ReportPortalUser user = ReportPortalUserUtil.getRpUser("superadmin", UserRole.ADMINISTRATOR,
      OrganizationRole.MANAGER, ProjectRole.EDITOR, PROJECT_ID);
  private final MembershipDetails membership = MembershipDetails.builder().withProjectId(PROJECT_ID)
      .withOrgId(1L).withOrgRole(OrganizationRole.MANAGER).withProjectRole(ProjectRole.EDITOR).build();

  private TestItemStartMessageHandler handler;
  private String launchUuid;

  @BeforeEach
  void setUp() {
    var userDetailsService = mock(DefaultUserDetailsService.class);
    when(userDetailsService.loadUserByUsername("superadmin")).thenReturn(user);
    handler = new TestItemStartMessageHandler(new MessageRetriever(jsonMapper, validator), startTestItemHandler,
        projectExtractor, userDetailsService, testItemRepository);
    launchUuid = startLaunch(false);
  }

  @ParameterizedTest
  @ValueSource(strings = {"PT0.001S", "PT5H", "P20000D"})
  void childEarlierThanItsParentIsStoredWithTheSentTime(Duration skew) {
    String suite = start(null, START.plusSeconds(1), rq -> rq.setType("SUITE"));
    String step = start(suite, START.plusSeconds(1).minus(skew), rq -> { });
    String nested = start(step, START.plusSeconds(2), rq -> rq.setHasStats(false));

    assertThat(item(step).getStartTime()).isEqualTo(START.plusSeconds(1).minus(skew));
    assertThat(item(step).getPath()).startsWith(item(suite).getPath() + ".");
    assertThat(item(nested).getParentId()).isEqualTo(item(step).getItemId());
    // neither the parent nor the launch is moved
    assertThat(item(suite).getStartTime()).isEqualTo(START.plusSeconds(1));
    assertThat(entityManager.createQuery("SELECT l.startTime FROM Launch l WHERE l.uuid = :uuid", Instant.class)
        .setParameter("uuid", launchUuid).getSingleResult()).isEqualTo(START);
  }

  @Test
  void rootItemEarlierThanTheLaunchIsStoredWithTheSentTime() {
    String suite = start(null, START.minusMillis(1), rq -> rq.setType("SUITE"));

    assertThat(item(suite).getStartTime()).isEqualTo(START.minusMillis(1));
  }

  @Test
  void earlyItemWritesOneInfoLineAndSendsNoExtraStatements() {
    String suite = start(null, START, rq -> rq.setType("SUITE"));
    // the first child also updates the suite
    start(suite, START, rq -> { });
    var appender = new ListAppender<ILoggingEvent>();
    var logger = (Logger) LoggerFactory.getLogger("com.epam.reportportal.base.core.item");
    Level level = logger.getLevel();
    logger.setLevel(Level.INFO);
    logger.addAppender(appender);
    appender.start();
    try {
      List<String> onTime = statementsOfStart(suite, START);
      assertThat(appender.list).isEmpty();

      // earlier than the launch and than the parent
      List<String> early = statementsOfStart(suite, START.minusMillis(7));

      assertThat(early).isEqualTo(onTime);
      assertThat(appender.list).singleElement().satisfies(event -> {
        assertThat(event.getLevel()).isEqualTo(Level.INFO);
        assertThat(event.getFormattedMessage()).contains(launchUuid, suite, "7 ms").doesNotContain("secret name");
      });

      appender.list.clear();
      start(null, START.minusMillis(3), rq -> rq.setType("SUITE"));
      assertThat(appender.list).singleElement()
          .satisfies(event -> assertThat(event.getFormattedMessage()).contains(launchUuid, "3 ms"));
    } finally {
      logger.detachAppender(appender);
      logger.setLevel(level);
    }
  }

  @Test
  void earlyChildOfRerunIsStoredAsNewAttempt() {
    String suite = start(null, START.plusSeconds(1), rq -> rq.setType("SUITE"));
    String first = start(suite, START.plusSeconds(1), rq -> { });
    finish(first);
    startLaunch(true);

    String second = start(suite, START.plusSeconds(1).minusMillis(1), rq -> { });

    assertThat(item(second).getStartTime()).isEqualTo(START.plusSeconds(1).minusMillis(1));
    assertThat(item(first).getRetryOf()).isEqualTo(item(second).getItemId());
  }

  @Test
  void earlyRetryOfGivenItemReplacesIt() {
    String suite = start(null, START, rq -> rq.setType("SUITE"));
    String first = start(suite, START, rq -> { });
    finish(first);

    String second = start(suite, START.minusMillis(1), rq -> {
      rq.setRetry(true);
      rq.setRetryOf(first);
    });

    assertThat(item(second).getStartTime()).isEqualTo(START.minusMillis(1));
    assertThat(item(second).getRetryOf()).isNull();
    assertThat(item(first).getRetryOf()).isEqualTo(item(second).getItemId());
  }

  /**
   * Without retryOf the attempt with the latest start is the main one, as for all retries.
   */
  @Test
  void earlyRetryWithoutTargetIsKeptAsPreviousAttempt() {
    String suite = start(null, START, rq -> rq.setType("SUITE"));
    String first = start(suite, START, rq -> { });
    finish(first);

    String second = start(suite, START.minusMillis(1), rq -> rq.setRetry(true));

    assertThat(item(first).getRetryOf()).isNull();
    assertThat(item(first).isHasRetries()).isTrue();
    assertThat(item(second).getStartTime()).isEqualTo(START.minusMillis(1));
    assertThat(item(second).getRetryOf()).isEqualTo(item(first).getItemId());
  }

  @Test
  void earlyItemInProgressIsClosedByTheLaunchFinish() {
    String suite = start(null, START, rq -> rq.setType("SUITE"));
    String step = start(suite, START.minusMillis(1), rq -> { });
    entityManager.flush();
    entityManager.clear();
    var rq = new FinishExecutionRQ();
    rq.setEndTime(START.plusSeconds(10));

    finishLaunchHandler.finishLaunch(launchUuid, rq, membership, user, "http://localhost");

    assertThat(item(step).getItemResults().getStatus()).isEqualTo(StatusEnum.INTERRUPTED);
    assertThat(item(step).getItemResults().getEndTime()).isEqualTo(START.plusSeconds(10));
  }

  @Test
  void synchronousApiRejectsEarlyItemsWhateverTheBodySays() throws Exception {
    String suite = start(null, START.plusSeconds(1), rq -> rq.setType("SUITE"));

    postStart("/item", START.minusMillis(1)).andExpect(status().isNotAcceptable())
        .andExpect(jsonPath("$.errorCode", is(40025)));
    postStart("/item/" + suite, START.plusSeconds(1).minusMillis(1)).andExpect(status().isNotAcceptable())
        .andExpect(jsonPath("$.errorCode", is(40025)));
    postStart("/item/" + suite, START.plusSeconds(1)).andExpect(status().isCreated());
  }

  private ResultActions postStart(String path, Instant startTime)
      throws Exception {
    String body = """
        {"name": "step", "type": "STEP", "launchUuid": "%s", "startTime": "%s", "acceptsEarlyStart": true,
         "earlyStart": true, "earlyStartAccepted": true}
        """.formatted(launchUuid, startTime);
    return mockMvc.perform(post(SUPERADMIN_PROJECT_BASE_URL + path)
        .with(token(oAuthHelper.getSuperadminToken()))
        .contentType(MediaType.APPLICATION_JSON).content(body));
  }

  private String startLaunch(boolean rerun) {
    var rq = new StartLaunchRQ();
    rq.setName("early start launch");
    rq.setStartTime(START);
    rq.setRerun(rerun);
    if (rerun) {
      rq.setRerunOf(launchUuid);
    }
    String uuid = startLaunchHandler.startLaunch(user, membership, rq).getId();
    entityManager.flush();
    entityManager.clear();
    return uuid;
  }

  private void finish(String uuid) {
    var rq = new FinishTestItemRQ();
    rq.setLaunchUuid(launchUuid);
    rq.setStatus("PASSED");
    rq.setEndTime(START.plusSeconds(2));
    finishTestItemHandler.finishTestItem(user, membership, uuid, rq);
    entityManager.flush();
    entityManager.clear();
  }

  private List<String> statementsOfStart(String parentUuid, Instant startTime) {
    try (SqlStatements sql = SqlStatements.capture()) {
      start(parentUuid, startTime, rq -> rq.setName("secret name"));
      return sql.list();
    }
  }

  /**
   * Sends the request the way the producer does: as JSON, with the parent in a header.
   */
  private String start(String parentUuid, Instant startTime, Consumer<StartTestItemRQ> customizer) {
    var rq = new StartTestItemRQ();
    rq.setUuid(UUID.randomUUID().toString());
    rq.setLaunchUuid(launchUuid);
    rq.setName("step");
    rq.setType("STEP");
    rq.setStartTime(startTime);
    customizer.accept(rq);
    var properties = new MessageProperties();
    properties.setHeader(MessageHeaders.USERNAME, "superadmin");
    properties.setHeader(MessageHeaders.PROJECT_KEY, PROJECT_KEY);
    properties.setHeader(MessageHeaders.PARENT_ITEM_ID, parentUuid == null ? "" : parentUuid);
    handler.handleMessage(
        new Message(jsonMapper.writeValueAsString(rq).getBytes(StandardCharsets.UTF_8), properties));
    entityManager.flush();
    entityManager.clear();
    return rq.getUuid();
  }

  private TestItem item(String uuid) {
    return testItemRepository.findByUuid(uuid).orElseThrow();
  }
}
