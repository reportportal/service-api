package com.epam.reportportal.base.core.tms.dto;

import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Optional parameters for issuing an execution result link.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class TmsExecutionResultLinkRQ {

  /**
   * Requested lifetime in seconds. Defaults to the server setting and is capped by the server maximum.
   */
  @Positive
  private Long ttlSeconds;
}
