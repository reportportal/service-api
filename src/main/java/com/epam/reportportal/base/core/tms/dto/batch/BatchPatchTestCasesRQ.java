package com.epam.reportportal.base.core.tms.dto.batch;

import com.epam.reportportal.base.core.tms.dto.NewTestFolderRQ;
import com.epam.reportportal.base.core.tms.validation.ValidBatchPatchTestCasesRQ;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.Valid;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Request DTO for batch patch operations on test cases. Contains information about what fields
 * should be updated for the selected test cases.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
@ValidBatchPatchTestCasesRQ
public class BatchPatchTestCasesRQ implements TmsTestCaseIdsOrSelection {

  private List<Long> testCaseIds;

  @Valid
  private TmsBatchSelectionRQ selection;

  private Long testFolderId;

  private NewTestFolderRQ testFolder;

  private String priority;
}
