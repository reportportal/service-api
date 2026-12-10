package com.epam.reportportal.base.core.tms.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * The Milestone of a Manual Launch's Test Plan: enough to preselect it in Edit Launch.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Milestone of the test plan of a manual launch")
public class TmsManualLaunchTestPlanMilestoneRS {

  @Schema(description = "Milestone ID", example = "7")
  private Long id;

  @Schema(description = "Milestone name", example = "Release 2.0")
  private String name;
}
