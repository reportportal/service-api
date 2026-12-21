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

package com.epam.reportportal.base.plugin;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import com.epam.reportportal.base.core.plugin.Pf4jPluginBox;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PluginStartUpServiceTest {

  @Mock
  private Pf4jPluginBox pluginBox;

  @InjectMocks
  private PluginStartUpService service;

  @Test
  @DisplayName("Should load the installed plugins and install nothing else")
  void loadPluginsWhenCalledShouldOnlyLoadInstalledPlugins() {
    // When
    service.loadPlugins();

    // Then
    verify(pluginBox).startUp();
    verifyNoMoreInteractions(pluginBox);
  }

  @Test
  @DisplayName("Should not propagate a runtime failure of the plugin loader")
  void loadPluginsWhenLoaderThrowsRuntimeExceptionShouldNotPropagate() {
    // Given
    doThrow(new IllegalStateException("loader exploded")).when(pluginBox).startUp();

    // When / Then
    assertThatCode(service::loadPlugins).doesNotThrowAnyException();
  }

  @Test
  @DisplayName("Should not propagate a linkage error of a plugin built for another platform")
  void loadPluginsWhenLoaderThrowsLinkageErrorShouldNotPropagate() {
    // Given
    doThrow(new NoClassDefFoundError("com/epam/ta/reportportal/Old")).when(pluginBox).startUp();

    // When / Then
    assertThatCode(service::loadPlugins).doesNotThrowAnyException();
  }
}
