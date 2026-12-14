package com.epam.reportportal.base.core.tms.dto;

import com.epam.reportportal.base.core.tms.TmsExecutionStatus;
import com.epam.reportportal.base.core.tms.TmsTestCasePriority;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Which test cases of a manual launch are copied: by the status of their execution and by its
 * priority. Within a group the values are combined with OR, between the groups with AND. A group
 * with nothing in it does not filter; both groups empty select no test case.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Filter of the test cases of a manual launch")
public class TmsLaunchTestCaseFilterRQ {

  @Schema(description = "Execution statuses; empty or absent: any status",
      example = "[\"FAILED\", \"SKIPPED\"]")
  private List<TmsExecutionStatus> statuses;

  @Schema(description = "Execution priorities; empty or absent: any priority",
      example = "[\"BLOCKER\", \"CRITICAL\"]")
  private List<TmsTestCasePriority> priorities;
}
