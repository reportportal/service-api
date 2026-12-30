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

package com.epam.reportportal.base.infrastructure.persistence.dao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.log.Log;
import com.epam.reportportal.base.ws.BaseMvcTest;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.jooq.DSLContext;
import org.jooq.ExecuteContext;
import org.jooq.exception.DataAccessException;
import org.jooq.impl.DefaultExecuteListener;
import org.jooq.impl.DefaultExecuteListenerProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.jdbc.Sql.ExecutionPhase;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Sql("/db/log/log-batch-fill.sql")
@Sql(scripts = "/db/log/log-batch-clean.sql", executionPhase = ExecutionPhase.AFTER_TEST_METHOD)
class LogBatchWriterTest extends BaseMvcTest {

  private static final String STATEMENTS =
      "SELECT count(DISTINCT xmin::text || ' ' || cmin::text) FROM log WHERE item_id = 9801";

  @Autowired
  private LogBatchWriter writer;

  @Autowired
  private LogRepository logRepository;

  @Autowired
  private DSLContext dsl;

  @Autowired
  private PlatformTransactionManager transactionManager;

  @Autowired
  private JdbcTemplate jdbcTemplate;

  @Test
  void savesAllLogsWithOneStatementInOrder() {
    var logs = Stream.of("a", "b", "c", "d").map(this::itemLog).toList();
    logs.get(3).setUuid(logs.get(1).getUuid());

    assertThat(saveAll(writer, logs)).isEmpty();

    assertThat(logs).extracting(Log::getId).doesNotContainNull().isSorted();
    logs.forEach(log -> assertThat(message(log.getId())).isEqualTo(log.getLogMessage()));
    assertThat(jdbcTemplate.queryForObject(STATEMENTS, Integer.class)).isOne();
  }

  @Test
  void rowTheDatabaseRefusesFailsAlone() {
    var deletedItem = itemLog("deleted item");
    deletedItem.setTestItem(new TestItem(-1L));
    var longUuid = itemLog("long uuid");
    longUuid.setUuid("x".repeat(37));
    var logs = List.of(itemLog("a"), itemLog("nul \u0000"), itemLog("b"), deletedItem, longUuid,
        itemLog("c"));

    assertThat(saveAll(writer, logs)).containsExactly(logs.get(1), deletedItem, longUuid);

    assertThat(logs).extracting(log -> log.getId() == null)
        .containsExactly(false, true, false, true, true, false);
    assertThat(jdbcTemplate.queryForList(
        "SELECT log_message FROM log WHERE project_id = 2 AND item_id = 9801 ORDER BY id",
        String.class)).containsExactly("a", "b", "c");
  }

  @Test
  void allLogsOrNoneAreSavedAtOnce() {
    var wrong = List.of(itemLog("a"), itemLog("nul \u0000"), itemLog("b"));
    var right = List.of(itemLog("c"), itemLog("d"));

    assertThat(writer.saveAtOnce(wrong)).isFalse();
    assertThat(writer.saveAtOnce(right)).isTrue();

    assertThat(wrong).extracting(Log::getId).containsOnlyNulls();
    assertThat(right).extracting(Log::getId).doesNotContainNull().isSorted();
    assertThat(jdbcTemplate.queryForList(
        "SELECT log_message FROM log WHERE item_id = 9801 ORDER BY id", String.class))
        .containsExactly("c", "d");
    assertThat(jdbcTemplate.queryForObject(STATEMENTS, Integer.class)).isOne();
  }

  @Test
  void saveAtOnceThrowsWhenCommitOutcomeIsUnknown() {
    var logs = List.of(itemLog("a"), itemLog("b"));

    assertThatThrownBy(() -> writerWithBrokenCommit().saveAtOnce(logs))
        .isInstanceOf(UnknownCommitOutcomeException.class);
  }

  @Test
  void uuidWithTrailingSpacesIsAccepted() {
    var logs = List.of(itemLog("a"), itemLog("b"), itemLog("c"));
    logs.get(1).setUuid(logs.get(1).getUuid() + "  ");
    logs.get(2).setUuid("short ");

    assertThat(saveAll(writer, logs)).isEmpty();

    logs.forEach(log -> assertThat(message(log.getId())).isEqualTo(log.getLogMessage()));
    assertThat(jdbcTemplate.queryForObject(STATEMENTS, Integer.class)).isOne();
  }

  @Test
  void logsAreSavedOneByOneAfterDeadlock() {
    var logs = List.of(itemLog("a"), itemLog("b"), itemLog("c"));

    // the statement of the chunk and the one of the second row are the victims
    assertThat(saveAll(writerWithDeadlocks(Set.of(1, 3)), logs)).containsExactly(logs.get(1));

    assertThat(jdbcTemplate.queryForList(
        "SELECT log_message FROM log WHERE item_id = 9801 ORDER BY id", String.class))
        .containsExactly("a", "c");
  }

  @Test
  void rowsDoNotWaitForConnectionOneByOne() {
    var attempts = new AtomicInteger();
    var transactions = mock(PlatformTransactionManager.class);
    when(transactions.getTransaction(any())).thenAnswer(invocation -> {
      attempts.incrementAndGet();
      throw new CannotCreateTransactionException("no connection");
    });
    var logs = List.of(itemLog("a"), itemLog("b"), itemLog("c"));

    assertThat(saveAll(new LogBatchWriter(dsl, transactions), logs))
        .containsExactlyElementsOf(logs);

    assertThat(attempts).hasValue(2);
  }

