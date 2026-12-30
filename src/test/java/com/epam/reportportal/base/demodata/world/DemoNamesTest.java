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

import com.epam.reportportal.base.demodata.world.model.DemoPack;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;
import tools.jackson.databind.json.JsonMapper;

class DemoNamesTest {

  private final DemoWorldReader reader =
      new DemoWorldReader(JsonMapper.builder().build(), new DefaultResourceLoader(), DemoWorldReader.DEFAULT_LOCATION);

  @Test
  void aNameMatchesWithOrWithoutANumberSuffix() {
    assertThat(DemoNames.matches("Demo Login", "Demo Login")).isTrue();
    assertThat(DemoNames.matches("Demo Login_1", "Demo Login")).isTrue();
    assertThat(DemoNames.matches("Demo Login_12", "Demo Login")).isTrue();
    assertThat(DemoNames.matches("Demo Login_", "Demo Login")).isFalse();
    assertThat(DemoNames.matches("Demo Login_0", "Demo Login")).isFalse();
    assertThat(DemoNames.matches("Demo Login_x", "Demo Login")).isFalse();
    assertThat(DemoNames.matches("Demo Login 2", "Demo Login")).isFalse();
    assertThat(DemoNames.matches("Login", "Demo Login")).isFalse();
  }

  @Test
  void everyNameButTheWidgetsGetsThePrefix() {
    DemoPack pack = reader.pack("start");
    DemoPack prefixed = DemoNames.prefixed(pack);

    assertThat(reader.launches(prefixed).map(f -> f.name())).allMatch(n -> n.startsWith("Demo "));
    assertThat(prefixed.dashboards().filters()).allMatch(f -> f.name().startsWith("Demo "));
    assertThat(prefixed.dashboards().dashboards()).allMatch(d -> d.name().startsWith("Demo "));
    assertThat(prefixed.dashboards().dashboards().getFirst().widgets())
        .allMatch(w -> !w.name().startsWith("Demo "))
        .allMatch(w -> w.filters().stream().allMatch(f -> f.startsWith("Demo ")));
    assertThat(prefixed.tms().folders()).allMatch(f -> f.name().startsWith("Demo "));
    assertThat(prefixed.tms().cases()).allMatch(c -> c.name().startsWith("Demo "));
    assertThat(prefixed.tms().milestones()).allMatch(m -> m.name().startsWith("Demo "));
    assertThat(prefixed.tms().plans()).allMatch(p -> p.name().startsWith("Demo "));
    assertThat(prefixed.tms().runs()).allMatch(r -> r.name().startsWith("Demo "));
    assertThat(prefixed.settings().patterns()).allMatch(p -> p.name().startsWith("Demo "));
    assertThat(prefixed.tms().cases().getFirst().externalId()).isEqualTo(pack.tms().cases().getFirst().externalId());
  }
}
