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

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The {@code ${case:KEY}} placeholders of the export. Where the data shows the id of a library case (the
 * {@code tms_id} attribute, descriptions, release-gate lines), the export holds a placeholder that the generator
 * replaces with the display id of the case with external id {@code demo:KEY} once the TMS library is written, or with
 * the key itself without a library.
 */
public final class DemoCasePlaceholders {

  /**
   * A placeholder; group 1 is the case key.
   */
  public static final Pattern PATTERN = Pattern.compile("\\$\\{case:([^}]+)}");

  private DemoCasePlaceholders() {
  }

  /**
   * @param text any text, may be {@code null}
   * @return the case keys of the placeholders in the text, in order of first appearance
   */
  public static Set<String> keys(String text) {
    Set<String> keys = new LinkedHashSet<>();
    if (text != null) {
      Matcher matcher = PATTERN.matcher(text);
      while (matcher.find()) {
        keys.add(matcher.group(1));
      }
    }
    return keys;
  }

  /**
   * Replaces every placeholder of the text.
   *
   * @param text      any text, may be {@code null}
   * @param displayId case key to the text that replaces its placeholder, e.g. the display id of the case or the key
   *                  itself when there is no library
   * @return the text without placeholders, or {@code null} for {@code null}
   */
  public static String replace(String text, UnaryOperator<String> displayId) {
    if (text == null || !text.contains("${case:")) {
      return text;
    }
    return PATTERN.matcher(text).replaceAll(m -> Matcher.quoteReplacement(displayId.apply(m.group(1))));
  }
}
