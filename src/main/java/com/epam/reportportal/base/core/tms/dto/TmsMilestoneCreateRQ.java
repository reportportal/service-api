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
}
