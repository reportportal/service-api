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

import com.epam.reportportal.base.demodata.world.model.DemoTms;
import java.util.List;
import org.junit.jupiter.api.Test;

class DemoWorldTmsRunWriterTest {

  private static DemoTms.Run run(String kind, String description) {
    return new DemoTms.Run("run:r", "r", "plan:p", kind, "5.14.0-b247", 0L, null, null, List.of(), List.of(),
        List.of(), description);
  }

  @Test
  void exportedDescriptionWins() {
    assertThat(DemoWorldTmsRunWriter.description(run("sync", "From the kit."), "Plan")).isEqualTo("From the kit.");
  }

  @Test
  void kitTextsWhenTheExportHasNone() {
    assertThat(DemoWorldTmsRunWriter.description(run("sync", null), "Plan")).isEqualTo(
        "Nightly automated results of build `5.14.0-b247` recorded in the plan *Plan*: the same outcomes the nightly "
            + "launches show. Demo data.");
    assertThat(DemoWorldTmsRunWriter.description(run("manual", null), "Plan"))
        .isEqualTo("Manual run of *Plan* on build `5.14.0-b247`. Demo data.");
  }
}
