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

/**
 * Receives the progress of a demo pack write. Calls come from the writing thread, in order.
 */
public interface DemoProgress {

  /**
   * Ignores every call.
   */
  DemoProgress NONE = new DemoProgress() {
  };

  /**
   * A step starts.
   *
   * @param step the step: {@code settings}, {@code library}, {@code launches}, {@code dashboards} or {@code tms}
   */
  default void step(String step) {
  }

  /**
   * A launch is written.
   *
   * @param done  launches written so far
   * @param total launches of the pack
   */
  default void launch(int done, int total) {
  }

  /**
   * Something the user should know about the result, e.g. a pack that is not bundled.
   *
   * @param note a sentence
   */
  default void note(String note) {
  }
}
