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

package com.epam.reportportal.base.plugin;

import com.epam.reportportal.base.core.plugin.Pf4jPluginBox;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * Loads the already installed plugins on application startup. Nothing is installed by default: plugins arrive only
 * through manual upload or the marketplace.
 *
 * <p>Runs after the application context has finished refreshing and readiness probes can pass, on
 * the single plugin-startup thread rather than the one that raised the event — nothing here delays readiness, however
 * slow a plugin is to load.
 *
 * @author <a href="mailto:pavel_bortnik@epam.com">Pavel Bortnik</a>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PluginStartUpService {

  private final Pf4jPluginBox pluginBox;

  /**
   * Loads every installed plugin. Never throws: an exception here would only reach the async executor's handler, and
   * the service is healthy without the plugins.
   */
  @Async("pluginStartupExecutor")
  @EventListener(ApplicationReadyEvent.class)
  public void loadPlugins() {
    try {
      pluginBox.startUp();
    } catch (RuntimeException | LinkageError e) {
      log.error("Loading the installed plugins failed: {}", e.toString());
    }
  }
}
