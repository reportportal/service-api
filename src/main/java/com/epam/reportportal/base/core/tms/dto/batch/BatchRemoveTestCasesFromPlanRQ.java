package com.epam.reportportal.base.core.tms.dto.batch;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BatchRemoveTestCasesFromPlanRQ implements TmsTestCaseIdsOrSelection {

  private List<Long> testCaseIds;

  @Valid
  @Schema(description = "All test cases of the list of the test plan, instead of IDs")
  private TmsBatchSelectionRQ selection;
}
