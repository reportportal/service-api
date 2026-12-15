package com.epam.reportportal.base.core.tms.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Result of a Quick Run of a test case from a test plan: where its execution in the Quick launch of
 * the test plan is.
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "Quick Run result: the execution of the test case in the Quick launch")
public class TmsQuickRunRS {

  @Schema(description = "Quick launch ID", example = "1")
  private Long launchId;

  @Schema(description = "Quick launch name", example = "Quick launch for Sprint 25")
  private String launchName;

  @Schema(description = "True if this request created the Quick launch")
  private Boolean launchCreated;

  @Schema(description = "Test case ID", example = "1")
  private Long testCaseId;

  @Schema(description = "Execution ID of the test case in the Quick launch", example = "1")
  private Long executionId;

  @Schema(description = "Execution status", example = "IN_PROGRESS")
  private String executionStatus;
}
