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

package com.epam.reportportal.base.exception.rest;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.epam.reportportal.base.exception.ExceptionMappings;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

class HandledExceptionLogTest {

  private final Logger logger = (Logger) LoggerFactory.getLogger("com.epam.reportportal.base.exception.rest");
  private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
  private Level originalLevel;

  @BeforeEach
  void attachAppender() {
    originalLevel = logger.getLevel();
    logger.setLevel(Level.INFO);
    appender.start();
    logger.addAppender(appender);
  }

  @AfterEach
  void detachAppender() {
    logger.detachAppender(appender);
    logger.setLevel(originalLevel);
  }

  @Test
  void clientErrorIsOneWarningWithoutStackTrace() {
    var ex = new ReportPortalException(ErrorType.LAUNCH_NOT_FOUND, "42");

    assertThat(new ReportPortalExceptionResolver().resolveError(ex).httpStatus().value()).isEqualTo(404);

    assertThat(appender.list).singleElement().satisfies(event -> {
      assertThat(event.getLevel()).isEqualTo(Level.WARN);
      assertThat(event.getThrowableProxy()).isNull();
      assertThat(event.getFormattedMessage()).contains("404", "ReportPortalException", ex.getMessage(),
          "HandledExceptionLogTest");
    });
  }

  @Test
  void rootCauseOfClientErrorIsKept() {
    var ex = new IllegalArgumentException("bad", new IllegalStateException("real reason"));

    var error = new DefaultErrorResolver(ExceptionMappings.DEFAULT_MAPPING).resolveError(ex);

    assertThat(error.httpStatus().value()).isEqualTo(400);
    assertThat(appender.list).singleElement().satisfies(event -> {
      assertThat(event.getLevel()).isEqualTo(Level.WARN);
      assertThat(event.getFormattedMessage()).contains("bad", "real reason");
    });
  }

  @Test
  void serverErrorKeepsLevelAndStackTrace() {
    var error = new DefaultErrorResolver(ExceptionMappings.DEFAULT_MAPPING).resolveError(new IllegalStateException("x"));
    new ReportPortalExceptionResolver().resolveError(new ReportPortalException("y"));

    assertThat(error.httpStatus().value()).isEqualTo(500);
    assertThat(appender.list).hasSize(2).allSatisfy(event -> {
      assertThat(event.getLevel()).isEqualTo(Level.ERROR);
      assertThat(event.getThrowableProxy()).isNotNull();
    });
  }
}
