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
import java.util.Map;

/**
 * {@code packs/<pack>/settings.json}: project attributes, defect sub-types and pattern rules.
 *
 * @param projectAttributes project attribute name to value
 * @param defectTypes       defect sub-types, created before the launches
 * @param patterns          pattern rules
 */
public record DemoPackSettings(Map<String, String> projectAttributes, List<DefectType> defectTypes,
                               List<Pattern> patterns) {

  /**
   * A defect sub-type, referred to from issues as {@code subtype:<longName>}.
   *
   * @param group     defect group ({@code product_bug}, {@code automation_bug}, {@code system_issue}, ...)
   * @param longName  long name
   * @param shortName short name
   * @param color     hex color
   */
  public record DefectType(String group, String longName, String shortName, String color) {

  }

  /**
   * A pattern rule.
   *
   * @param name    rule name
   * @param type    {@code STRING} or {@code REGEX}
   * @param value   the pattern
   * @param enabled {@code true} when the rule is on
   */
  public record Pattern(String name, String type, String value, boolean enabled) {

  }
}
