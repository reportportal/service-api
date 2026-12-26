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

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The state of a demo world job, as {@code GET /v1/demo/jobs/{id}} returns it.
 *
 * @param id            job id
 * @param kind          what the job does: {@code start-pack}, {@code hero-pack}, {@code world} or {@code world-delete}
 * @param projectKey    the target project
 * @param state         {@code QUEUED}, {@code RUNNING}, {@code DONE}, {@code FAILED} or {@code ROLLED_BACK}
 * @param step          the current or last step
 * @param steps         steps started so far, in order
 * @param launchesDone  launches written so far
 * @param launchesTotal launches of the pack, 0 until the launch step starts
 * @param counts        what the job wrote (when done) or removed again (when rolled back)
 * @param notes         sentences about the result, e.g. packs that are not bundled
 * @param message       the error message of a failed job
 * @param submittedAt   when the job was submitted
 * @param finishedAt    when it ended, or {@code null}
 */
public record DemoJobStatus(UUID id, String kind, String projectKey, State state, String step, List<String> steps,
                            int launchesDone, int launchesTotal, Map<String, Long> counts, List<String> notes,
                            String message,
                            Instant submittedAt, Instant finishedAt) {

  /**
   * States of a job.
   */
  public enum State {
    QUEUED, RUNNING, DONE, FAILED, ROLLED_BACK;

    /**
     * @return {@code true} for a state the job does not leave
     */
    public boolean isFinal() {
      return this == DONE || this == FAILED || this == ROLLED_BACK;
    }
  }
}
