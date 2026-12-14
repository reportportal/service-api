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

package com.epam.reportportal.base.core.tms.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;
import org.apache.commons.collections4.CollectionUtils;

/**
 * Creates a test plan and, optionally, adds test cases to it in the same operation. Without
 * {@code testCaseIds} and {@code folderIds} it is a plain {@link TmsTestPlanRQ}.
 */
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@Schema(description = "Test plan to create, with optional test cases added in the same operation")
public class CreateTmsTestPlanRQ extends TmsTestPlanRQ {

  @Schema(description = "Test cases added to the new test plan")
  private List<@NotNull Long> testCaseIds;

  @Size(max = 100)
  @Schema(description = "Folders whose whole subtree of test cases is added to the new test plan")
  private List<@NotNull Long> folderIds;

  /**
   * Whether the request asks to add test cases to the new test plan.
   *
   * @return true when test case IDs or folder IDs are given
   */
  @JsonIgnore
  @Schema(hidden = true)
  public boolean hasTestCases() {
    return CollectionUtils.isNotEmpty(testCaseIds) || CollectionUtils.isNotEmpty(folderIds);
  }
}
