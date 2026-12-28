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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The expansions follow the kit's {@code rp_dashboards.resolve_fields}.
 */
class DemoWidgetFieldsTest {

  private static final Map<String, Map<String, String>> SUBTYPES = Map.of(
      "system_issue", Map.of("System Issue", "si001", "Environment Down", "si_b2", "CI / Infrastructure", "si_a1"),
      "product_bug", Map.of("Product Bug", "pb001"));

  @Test
  void macros() {
    assertThat(DemoWidgetFields.resolve(List.of("@executions", "@defect_totals"), SUBTYPES)).containsExactly(
        "statistics$executions$total", "statistics$executions$passed", "statistics$executions$failed",
        "statistics$executions$skipped", "statistics$defects$product_bug$total",
        "statistics$defects$automation_bug$total", "statistics$defects$system_issue$total",
        "statistics$defects$no_defect$total", "statistics$defects$to_investigate$total");
  }

  @Test
  void shorthandAndDuplicates() {
    assertThat(DemoWidgetFields.resolve(List.of("executions.failed", "statistics$executions$failed",
        "defects.product_bug.total", "defects.product_bug.default", "defects.system_issue.@Environment Down",
        "defects.system_issue.si_x", "startTime"), SUBTYPES)).containsExactly(
        "statistics$executions$failed", "statistics$defects$product_bug$total",
        "statistics$defects$product_bug$pb001", "statistics$defects$system_issue$si_b2",
        "statistics$defects$system_issue$si_x", "startTime");
  }

  @Test
  void subtypesOfAGroupBuiltInFirstThenByLocator() {
    assertThat(DemoWidgetFields.resolve(List.of("defects.system_issue.*"), SUBTYPES)).containsExactly(
        "statistics$defects$system_issue$si001", "statistics$defects$system_issue$si_a1",
        "statistics$defects$system_issue$si_b2");
    assertThat(DemoWidgetFields.resolve(List.of("@defect_subtypes"), SUBTYPES)).hasSize(7)
        .startsWith("statistics$defects$product_bug$pb001", "statistics$defects$automation_bug$ab001");
  }

  @Test
  void unknownGroupOrSubtype() {
    assertThatThrownBy(() -> DemoWidgetFields.resolve(List.of("defects.bugs.total"), SUBTYPES))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> DemoWidgetFields.resolve(List.of("defects.product_bug.@Nope"), SUBTYPES))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
