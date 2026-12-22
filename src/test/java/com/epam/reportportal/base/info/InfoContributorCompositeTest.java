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

package com.epam.reportportal.base.info;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.info.Info;

class InfoContributorCompositeTest {

  private static final ExtensionContributor SERVER_SETTINGS =
      () -> Map.of("result", Map.of("server.password.min.length", "12"));
  private static final ExtensionContributor TMS_LIMITS =
      () -> Map.of("result", Map.of("tms.add-by-folder.max-test-cases.launch", 50000));
  private static final ExtensionContributor PLUGINS =
      () -> Map.of("extension", List.of("plugin"));

  @Test
  void mergesMapsUnderTheSameKeyInAnyOrder() {
    var expected = Map.of(
        "result", Map.of("server.password.min.length", "12",
            "tms.add-by-folder.max-test-cases.launch", 50000),
        "extension", List.of("plugin"));

    assertEquals(expected, extensions(SERVER_SETTINGS, TMS_LIMITS, PLUGINS));
    assertEquals(expected, extensions(PLUGINS, TMS_LIMITS, SERVER_SETTINGS));
  }

  @Test
  void rejectsDuplicateKeysThatAreNotBothMaps() {
    ExtensionContributor otherPlugins = () -> Map.of("extension", List.of("other"));

    assertThrows(IllegalStateException.class, () -> extensions(PLUGINS, otherPlugins));
  }

  @Test
  void rejectsTheSameEntryFromTwoContributors() {
    ExtensionContributor otherSettings = () -> Map.of("result",
        Map.of("server.password.min.length", "8"));

    assertThrows(IllegalStateException.class, () -> extensions(SERVER_SETTINGS, otherSettings));
  }

  private static Object extensions(ExtensionContributor... contributors) {
    var builder = new Info.Builder();
    new InfoContributorComposite(List.of(contributors)).contribute(builder);
    return builder.build().get("extensions");
  }
}
