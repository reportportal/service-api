package com.epam.reportportal.base.core.tms.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

/**
 * Abstract base request DTO for manual scenario operations. Contains common information for all
 * types of manual scenarios. This class is extended by concrete implementations for different
 * scenario types.
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonTypeInfo(
    use = JsonTypeInfo.Id.NAME,
    include = JsonTypeInfo.As.EXISTING_PROPERTY,
    property = "manualScenarioType",
    visible = true
)
@JsonSubTypes({
    @JsonSubTypes.Type(value = TmsStepsManualScenarioRQ.class, name = "STEPS"),
    @JsonSubTypes.Type(value = TmsTextManualScenarioRQ.class, name = "TEXT")
})
@Valid
public abstract class TmsManualScenarioRQ {

  /**
   * Estimated time for execution in minutes. Must be a positive number.
   */
  @Min(value = 1, message = "Execution estimation time must be positive")
  protected Integer executionEstimationTime;

  // PATCH distinguishes an omitted estimate from an explicit null.
  @JsonIgnore
  @EqualsAndHashCode.Exclude
  private boolean executionEstimationTimeSpecified;

  /**
   * Requirements linked to the manual scenario.
   */
  protected List<@Valid TmsRequirementRQ> requirements;

  /**
   * Type of manual scenario (STEPS or TEXT). Required for proper JSON deserialization.
   */
  @NotNull(message = "Manual scenario type must be specified")
  protected TmsManualScenarioType manualScenarioType;

  /**
   * Preconditions for the test case.
   */
  protected TmsManualScenarioPreconditionsRQ preconditions;

  /**
   * Attributes of the manual scenario.
   */
  protected List<@Valid TmsManualScenarioAttributeRQ> attributes;

  @JsonSetter("executionEstimationTime")
  public void setExecutionEstimationTime(Integer executionEstimationTime) {
    this.executionEstimationTime = executionEstimationTime;
    this.executionEstimationTimeSpecified = true;
  }
}
