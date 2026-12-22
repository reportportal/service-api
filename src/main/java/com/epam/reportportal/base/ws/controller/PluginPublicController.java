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

package com.epam.reportportal.base.ws.controller;

import com.epam.reportportal.base.core.integration.plugin.GetPluginHandler;
import com.epam.reportportal.base.core.integration.plugin.binary.PluginFilesProvider;
import com.epam.reportportal.base.infrastructure.persistence.entity.attachment.BinaryData;
import com.epam.reportportal.base.model.integration.IntegrationTypeResource;
import com.epam.reportportal.base.util.BinaryDataResponseWriter;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Unauthenticated or public plugin metadata and download endpoints.
 *
 * @author <a href="mailto:ivan_budayeu@epam.com">Ivan Budayeu</a>
 */
@RestController
@RequestMapping(value = "/v1/plugin/public")
@RequiredArgsConstructor
@Tag(name = "Plugin Public", description = "Plugins Public API collection")
public class PluginPublicController {

  private final PluginFilesProvider pluginPublicFilesProvider;
  private final BinaryDataResponseWriter binaryDataResponseWriter;
  private final GetPluginHandler getPluginHandler;

  @GetMapping(value = "/{pluginName}/file/{name}")
  @ResponseStatus(HttpStatus.OK)
  @Operation(summary = "Get public plugin file without authentication")
  public void getPublicFile(@PathVariable(value = "pluginName") String pluginName,
      @PathVariable(value = "name") String fileName, HttpServletResponse response) {
    final BinaryData binaryData = pluginPublicFilesProvider.load(pluginName, fileName);
    binaryDataResponseWriter.write(binaryData, response);
  }

  @GetMapping
  @ResponseStatus(HttpStatus.OK)
  @Operation(summary = "Get all available public plugins")
  public List<IntegrationTypeResource> getPlugins() {
    return getPluginHandler.getPublicPlugins();
  }
}
