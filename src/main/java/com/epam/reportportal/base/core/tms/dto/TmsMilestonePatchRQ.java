package com.epam.reportportal.base.core.tms.dto;

import com.epam.reportportal.base.reporting.databind.MultiFormatDateDeserializer;
import jakarta.validation.Valid;
import java.time.Instant;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.openapitools.jackson.nullable.JsonNullable;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Body of the milestone PATCH request. Every property is optional: an absent property keeps the
 * current value, and an explicit {@code null} {@code startDate} or {@code endDate} clears that date.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Valid
public class TmsMilestonePatchRQ {

  private String name;

  private TmsMilestoneType type;

  private TmsMilestoneStatus status;

  @Builder.Default
  @JsonDeserialize(contentUsing = MultiFormatDateDeserializer.class)
  private JsonNullable<Instant> startDate = JsonNullable.undefined();

  @Builder.Default
  @JsonDeserialize(contentUsing = MultiFormatDateDeserializer.class)
  private JsonNullable<Instant> endDate = JsonNullable.undefined();

  /**
   * Automatic status option: a Scheduled milestone moves to Testing on its start date. {@code null}
   * keeps the saved value.
   */
  private Boolean autoStartOnStartDate;

  /**
   * Automatic status option: a Scheduled milestone moves to Testing when the first test execution
   * of any of its test plans gets a status. {@code null} keeps the saved value.
   */
  private Boolean autoStartOnFirstExecution;

  /**
   * Automatic status option: a milestone that is not Completed (Scheduled included) moves to
   * Completed when its deadline day is over.
   * {@code null} keeps the saved value.
   */
  private Boolean autoCompleteAfterDeadline;
}
