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

package com.epam.reportportal.base.core.launch.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class LinkGeneratorTest {

  private final LinkGenerator linkGenerator = new LinkGenerator(mock(InstanceBaseUrlStore.class));

  @BeforeEach
  void setUp() {
    ReflectionTestUtils.setField(linkGenerator, "pathValue", "/");
    ReflectionTestUtils.setField(linkGenerator, "uiBaseUrl", "");
  }

  @Test
  void configuredUiBaseUrlIsUsedWithoutTrailingSlash() {
    ReflectionTestUtils.setField(linkGenerator, "uiBaseUrl", " https://rp.example.com/ ");

    assertEquals(Optional.of("https://rp.example.com"), linkGenerator.configuredUiBaseUrl());
  }

  @Test
  void noUiBaseUrlMeansNoLinkRatherThanTheRequestHost() {
    assertTrue(linkGenerator.configuredUiBaseUrl().isEmpty());
  }

  @Test
  void missingUiBaseUrlAtStartupDoesNotFail() {
    linkGenerator.checkUiBaseUrl();
    ReflectionTestUtils.setField(linkGenerator, "uiBaseUrl", "https://rp.example.com");
    linkGenerator.checkUiBaseUrl();
  }
}
