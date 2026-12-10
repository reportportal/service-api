package com.epam.reportportal.base.core.tms.dto.batch;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BatchTestCaseOperationResultRS {

  private Integer totalCount;
  private Integer successCount;
  private Integer failureCount;
  private List<Long> successTestCaseIds;
  private List<BatchTestCaseOperationError> errors;

  @Schema(description = "Adding to a test plan or a launch only: the test cases that were already "
      + "there and were skipped. They are neither a success nor a failure, so "
      + "totalCount = successCount + skippedCount + failureCount")
  private Integer skippedCount;

  @Schema(description = "Adding to a test plan or a launch only: the IDs of the skipped test cases")
  private List<Long> skippedTestCaseIds;

  /**
   * Result of adding test cases to a test plan or a launch: every requested test case is either
   * added, skipped as already there, or failed.
   *
   * @param successTestCaseIds the test cases that were added
   * @param skippedTestCaseIds the test cases that were already in the test plan or launch
   * @param errors             the test cases that could not be added
   * @return the result with all counts set
   */
  public static BatchTestCaseOperationResultRS ofAdd(List<Long> successTestCaseIds,
      List<Long> skippedTestCaseIds, List<BatchTestCaseOperationError> errors) {
    return BatchTestCaseOperationResultRS.builder()
        .totalCount(successTestCaseIds.size() + skippedTestCaseIds.size() + errors.size())
        .successCount(successTestCaseIds.size())
        .skippedCount(skippedTestCaseIds.size())
        .failureCount(errors.size())
        .successTestCaseIds(successTestCaseIds)
        .skippedTestCaseIds(skippedTestCaseIds)
        .errors(errors)
        .build();
  }
}