  @Test
  void rowsAreNotSentAgainAfterUnknownCommitOutcome() {
    var brokenWriter = writerWithBrokenCommit();
    var logs = List.of(itemLog("a"), itemLog("b"));

    assertThat(saveAll(brokenWriter, logs)).containsExactlyElementsOf(logs);

    assertThat(logs).extracting(Log::getId).containsOnlyNulls();
    assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM log WHERE item_id = 9801",
        Integer.class)).isEqualTo(2);
  }

  @Test
  void largeBatchIsSplit() {
    var logs = Stream.generate(() -> itemLog("a")).limit(LogBatchWriter.MAX_ROWS + 1L).toList();

    assertThat(saveAll(writer, logs)).isEmpty();

    assertThat(logs).extracting(Log::getId).doesNotContainNull().doesNotHaveDuplicates();
    assertThat(jdbcTemplate.queryForObject(STATEMENTS, Integer.class)).isEqualTo(2);
  }

  /**
   * 02:30 on 2026-03-08 does not exist in New York; a time in microseconds sent as milliseconds is far in the future.
   */
  @Test
  void storesTheSameTimeAsJpaInAnyTimeZone() {
    var base = Instant.parse("2026-03-08T02:30:30Z");
    var times = Stream.concat(
        IntStream.of(0, 123_456_000, 123_456_499, 123_456_500, 123_457_500, 999_999_999)
            .mapToObj(base::plusNanos),
        Stream.of(Instant.parse("1969-12-31T23:59:59.9999995Z"),
            Instant.ofEpochMilli(base.getEpochSecond() * 1_000_000))).toList();
    var defaultZone = TimeZone.getDefault();
    try {
      for (String zone : List.of("UTC", "Asia/Tokyo", "America/New_York")) {
        TimeZone.setDefault(TimeZone.getTimeZone(zone));
        times.forEach(time -> assertStoredAsByJpa(time, zone));
      }
    } finally {
      TimeZone.setDefault(defaultZone);
    }
  }

  private void assertStoredAsByJpa(Instant time, String zone) {
    var viaJpa = itemLog("a");
    var viaWriter = itemLog("a");
    viaJpa.setLogTime(time);
    viaWriter.setLogTime(time);

    new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
      dsl.execute("SET LOCAL TIME ZONE '" + zone + "'");
      logRepository.saveAndFlush(viaJpa);
      viaWriter.setId(writer.insert(List.of(viaWriter)).getFirst());
    });

    assertThat(columns(viaWriter)).as("%s %s", zone, time).isEqualTo(columns(viaJpa));
    assertThat(jdbcTemplate.queryForObject("""
        SELECT max(last_modified) - min(last_modified) < interval '1 minute'
        FROM log WHERE id IN (?, ?)
        """, Boolean.class, viaJpa.getId(), viaWriter.getId())).isTrue();
  }

  @Test
  void savesLaunchLog() {
    var log = itemLog("launch log");
    log.setTestItem(null);
    log.setLaunch(new Launch(9800L));

    writer.save(log);

    assertThat(jdbcTemplate.queryForObject(
        "SELECT launch_id FROM log WHERE id = ? AND item_id IS NULL", Long.class, log.getId()))
        .isEqualTo(9800L);
  }

  private List<Log> saveAll(LogBatchWriter logBatchWriter, List<Log> logs) {
    List<Log> failed = new ArrayList<>();
    logBatchWriter.saveAll(logs, (log, e) -> failed.add(log));
    return failed;
  }

  private String message(Long id) {
    return jdbcTemplate.queryForObject("SELECT log_message FROM log WHERE id = ?", String.class,
        id);
  }

  private String columns(Log log) {
    return jdbcTemplate.queryForObject("""
        SELECT concat_ws('|', log_time::text, log_message, item_id, launch_id, log_level,
          attachment_id, project_id, cluster_id) FROM log WHERE id = ?
        """, String.class, log.getId());
  }

  private Log itemLog(String message) {
    var log = new Log();
    log.setUuid(UUID.randomUUID().toString());
    log.setLogTime(Instant.now());
    log.setLogMessage(message);
    log.setLogLevel(40000);
    log.setProjectId(2L);
    log.setTestItem(new TestItem(9801L));
    return log;
  }

  private LogBatchWriter writerWithDeadlocks(Set<Integer> victims) {
    var statements = new AtomicInteger();
    var listener = new DefaultExecuteListener() {
      @Override
      public void executeStart(ExecuteContext ctx) {
        if (victims.contains(statements.incrementAndGet())) {
          throw new DataAccessException("SQL [...]", new SQLException("deadlock detected", "40P01"));
        }
      }
    };
    return new LogBatchWriter(
        dsl.configuration().derive(new DefaultExecuteListenerProvider(listener)).dsl(),
        transactionManager);
  }

  private LogBatchWriter writerWithBrokenCommit() {
    return new LogBatchWriter(dsl, new PlatformTransactionManager() {
      @Override
      public TransactionStatus getTransaction(TransactionDefinition definition) {
        return transactionManager.getTransaction(definition);
      }

      @Override
      public void commit(TransactionStatus status) {
        transactionManager.commit(status);
        throw new TransactionSystemException("Could not commit",
            new SQLException("connection lost", "08006"));
      }

      @Override
      public void rollback(TransactionStatus status) {
        transactionManager.rollback(status);
      }
    });
  }
}
