package com.epam.reportportal.base.core.tms.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Test Plan information")
public class TmsManualLaunchTestPlanRS {

  @Schema(description = "Test plan ID", example = "123")
  private Long id;

  @Schema(description = "Test plan name", example = "test plan")
  private String name;

  @Schema(description = "Milestone of the test plan, when the plan has one")
  @JsonInclude(JsonInclude.Include.NON_NULL)
  private TmsManualLaunchTestPlanMilestoneRS milestone;
}
