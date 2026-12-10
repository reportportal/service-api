package com.epam.reportportal.base.core.tms.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang3.StringUtils;

/**
 * The Test Plan of a Manual Launch: either an existing plan ({@code id}) or a new plan created
 * together with the launch ({@code name}, {@code milestoneId} and the optional
 * {@code description} and {@code attributes}). An empty object means no plan: it unlinks the
 * launch on patch.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Test Plan information: the ID of an existing plan, or the fields of a new "
    + "plan created in the same operation as the launch")
public class TmsManualLaunchTestPlanRQ {

  @Schema(description = "Test plan ID", example = "123")
  private Long id;

  @Schema(description = "Name of the new test plan", example = "Regression plan")
  private String name;

  @Schema(description = "Description of the new test plan")
  private String description;

  @Schema(description = "Milestone of the new test plan", example = "7")
  private Long milestoneId;

  @Schema(description = "Attributes of the new test plan")
  private List<TmsTestPlanAttributeRQ> attributes;

  /**
   * Links an existing test plan.
   *
   * @param id test plan ID
   */
  public TmsManualLaunchTestPlanRQ(Long id) {
    this.id = id;
  }

  /**
   * Whether the request carries any field of a new test plan.
   *
   * @return true when a new-plan field is set
   */
  @JsonIgnore
  public boolean hasNewTestPlanFields() {
    return StringUtils.isNotBlank(name) || StringUtils.isNotBlank(description)
        || milestoneId != null || CollectionUtils.isNotEmpty(attributes);
  }
}
