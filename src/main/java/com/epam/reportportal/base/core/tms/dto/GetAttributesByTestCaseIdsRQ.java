package com.epam.reportportal.base.core.tms.dto;

import com.epam.reportportal.base.core.tms.dto.batch.TmsBatchSelectionRQ;
import com.epam.reportportal.base.core.tms.dto.batch.TmsTestCaseIdsOrSelection;
import jakarta.validation.Valid;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GetAttributesByTestCaseIdsRQ implements TmsTestCaseIdsOrSelection {

  private List<Long> testCaseIds;

  @Valid
  private TmsBatchSelectionRQ selection;
}
