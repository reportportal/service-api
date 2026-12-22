package com.epam.reportportal.base.core.tms.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Request to move a test plan from its milestone to another milestone of the same project.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Move test plan to another milestone request")
public class TmsTestPlanMoveRQ {

  @NotNull
  @Schema(description = "ID of the milestone to move the test plan to",
      requiredMode = Schema.RequiredMode.REQUIRED, example = "108")
  private Long targetMilestoneId;
}
