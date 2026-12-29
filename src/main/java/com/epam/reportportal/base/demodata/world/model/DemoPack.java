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

/**
 * One pack of the world, with its small files loaded and its launch files listed. Launch files are read one at a time
 * through {@link com.epam.reportportal.base.demodata.world.DemoWorldReader#launches(DemoPack)}.
 *
 * @param name        pack name
 * @param settings    settings
 * @param dashboards  filters and dashboards
 * @param tms         TMS data
 * @param launchFiles paths of the launch files, in creation order
 * @param namePrefix  put before the name of every launch read through the reader; empty for the pack as bundled
 */
public record DemoPack(String name, DemoPackSettings settings, DemoDashboards dashboards, DemoTms tms,
                       List<String> launchFiles, String namePrefix) {

  /**
   * The pack as bundled, with its own names.
   */
  public DemoPack(String name, DemoPackSettings settings, DemoDashboards dashboards, DemoTms tms,
      List<String> launchFiles) {
    this(name, settings, dashboards, tms, launchFiles, "");
  }
}
