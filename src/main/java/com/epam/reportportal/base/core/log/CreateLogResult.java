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

package com.epam.reportportal.base.core.log;

/**
 * Outcome of one log of a batch request: either the UUID of the accepted log or the error.
 *
 * @param id    UUID of the log, {@code null} if it was not accepted
 * @param error reason of the refusal, {@code null} if the log was accepted
 */
public record CreateLogResult(String id, RuntimeException error) {

  public static CreateLogResult accepted(String id) {
    return new CreateLogResult(id, null);
  }

  public static CreateLogResult failed(RuntimeException error) {
    return new CreateLogResult(null, error);
  }

  public boolean isFailed() {
    return error != null;
  }
}
