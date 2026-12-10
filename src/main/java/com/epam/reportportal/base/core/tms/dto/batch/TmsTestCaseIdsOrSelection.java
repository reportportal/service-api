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

package com.epam.reportportal.base.core.tms.dto.batch;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import java.util.List;
import org.apache.commons.collections4.CollectionUtils;

/**
 * A batch request on test cases that takes either a list of test case IDs or a "select all"
 * selection, never both.
 */
public interface TmsTestCaseIdsOrSelection {

  /**
   * Test case IDs of the request.
   *
   * @return the IDs, may be {@code null}
   */
  List<Long> getTestCaseIds();

  /**
   * "Select all" selection of the request.
   *
   * @return the selection, may be {@code null}
   */
  TmsBatchSelectionRQ getSelection();

  /**
   * Exactly one of the test case IDs and the selection is given.
   *
   * @return true when the request is valid
   */
  @JsonIgnore
  @Schema(hidden = true)
  @AssertTrue(message = "Either test case IDs or a selection must be provided, not both")
  default boolean isTestCaseIdsOrSelectionPresent() {
    return CollectionUtils.isNotEmpty(getTestCaseIds()) != (getSelection() != null);
  }
}
