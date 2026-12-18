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

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.constraints.NotNull;
import lombok.EqualsAndHashCode;
import lombok.ToString;

/**
 * Replaces a test plan (PUT). A test plan always belongs to a Milestone, so {@code milestoneId} is
 * required, unlike on patch.
 */
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@Schema(description = "Test plan that replaces the existing one")
public class UpdateTmsTestPlanRQ extends TmsTestPlanRQ {

  /**
   * The Milestone of the test plan: required.
   *
   * @return the Milestone ID
   */
  @NotNull
  @Override
  @Schema(description = "Milestone of the test plan", requiredMode = RequiredMode.REQUIRED)
  public Long getMilestoneId() {
    return super.getMilestoneId();
  }
}
