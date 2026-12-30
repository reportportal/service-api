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

package com.epam.reportportal.base.infrastructure.persistence.dao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.epam.reportportal.base.core.item.TestItemService;
import com.epam.reportportal.base.infrastructure.persistence.dao.LogTargetResolver.LogTarget;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.ws.BaseMvcTest;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.jdbc.Sql;

@Sql("/db/log/log-batch-fill.sql")
class LogTargetResolverTest extends BaseMvcTest {

  @Autowired
  private LogTargetResolver resolver;

  @Autowired
  private TestItemRepository testItemRepository;

  @Autowired
  private TestItemService testItemService;

  @ParameterizedTest
  @ValueSource(strings = {"log-batch-suite", "log-batch-step", "log-batch-retry",
      "log-batch-foreign-step", "log-batch-child"})
  void findsTheSameLaunchAsTheEntityPath(String uuid) {
    var item = testItemRepository.findByUuid(uuid).orElseThrow();
    var launch = testItemService.getEffectiveLaunch(item);

    assertThat(resolver.findItems(List.of(uuid)).get(uuid)).contains(
        new LogTarget(item.getItemId(), launch.getId(), launch.getUuid(), launch.getProjectId()));
  }

  @Test
  void itemWithoutLaunchIsFoundWithoutLaunch() {
    var item = testItemRepository.findByUuid("log-batch-orphan").orElseThrow();
    assertThatThrownBy(() -> testItemService.getEffectiveLaunch(item))
        .isInstanceOf(ReportPortalException.class);

    assertThat(resolver.findItems(List.of("log-batch-orphan")).get("log-batch-orphan"))
        .contains(new LogTarget(9804L, null, null, null));
  }

  @Test
  void findsLaunchesAndReportsMissingOnes() {
    var launches = resolver.findLaunches(Arrays.asList("log-batch-launch", null, "unknown"));

    assertThat(launches.get("log-batch-launch"))
        .contains(new LogTarget(null, 9800L, "log-batch-launch", 2L));
    assertThat(launches.isMissing("unknown")).isTrue();
    assertThat(launches.get(null)).isEmpty();
  }
}
