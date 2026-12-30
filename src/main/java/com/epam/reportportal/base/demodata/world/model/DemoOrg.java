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

package com.epam.reportportal.base.demodata.world.model;

import java.util.List;
import java.util.Map;

/**
 * {@code org.json}: teams, projects and the markers of generated objects.
 *
 * @param organization note on the organization (the existing one is used, never created)
 * @param teams        team key to its description
 * @param projects     projects of the export
 * @param markers      markers by which generated objects are found and removed
 */
public record DemoOrg(String organization, Map<String, String> teams, List<Project> projects,
                      Markers markers) {

  /**
   * A project of the world.
   *
   * @param slug               project slug
   * @param name               project name
   * @param pack               the pack written into it
   * @param createdByGenerator {@code true} when the generator creates the project
   */
  public record Project(String slug, String name, String pack, boolean createdByGenerator) {

  }

  /**
   * Markers of generated objects.
   *
   * @param launchUuidPrefix        prefix of launch uuids
   * @param caseExternalIdPrefix    prefix of TMS case external ids
   * @param folderDescriptionPrefix prefix of TMS folder descriptions
   * @param planDescriptionPrefix   prefix of TMS plan descriptions
   * @param dashboardsAndFilters    marker in filter and dashboard descriptions
   */
  public record Markers(String launchUuidPrefix, String caseExternalIdPrefix, String folderDescriptionPrefix,
                        String planDescriptionPrefix, String dashboardsAndFilters) {

  }
}
