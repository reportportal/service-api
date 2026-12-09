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

package com.epam.reportportal.base.util;

import org.jspecify.annotations.Nullable;

/**
 * Prepares text that may carry client input for the server log.
 */
public final class LogSanitizer {

  private LogSanitizer() {
  }

  /**
   * Escapes CR and LF so the text cannot start a new log line.
   *
   * @param text text to log, may be {@code null}
   * @return the text with CR written as {@code \r} and LF as {@code \n}, or {@code null}
   */
  public static @Nullable String singleLine(@Nullable String text) {
    if (text == null) {
      return null;
    }
    return text.replace("\r", "\\r").replace("\n", "\\n");
  }
}
