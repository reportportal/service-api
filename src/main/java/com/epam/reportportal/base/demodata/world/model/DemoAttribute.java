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

/**
 * An attribute of a launch, an item, a test case or a run, as written by the demo export. A value-less attribute (a
 * tag) has a {@code null} value.
 *
 * @param key    attribute key, may be {@code null} for a value-only attribute
 * @param value  attribute value, may be {@code null} for a tag
 * @param system {@code true} for system attributes (format /2); absent in older files
 */
public record DemoAttribute(String key, String value, Boolean system) {

  /**
   * @return {@code true} only when the export marks the attribute as a system one
   */
  public boolean isSystem() {
    return Boolean.TRUE.equals(system);
  }
}
