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

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * "Select all" of a batch request: every item of a list, except the excluded ones. The server
 * resolves the items with the filter of the list in the transaction of the batch action, so the
 * action applies to the items the list shows. A batch request takes either a selection or a list
 * of IDs.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "All items of a list except the excluded ones")
public class TmsBatchSelectionRQ {

  @AssertTrue(message = "selection.selectAll must be true")
  @Schema(description = "Must be true: the selection covers every item of the list",
      requiredMode = Schema.RequiredMode.REQUIRED)
  private boolean selectAll;

  @Schema(description = "The filter parameters of the list request, by parameter name, for "
      + "example {\"filter.eq.testFolderId\": [\"12\"], \"filter.cnt.name\": [\"login\"]}. "
      + "Without a filter the selection covers the whole list.")
  private Map<String, List<String>> filter;

  @Schema(description = "IDs the user unchecked after selecting all")
  private List<@NotNull Long> excludedIds;

  @Schema(description = "The selection is of the test case list of this test plan (the Test Plan "
      + "page) instead of the Test Case Library list")
  private Long testPlanId;

  @Schema(description = "Only the test cases whose last execution in the test plan of the "
      + "selection did not pass or fail, as the \"uncovered tests only\" option of Add to Launch")
  private boolean uncoveredOnly;
}
