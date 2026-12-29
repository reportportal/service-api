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
 * One launch file {@code packs/<pack>/launches/NNN-<stream>-<label>.json}.
 *
 * @param ref           symbolic reference {@code launch:<pack>/<stream>/<label>}
 * @param stream        stream key
 * @param name          launch name
 * @param mode          launch mode ({@code DEFAULT} or {@code DEBUG})
 * @param marker        human-readable note on the marker uuid
 * @param description   markdown description, may hold {@code ${case:KEY}} placeholders
 * @param attributes    launch attributes; exactly one has the key {@code build}
 * @param startOffsetMs start time, milliseconds from T0
 * @param endOffsetMs   end time, milliseconds from T0
 * @param items         items in creation order
 */
public record DemoLaunchFile(String ref, String stream, String name, String mode, String marker,
                             String description, List<DemoAttribute> attributes, long startOffsetMs,
                             long endOffsetMs, List<DemoItem> items) {

  /**
   * Key of the launch attribute that, with the launch name, identifies a launch in a pack.
   */
  public static final String BUILD_KEY = "build";

  /**
   * @param newName the launch name
   * @return this launch file with another name
   */
  public DemoLaunchFile withName(String newName) {
    return new DemoLaunchFile(ref, stream, newName, mode, marker, description, attributes, startOffsetMs, endOffsetMs,
        items);
  }

  /**
   * @return the value of the single {@code build} attribute, or {@code null} when there is none or more than one
   */
  public String build() {
    List<String> builds = attributes == null ? List.of()
        : attributes.stream().filter(a -> BUILD_KEY.equals(a.key())).map(DemoAttribute::value).toList();
    return builds.size() == 1 ? builds.getFirst() : null;
  }
}
