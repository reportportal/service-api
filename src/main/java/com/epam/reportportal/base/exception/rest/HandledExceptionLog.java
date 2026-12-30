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

import java.util.Arrays;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.http.HttpStatusCode;

/**
 * Logs exceptions which are answered with an error response.
 *
 * <p>A client error (4xx) is part of normal work: one WARN line with the exception, its place in the application code
 * and its root cause; the stack trace is logged at DEBUG. Everything else is logged at ERROR with the stack trace.
 */
final class HandledExceptionLog {

  private static final String APPLICATION_PACKAGE = "com.epam.reportportal.";
  private static final String VALIDATION_PACKAGE = "com.epam.reportportal.base.infrastructure.rules.";

  private HandledExceptionLog() {
    // static only
  }

  static void log(Logger logger, HttpStatusCode status, Exception ex) {
    if (!status.is4xxClientError()) {
      logger.error(ex.getMessage(), ex);
      return;
    }
    Throwable rootCause = NestedExceptionUtils.getRootCause(ex);
    logger.warn("{} {}: {}{}{}", status.value(), ex.getClass().getName(), ex.getMessage(), location(ex),
        rootCause == null ? "" : ", caused by " + rootCause);
    logger.debug("Stack trace of the client error", ex);
  }

  /**
   * First application frame, without the validation helpers that throw on behalf of their caller.
   */
  private static String location(Exception ex) {
    return Stream.ofNullable(ex.getStackTrace())
        .flatMap(Arrays::stream)
        .filter(frame -> frame.getClassName().startsWith(APPLICATION_PACKAGE)
            && !frame.getClassName().startsWith(VALIDATION_PACKAGE))
        .findFirst()
        .map(frame -> " at " + frame)
        .orElse("");
  }
}
