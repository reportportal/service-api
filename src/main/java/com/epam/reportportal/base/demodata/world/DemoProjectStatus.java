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
 * The demo data of a project, as {@code GET /v1/demo/{projectKey}} returns it.
 *
 * @param pack  the pack written in the project, or {@code null}
 * @param job   the queued or running demo data job of the project, or {@code null}
 * @param packs the packs a project can have, and whether the caller may write each
 */
public record DemoProjectStatus(String pack, DemoJobStatus job, List<Pack> packs) {

  /**
   * @param name    the pack: {@code start} (Quick sample) or {@code hero} (Full demo)
   * @param allowed {@code true} when the caller may generate and delete it
   */
  public record Pack(String name, boolean allowed) {

  }
}
