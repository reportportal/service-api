package com.epam.reportportal.base.core.tms.dto;

import com.epam.reportportal.base.core.tms.TmsTestCasePriority;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

/**
 * Request to duplicate a test plan. The copy links the same test cases of the library as the source
 * plan; no test case is copied.
 */
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@Schema(description = "Duplicate test plan request")
public class DuplicateTmsTestPlanRQ extends TmsTestPlanRQ {

  @Schema(description = "Priorities of the test cases to link to the copy. Absent or null: all "
      + "test cases of the source plan. An empty list: no test cases, the copy is empty.",
      example = "[\"BLOCKER\", \"CRITICAL\"]")
  // an empty list is meaningful (an empty copy), so it is kept when the request is serialized
  @JsonInclude(JsonInclude.Include.NON_NULL)
  private List<TmsTestCasePriority> priorities;
}
