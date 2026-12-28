package com.epam.reportportal.base.core.tms.dto;

import com.epam.reportportal.base.reporting.databind.MultiFormatDateDeserializer;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import java.time.Instant;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import tools.jackson.databind.annotation.JsonDeserialize;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public class TmsTestCaseExecutionRQ {

  private String status;

  @Valid
  @JsonProperty("executionComment")
  private TmsTestCaseExecutionCommentRQ executionComment;

  /**
   * When the execution started. Optional: without it the execution keeps its start time. For an
   * import from another system, for example, it is the time the case was run there.
   */
  @JsonDeserialize(using = MultiFormatDateDeserializer.class)
  @Schema(description = "When the execution started, for a result from the past (for example an "
      + "import from another system). Not in the future and not before the start of the launch. "
      + "Can be sent only with a status.")
  private Instant startTime;

  /**
   * When the execution finished. Optional: without it a final status takes the time of the
   * request.
   */
  @JsonDeserialize(using = MultiFormatDateDeserializer.class)
  @Schema(description = "When the execution finished, for a result from the past. Only with a "
      + "final status; not in the future and not before the start of the execution.")
  private Instant endTime;
}