package com.epam.reportportal.base.core.tms.dto.batch;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.apache.commons.collections4.CollectionUtils;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BatchAddTestCasesToPlanRQ implements TmsTestCaseSourcesOrSelection {

  private List<Long> testCaseIds;

  @Size(max = 100)
  @Schema(description = "Folders whose whole subtree of test cases is added")
  private List<@NotNull Long> folderIds;

  @Valid
  @Schema(description = "All test cases of the Test Case Library list, instead of IDs and folders")
  private TmsBatchSelectionRQ selection;

  @JsonIgnore
  @Schema(hidden = true)
  @AssertTrue(message = "Test case IDs, folder IDs or a selection must be provided")
  public boolean isTestCaseIdsOrFolderIdsPresent() {
    return CollectionUtils.isNotEmpty(testCaseIds) || CollectionUtils.isNotEmpty(folderIds)
        || selection != null;
  }
}
