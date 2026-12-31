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

import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.LOG;
import static org.jooq.impl.DSL.val;

import com.epam.reportportal.base.infrastructure.persistence.dao.util.SqlStates;
import com.epam.reportportal.base.infrastructure.persistence.entity.attachment.Attachment;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.log.Log;
import com.google.common.collect.Lists;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.impl.DSL;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Writes reported logs with one statement for many rows. Of the related entities only the IDs are used, so they can be
 * plain references. The cluster is not written: it is assigned later, by the analysis.
 */
@Slf4j
@Repository
public class LogBatchWriter {

  /**
   * Rows of one statement (and transaction). A row takes 9 of the 65535 bind parameters of a statement.
   */
  static final int MAX_ROWS = 1000;

  private static final long HALF_MICROSECOND = 500;

  private final DSLContext dsl;
  private final TransactionTemplate newTransaction;

  public LogBatchWriter(DSLContext dsl, PlatformTransactionManager transactionManager) {
    this.dsl = dsl;
    this.newTransaction = new TransactionTemplate(transactionManager);
    this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  }

  /**
   * Saves logs in new transactions and sets their IDs. If a statement fails before the commit, nothing of it is saved,
   * and its rows are sent again one by one, so that only the wrong ones are lost. When a row cannot even get a
   * transaction, the rest of its statement is not tried: each row would wait for a connection. After a failed commit
   * the rows are not sent again: {@code log.uuid} is not unique, so they could be stored twice.
   *
   * @param logs      logs to save
   * @param onFailure called for each log that was not saved; the ID of such a log is not set
   */
  public void saveAll(List<Log> logs, BiConsumer<Log, RuntimeException> onFailure) {
    for (List<Log> chunk : Lists.partition(logs, MAX_ROWS)) {
      try {
        if (chunk.size() == 1) {
          save(chunk);
        } else if (!saveAtOnce(chunk)) {
          saveOneByOne(chunk, onFailure);
        }
      } catch (RuntimeException e) {
        chunk.forEach(log -> onFailure.accept(log, e));
      }
    }
  }

  private void saveOneByOne(List<Log> logs, BiConsumer<Log, RuntimeException> onFailure) {
    CannotCreateTransactionException noTransaction = null;
    for (Log log : logs) {
      if (noTransaction != null) {
        onFailure.accept(log, noTransaction);
        continue;
      }
      try {
        save(log);
      } catch (RuntimeException e) {
        onFailure.accept(log, e);
        if (e instanceof CannotCreateTransactionException exception) {
          noTransaction = exception;
        }
      }
    }
  }

  /**
   * Saves all the logs or none of them with one statement in a new transaction, and sets their IDs.
   *
   * @param logs logs to save, not more than {@link #MAX_ROWS}
   * @return {@code false} if an error happened before the commit: certainly nothing is saved, the logs can be sent again
   * @throws UnknownCommitOutcomeException if the commit failed: the logs can be saved or not
   */
  public boolean saveAtOnce(List<Log> logs) {
    try {
      save(logs);
      return true;
    } catch (UnknownCommitOutcomeException e) {
      throw e;
    } catch (RuntimeException e) {
      // the root cause does not contain the text of the statement, which grows with the number of rows
      log.warn("Unable to save {} logs with one statement: {}", logs.size(),
          ExceptionUtils.getRootCauseMessage(e));
      return false;
    }
  }

  /**
   * Saves one log in a new transaction and sets its ID.
   *
   * @param log log to save
   * @throws UnknownCommitOutcomeException if the commit failed: the log can be saved or not
   */
  public void save(Log log) {
    save(List.of(log));
  }

  private void save(List<Log> logs) {
    AtomicBoolean inserted = new AtomicBoolean();
    try {
      setIds(logs, newTransaction.execute(status -> {
        List<Long> ids = insert(logs);
        inserted.set(true);
        return ids;
      }));
    } catch (RuntimeException e) {
      if (inserted.get() && !SqlStates.isDataError(e)) {
        throw new UnknownCommitOutcomeException(e);
      }
      throw e;
    }
  }

  private void setIds(List<Log> logs, List<Long> ids) {
    for (int i = 0; i < logs.size(); i++) {
      logs.get(i).setId(ids.get(i));
    }
  }

