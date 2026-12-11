package com.epam.reportportal.base.core.tms.dto;

import com.epam.reportportal.base.reporting.databind.MultiFormatDateDeserializer;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Body of the milestone create and duplicate requests.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Valid
public class TmsMilestoneCreateRQ {

  private String name;

  @NotNull
  private TmsMilestoneType type;

  private TmsMilestoneStatus status;

  @JsonDeserialize(using = MultiFormatDateDeserializer.class)
  private Instant startDate;

  @JsonDeserialize(using = MultiFormatDateDeserializer.class)
  private Instant endDate;

  /**
   * Automatic status option: a Scheduled milestone moves to Testing on its start date.
   * {@code null} means {@code false}.
   */
  private Boolean autoStartOnStartDate;

  /**
   * Automatic status option: a Scheduled milestone moves to Testing when the first test execution
   * of any of its test plans gets a status. {@code null} means {@code false}.
   */
  private Boolean autoStartOnFirstExecution;

  /**
   * Automatic status option: a milestone that is not Completed (Scheduled included) moves to
   * Completed when its deadline day is over. {@code null} means {@code false}.
   */
  private Boolean autoCompleteAfterDeadline;
}
