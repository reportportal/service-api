package com.epam.reportportal.base.core.tms.dto;

import com.epam.reportportal.base.core.tms.TmsExecutionStatus;
import com.epam.reportportal.base.core.tms.TmsTestCasePriority;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Number of executions of a manual launch by status and by priority, 0 included.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Executions of a manual launch by status and by priority")
public class TmsManualLaunchTestCaseCountRS {

  @Schema(description = "Executions per status")
  private Map<TmsExecutionStatus, Long> statuses;

  @Schema(description = "Executions per priority")
  private Map<TmsTestCasePriority, Long> priorities;
}
