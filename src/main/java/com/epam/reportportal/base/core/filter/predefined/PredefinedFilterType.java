/*
 * Copyright 2025 EPAM Systems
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

package com.epam.reportportal.base.core.filter.predefined;

import java.util.Arrays;
import java.util.Optional;

/**
 * Named shortcuts for ad-hoc filter query parameters.
 *
 * @author <a href="mailto:pavel_bortnik@epam.com">Pavel Bortnik</a>
 */
public enum PredefinedFilterType {

  COLLAPSED("collapsed"),
  USERS("users"),
  ACTIVITIES("activities"),
  TEST_CASE_ACTIVITIES("testCaseActivities");

  private String type;

  PredefinedFilterType(String type) {
    this.type = type;
  }

  public static Optional<PredefinedFilterType> fromString(String value) {
    return Arrays.stream(PredefinedFilterType.values())
        .filter(it -> it.getType().equalsIgnoreCase(value)).findFirst();
  }

  public String getType() {
    return type;
  }
}
