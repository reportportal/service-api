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
 * {@code org.json}: teams, projects, people and the markers of generated objects.
 *
 * @param organization note on the organization (the existing one is used, never created)
 * @param teams        team key to its description
 * @param projects     projects of the export
 * @param people       people, without passwords
 * @param markers      markers by which generated objects are found and removed
 */
public record DemoOrg(String organization, Map<String, String> teams, List<Project> projects,
                      List<Person> people, Markers markers) {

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
   * A demo person.
   *
   * @param ref        symbolic reference {@code user:<key>}
   * @param fullName   full name
   * @param email      email
   * @param externalId external id with the user marker prefix
   * @param orgRole    organization role ({@code MEMBER}, {@code MANAGER})
   * @param projects   project slug to project role ({@code EDITOR}, {@code VIEWER})
   * @param team       team key, may be empty
   * @param role       description of the person's role
   */
  public record Person(String ref, String fullName, String email, String externalId, String orgRole,
                       Map<String, String> projects, String team, String role) {

  }

  /**
   * Markers of generated objects.
   *
   * @param launchUuidPrefix        prefix of launch uuids
   * @param caseExternalIdPrefix    prefix of TMS case external ids
   * @param folderDescriptionPrefix prefix of TMS folder descriptions
   * @param planDescriptionPrefix   prefix of TMS plan descriptions
   * @param userExternalIdPrefix    prefix of user external ids
   * @param dashboardsAndFilters    marker in filter and dashboard descriptions
   */
  public record Markers(String launchUuidPrefix, String caseExternalIdPrefix, String folderDescriptionPrefix,
                        String planDescriptionPrefix, String userExternalIdPrefix, String dashboardsAndFilters) {

  }
}
