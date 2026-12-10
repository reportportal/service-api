package com.epam.reportportal.base.core.tms.dto;

import com.epam.reportportal.base.infrastructure.model.ValidationConstraints;
import com.epam.reportportal.base.reporting.ItemAttributesRQ;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Request to duplicate a manual launch. The new launch gets new executions of the chosen test
 * cases, taken as they are now in the Test Case Library; no result is copied.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "Duplicate manual launch request")
public class DuplicateTmsManualLaunchRQ {

  @NotBlank
  @Size(max = ValidationConstraints.MAX_LAUNCH_NAME_LENGTH)
  @Schema(description = "Name of the new launch", example = "Regression (Copy 1)")
  private String name;

  @Schema(description = "Description of the new launch")
  private String description;

  @Schema(description = "Attributes of the new launch")
  private List<ItemAttributesRQ> attributes;

  @Schema(description = "Test plan of the new launch: an existing plan (id), a new plan (name and "
      + "milestoneId), or absent for none")
  private TmsManualLaunchTestPlanRQ testPlan;

  @Valid
  @Schema(description = "Absent: all test cases of the source launch. Present: only the matching "
      + "test cases; with both groups empty, none, so the new launch is empty.")
  private TmsLaunchTestCaseFilterRQ testCaseFilter;
}
