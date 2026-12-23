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

package com.epam.reportportal.base.demodata.world.model;

import java.util.List;

/**
 * The defect decision of an item.
 *
 * @param type    a built-in locator ({@code pb001}, {@code ab001}, {@code si001}, {@code nd001}, {@code ti001},
 *                {@code NOT_ISSUE}) or {@code subtype:<long name>} of a sub-type in the pack settings
 * @param comment defect comment, may be empty
 * @param tickets ticket keys of {@code tickets.json}
 */
public record DemoIssue(String type, String comment, List<String> tickets) {

  /**
   * Prefix of a reference to a defect sub-type of the pack settings.
   */
  public static final String SUBTYPE_PREFIX = "subtype:";

  /**
   * @return the sub-type long name, or {@code null} when the type is a built-in locator
   */
  public String subtypeName() {
    return type != null && type.startsWith(SUBTYPE_PREFIX) ? type.substring(SUBTYPE_PREFIX.length()) : null;
  }
}
