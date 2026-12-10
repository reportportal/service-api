package com.epam.reportportal.base.core.tms.dto.batch;

import com.epam.reportportal.base.core.tms.validation.ValidBatchPatchTestCaseAttributesRQ;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Set;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@ValidBatchPatchTestCaseAttributesRQ
public class BatchPatchTestCaseAttributesRQ implements TmsTestCaseIdsOrSelection {

  private List<Long> testCaseIds;

  @Valid
  private TmsBatchSelectionRQ selection;

  private Set<String> attributeKeysToRemove;

  private Set<String> attributeKeysToAdd;
}