  /**
   * Inserts logs with one statement in the current transaction.
   *
   * @param logs logs to insert, not more than {@link #MAX_ROWS}
   * @return IDs of the logs, in the order of the logs
   */
  public List<Long> insert(List<Log> logs) {
    var insert = dsl.insertInto(LOG, LOG.UUID, LOG.LOG_TIME, LOG.LOG_MESSAGE, LOG.ITEM_ID,
        LOG.LAUNCH_ID, LOG.LAST_MODIFIED, LOG.LOG_LEVEL, LOG.ATTACHMENT_ID, LOG.PROJECT_ID);
    Instant now = Instant.now();
    for (Log log : logs) {
      insert = insert.values(
          val(log.getUuid(), LOG.UUID),
          timestamp(log.getLogTime()),
          val(log.getLogMessage(), LOG.LOG_MESSAGE),
          val(Optional.ofNullable(log.getTestItem()).map(TestItem::getItemId).orElse(null),
              LOG.ITEM_ID),
          val(Optional.ofNullable(log.getLaunch()).map(Launch::getId).orElse(null), LOG.LAUNCH_ID),
          timestamp(now),
          val(log.getLogLevel(), LOG.LOG_LEVEL),
          val(Optional.ofNullable(log.getAttachment()).map(Attachment::getId).orElse(null),
              LOG.ATTACHMENT_ID),
          val(log.getProjectId(), LOG.PROJECT_ID));
    }
    // The order of the returned rows is not guaranteed, so the IDs are found by UUID. Clients can send equal UUIDs:
    // such logs get their IDs in the order of the logs. The column cuts the spaces above its length.
    Map<String, Deque<Long>> idsByUuid = new HashMap<>();
    insert.returningResult(LOG.ID, LOG.UUID).fetch().stream()
        .sorted(Comparator.comparing(row -> row.get(LOG.ID)))
        .forEach(row -> idsByUuid.computeIfAbsent(trimEnd(row.get(LOG.UUID)), uuid -> new ArrayDeque<>())
            .add(row.get(LOG.ID)));
    List<Long> ids = new ArrayList<>(logs.size());
    logs.forEach(log -> ids.add(idsByUuid.get(trimEnd(log.getUuid())).remove()));
    return ids;
  }

  private static String trimEnd(String uuid) {
    return StringUtils.stripEnd(uuid, " ");
  }

  /**
   * Checks whether a log with the same UUID is already stored for the same test item, or for the same launch if it is a
   * launch log. Reads the logs of the item or launch: the UUID may have no index.
   *
   * @param log log to look for
   * @return {@code true} if there is such a log
   */
  public boolean isStored(Log log) {
    Condition owner = log.getTestItem() != null
        ? LOG.ITEM_ID.eq(log.getTestItem().getItemId())
        : LOG.LAUNCH_ID.eq(log.getLaunch().getId()).and(LOG.ITEM_ID.isNull());
    return dsl.fetchExists(DSL.selectOne().from(LOG)
        .where(owner.and(DSL.rtrim(LOG.UUID).eq(trimEnd(log.getUuid())))));
  }

  /**
   * Links an attachment to a log in the current transaction. The message of the log is not written again.
   *
   * @param logId        ID of the log
   * @param attachmentId ID of the attachment
   * @return {@code false} if there is no such log
   */
  public boolean linkAttachment(Long logId, Long attachmentId) {
    return dsl.update(LOG)
        .set(LOG.ATTACHMENT_ID, attachmentId)
        .set(LOG.LAST_MODIFIED, timestamp(Instant.now()))
        .where(LOG.ID.eq(logId))
        .execute() > 0;
  }

  /**
   * Stores the UTC time rounded to microseconds, as the JPA mapping of the same columns does. It is sent as text: the
   * default binding goes through {@link java.sql.Timestamp}, which moves the times that do not exist in the time zone
   * of the JVM (the hour skipped by the daylight saving time).
   */
  private Field<Instant> timestamp(Instant time) {
    // a year after 9999 is printed with a plus sign, which the database does not accept
    String text = time == null ? null : LocalDateTime.ofInstant(time.plusNanos(HALF_MICROSECOND)
        .truncatedTo(ChronoUnit.MICROS), ZoneOffset.UTC).toString().replace("+", "");
    return DSL.field("CAST({0} AS timestamp)", LOG.LOG_TIME.getDataType(), val(text));
  }
}
