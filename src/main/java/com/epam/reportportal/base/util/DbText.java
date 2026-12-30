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

import javax.annotation.Nullable;

/**
 * Prepares texts reported by clients for the database.
 */
public final class DbText {

  private static final char NUL = '\0';
  private static final char REPLACEMENT = '\uFFFD';

  private DbText() {
    //static only
  }

  /**
   * Replaces U+0000, the only character that PostgreSQL refuses in a text, with U+FFFD, as the client libraries do.
   * Call it after {@code trim()}, which has always cut U+0000 at the ends of names and descriptions, and before a hash
   * or a unique id is calculated from the text.
   *
   * @param text text from a client
   * @return the same object if there is nothing to replace
   */
  @Nullable
  public static String clean(@Nullable String text) {
    return text == null || text.indexOf(NUL) < 0 ? text : text.replace(NUL, REPLACEMENT);
  }
}
