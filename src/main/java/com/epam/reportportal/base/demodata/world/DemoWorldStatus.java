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

import java.util.List;

/**
 * The demo world of an organization, as {@code GET /v1/demo/world} returns it.
 *
 * @param organization the organization
 * @param generated    {@code true} when every project the world creates exists
 * @param projects     the projects of the world
 * @param blockers     what makes a generation answer 409 now, as sentences for the user; empty when it may start
 * @param job          the queued or running world job of the organization, or {@code null}
 */
public record DemoWorldStatus(Organization organization, boolean generated, List<Project> projects,
                              List<String> blockers, DemoJobStatus job) {

  /**
   * @param id   organization id
   * @param name organization name
   * @param slug organization slug
   */
  public record Organization(Long id, String name, String slug) {

  }

  /**
   * @param name   project name
   * @param slug   project slug
   * @param pack   the demo data of the project
   * @param exists {@code true} when the organization has a project with this slug
   * @param demo   {@code true} when that project holds the demo data of its pack
   */
  public record Project(String name, String slug, String pack, boolean exists, boolean demo) {

  }
}
