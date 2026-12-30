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

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.slf4j.LoggerFactory;

/**
 * Collects the SQL statements the current thread sends through Hibernate and jOOQ while it is open. It reads the debug
 * logs of both ({@code org.hibernate.SQL}, {@code org.jooq.tools.LoggerListener}), which are switched on only for that
 * time, so no data source proxy and no extra bean is needed. Statements run by triggers and {@code COMMIT} are not
 * seen.
 * <p>
 * The statements are kept without double quotes and without the {@code public.} schema prefix, which only some of
 * them have: {@code update public.test_item set ...} is collected as {@code update test_item set ...}, and jOOQ's
 * {@code from "public"."launch"} as {@code from launch}.
 */
public final class SqlStatements implements AutoCloseable {

  private static final String JOOQ_QUERY_PREFIX = "Executing query";

  /**
   * Collectors that are open now. The loggers are shared: they are switched to debug by the first collector and back
   * by the last one, so collectors of several threads may overlap.
   */
  private static final Object LOGGERS = new Object();
  private static int open;
  private static Level hibernateLevel;
  private static Level jooqLevel;
  private static boolean hibernateAdditive;
  private static boolean jooqAdditive;

  private final Logger hibernate = (Logger) LoggerFactory.getLogger("org.hibernate.SQL");
  private final Logger jooq = (Logger) LoggerFactory.getLogger("org.jooq.tools.LoggerListener");
  private final String thread;
  private final List<String> statements = Collections.synchronizedList(new ArrayList<>());

  private final AppenderBase<ILoggingEvent> appender = new AppenderBase<>() {
    @Override
    protected void append(ILoggingEvent event) {
      if (thread != null && !thread.equals(event.getThreadName())) {
        return;
      }
      String message = event.getFormattedMessage();
      if (event.getLoggerName().equals(hibernate.getName())) {
        statements.add(normalize(message));
      } else if (message.startsWith(JOOQ_QUERY_PREFIX)) {
        statements.add(normalize(message.substring(message.indexOf(':') + 1)));
      }
    }
  };

  private SqlStatements(String thread) {
    this.thread = thread;
    appender.setContext(hibernate.getLoggerContext());
    appender.start();
    synchronized (LOGGERS) {
      if (open++ == 0) {
        hibernateLevel = hibernate.getLevel();
        jooqLevel = jooq.getLevel();
        hibernateAdditive = hibernate.isAdditive();
        jooqAdditive = jooq.isAdditive();
      }
      for (Logger logger : List.of(hibernate, jooq)) {
        logger.setAdditive(false);
        logger.addAppender(appender);
        logger.setLevel(Level.DEBUG);
      }
    }
  }

  private static String normalize(String statement) {
    return statement.replace("\"", "").replace("public.", "").trim();
  }

  /**
   * Starts collecting the statements of the calling thread. Close it to stop.
   */
  public static SqlStatements capture() {
    return new SqlStatements(Thread.currentThread().getName());
  }

  /**
   * Starts collecting the statements of all threads, in the order they were logged. For counting what a parallel run
   * has sent.
   */
  public static SqlStatements captureAllThreads() {
    return new SqlStatements(null);
  }

  /**
   * The statements collected so far, in the order they were sent.
   */
  public List<String> list() {
    synchronized (statements) {
      return List.copyOf(statements);
    }
  }

  /**
   * The statements sent after the first statement that contains the given text.
   */
  public List<String> after(String text) {
    List<String> all = list();
    for (int i = 0; i < all.size(); i++) {
      if (all.get(i).contains(text)) {
        return all.subList(i + 1, all.size());
      }
    }
    throw new AssertionError("No statement with '" + text + "' in " + all);
  }

  /**
   * Number of collected statements that contain the given text.
   */
  public long count(String text) {
    return list().stream().filter(statement -> statement.contains(text)).count();
  }

  @Override
  public void close() {
    synchronized (LOGGERS) {
      hibernate.detachAppender(appender);
      jooq.detachAppender(appender);
      if (--open == 0) {
        hibernate.setLevel(hibernateLevel);
        jooq.setLevel(jooqLevel);
        hibernate.setAdditive(hibernateAdditive);
        jooq.setAdditive(jooqAdditive);
      }
    }
    appender.stop();
  }
}
