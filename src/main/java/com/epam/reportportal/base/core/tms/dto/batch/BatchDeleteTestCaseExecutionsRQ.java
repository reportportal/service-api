package com.epam.reportportal.base.core.tms.dto.batch;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.apache.commons.collections4.CollectionUtils;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class BatchDeleteTestCaseExecutionsRQ {

  private List<Long> executionIds;

  @Valid
  @Schema(description = "All executions of the list of the launch, instead of IDs")
  private TmsBatchSelectionRQ selection;

  /**
   * Exactly one of the execution IDs and the selection is given.
   *
   * @return true when the request is valid
   */
  @JsonIgnore
  @Schema(hidden = true)
  @AssertTrue(message = "Either execution IDs or a selection must be provided, not both")
  public boolean isExecutionIdsOrSelectionPresent() {
    return CollectionUtils.isNotEmpty(executionIds) != (selection != null);
  }
}
