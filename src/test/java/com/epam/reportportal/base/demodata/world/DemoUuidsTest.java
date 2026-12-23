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

import org.junit.jupiter.api.Test;

/**
 * The expected values were computed with the demo kit itself (rp-demo-stand, demo-kit/demo-seed/demo_world.py,
 * 2026-12-23):
 *
 * <pre>
 * python3 -I -B -c "import sys; sys.path.insert(0, 'demo-kit/demo-seed'); import demo_world as w;
 *   print(w.demo_uuid('getting-started', 'API Tests', '5.14.0-b243'))"
 * </pre>
 * and the same call for every vector below.
 */
class DemoUuidsTest {

  @Test
  void launchUuidMatchesKit() {
    assertThat(DemoUuids.launchUuid("getting-started", "API Tests", "5.14.0-b243"))
        .isEqualTo("de30da7a-8119-46a6-8afc-017afc06d714");
    assertThat(DemoUuids.launchUuid("quality-hub", "Web E2E - Playwright (PR)", "5.14.0-pr1190"))
        .isEqualTo("de30da7a-4cec-4580-8caf-022d4f7de149");
  }

  @Test
  void manualRunUuidWithIntegerT0MatchesKit() {
    assertThat(DemoUuids.demoUuid("getting-started", "manual", "Getting Started - Sprint 26 - manual", 1800000000L))
        .isEqualTo("de30da7a-c809-4334-8042-8f8f7d960567");
  }

  @Test
  void nonAsciiPartsAreHashedAsUtf8() {
    assertThat(DemoUuids.demoUuid("auto-analyzer", "Тесты — ünïcödé ✓", "b1"))
        .isEqualTo("de30da7a-f17b-4ca9-8b97-2fd25b04c675");
  }

  @Test
  void singleAndNoParts() {
    assertThat(DemoUuids.demoUuid("x")).isEqualTo("de30da7a-2d71-4642-8726-b04401627ca9");
    assertThat(DemoUuids.demoUuid()).isEqualTo("de30da7a-e3b0-4442-88fc-1c149afbf4c8");
  }

  @Test
  void floatingPointPartIsRejected() {
    assertThatThrownBy(() -> DemoUuids.demoUuid("p", 1800000000.0)).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void prefixCheck() {
    assertThat(DemoUuids.isDemoUuid(DemoUuids.demoUuid("a"))).isTrue();
    assertThat(DemoUuids.isDemoUuid("de30da7b-0000-4000-8000-000000000000")).isFalse();
    assertThat(DemoUuids.isDemoUuid(null)).isFalse();
  }
}
